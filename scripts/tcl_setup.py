#!/usr/bin/env python3
"""TCL / FFalcon TV ADB installer, launcher configurator, reboot verifier, and safe restorer."""
from __future__ import annotations

import argparse
import hashlib
import json
from pathlib import Path
import re
import shlex
import subprocess
import sys
import tempfile
import time

import configure_home_guard as guard
from verify_install import check_recovery
from home_capabilities import real_home

PACKAGE_NAME = "home.quiet.tv"
HOME_COMPONENT = "home.quiet.tv/home.quiet.tv.HomeActivity"
GUARD_SERVICE = "home.quiet.tv/home.quiet.tv.HomeGuardService"
VERIFIER_PKG = "com.android.packageinstaller"
REMOTE_TMP_APK = "/data/local/tmp/quiettv.apk"
DEFAULT_BASELINE_DIR = Path(__file__).resolve().parents[1] / "output" / "tcl-baselines"


def parse_setting(output: str) -> str:
    for line in (output or "").splitlines():
        value = line.strip()
        if value:
            return "" if value.lower() == "null" else value
    return ""


def valid_component(value: str) -> bool:
    if not value:
        return False
    value = value.strip()
    if value.startswith("android/"):
        return False
    return bool(re.fullmatch(r"[A-Za-z0-9_]+(?:\.[A-Za-z0-9_]+)+/[A-Za-z0-9_.$]+", value))


def canonical_home(value: str) -> str:
    package, _, name = value.strip().partition("/")
    return f"{package}/{package if name.startswith('.') else ''}{name}"


def resolved_home(adb, user: int) -> str:
    return adb.shell(
        f"cmd package resolve-activity --components --user {user} -a android.intent.action.MAIN -c android.intent.category.HOME"
    ).strip()


def accessibility_services(current: str) -> dict[str, None]:
    services = dict.fromkeys(map(str.strip, parse_setting(current).split(":")))
    services.pop("", None)
    return services


def append_accessibility_service(current: str, service: str) -> str:
    services = accessibility_services(current)
    if service:
        services[service] = None
    return ":".join(services)


def remove_accessibility_service(current: str, service: str) -> str:
    services = accessibility_services(current)
    services.pop(service, None)
    return ":".join(services)


def evaluate_reboot_samples(samples: list[str], target_pkg: str, original_pkg: str) -> tuple[bool, str]:
    if not samples:
        return False, "未采集到前台窗口样本"
    for index, sample in enumerate(samples, start=1):
        packages = re.findall(r"(?:^|\s)([\w.]+)/[\w.$]+(?=\s|\}|$)", sample)
        if original_pkg and original_pkg in packages:
            return False, f"第 {index} 次采样检测到原厂桌面 {original_pkg}: {sample}"
        if packages != [target_pkg]:
            return False, f"第 {index} 次采样前台非 {target_pkg}: {sample or '<空>'}"
    return True, f"连续 {len(samples)} 次采样前台持续为 {target_pkg}，未出现原厂桌面"


def sanitize_serial(serial: str) -> str:
    return re.sub(r"[^A-Za-z0-9_.-]+", "_", serial).strip("_") or "device"


def sha256_file(path: Path) -> str:
    digest = hashlib.sha256()
    with path.open("rb") as handle:
        for chunk in iter(lambda: handle.read(65536), b""):
            digest.update(chunk)
    return digest.hexdigest()


class AdbClient:
    def __init__(self, adb_bin: str, serial: str):
        self.adb_bin = adb_bin
        self.serial = serial

    def run(self, args: list[str], timeout: int = 30, check: bool = True) -> subprocess.CompletedProcess:
        cmd = [self.adb_bin, "-s", self.serial] + args
        return subprocess.run(cmd, capture_output=True, text=True, timeout=timeout, check=check)

    def shell(self, command: str, timeout: int = 30, check: bool = True) -> str:
        res = self.run(["shell", command], timeout=timeout, check=check)
        return res.stdout.strip()

    def connect(self, timeout: int = 15) -> subprocess.CompletedProcess:
        return subprocess.run([self.adb_bin, "connect", self.serial], capture_output=True, text=True, timeout=timeout, check=False)

    def disconnect(self, timeout: int = 15) -> None:
        subprocess.run([self.adb_bin, "disconnect", self.serial], capture_output=True, text=True, timeout=timeout, check=False)


def default_baseline_path(serial: str, explicit: str | None) -> Path:
    if explicit:
        return Path(explicit)
    return DEFAULT_BASELINE_DIR / f"{sanitize_serial(serial)}.json"


def load_baseline(path: Path) -> dict | None:
    if not path.is_file():
        return None
    return json.loads(path.read_text(encoding="utf-8"))


def save_baseline(path: Path, data: dict, overwrite: bool = False) -> bool:
    if path.exists() and not overwrite:
        return False
    path.parent.mkdir(parents=True, exist_ok=True)
    path.write_text(json.dumps(data, ensure_ascii=False, indent=2) + "\n", encoding="utf-8")
    return True


def collect_probe(adb: AdbClient) -> dict:
    user_raw = adb.shell("am get-current-user", check=False)
    user = int(user_raw.strip()) if user_raw.strip().isdigit() else 0
    brand = adb.shell("getprop ro.product.brand", check=False)
    manufacturer = adb.shell("getprop ro.product.manufacturer", check=False)
    model = adb.shell("getprop ro.product.model", check=False)
    sdk = adb.shell("getprop ro.build.version.sdk", check=False)
    fingerprint = adb.shell("getprop ro.build.fingerprint", check=False)
    home_out = adb.shell(
        f"cmd package resolve-activity --brief --user {user} -a android.intent.action.MAIN -c android.intent.category.HOME",
        check=False,
    )
    home_lines = [line.strip() for line in home_out.splitlines() if "/" in line]
    current_home = home_lines[-1] if home_lines else ""
    boot_mode = parse_setting(adb.shell("settings get system boot_app_mode", check=False))
    boot_component = parse_setting(adb.shell("settings get system boot_app_componentname", check=False))
    accessibility = parse_setting(adb.shell("settings get secure enabled_accessibility_services", check=False))
    startup = {op: adb.shell(f"appops get --user {user} {PACKAGE_NAME} {op}", check=False)
               for op in guard.TCL_START_OPS}
    verifier_list = adb.shell(f"pm list packages -d {VERIFIER_PKG}", check=False)
    verifier_enabled = VERIFIER_PKG not in verifier_list
    return {
        "serial": adb.serial,
        "user": user,
        "brand": brand,
        "manufacturer": manufacturer,
        "model": model,
        "sdk": sdk,
        "fingerprint": fingerprint,
        "home": current_home,
        "boot_app_mode": boot_mode,
        "boot_app_componentname": boot_component,
        "enabled_accessibility_services": accessibility,
        "appops_auto_start": startup["APP_AUTO_START"],
        "appops_assoc_start": startup["APP_ASSOC_START"],
        "startup": startup,
        "verifier_enabled": verifier_enabled,
        "probed_at": int(time.time()),
    }


def cmd_probe(args: argparse.Namespace) -> int:
    adb = AdbClient(args.adb, args.serial)
    data = collect_probe(adb)
    print(json.dumps(data, ensure_ascii=False, indent=2))
    if args.save_baseline:
        path = default_baseline_path(args.serial, args.baseline)
        saved = save_baseline(path, data, overwrite=args.overwrite_baseline)
        print(f"基线文件{'已写入' if saved else '已存在，未覆盖'}: {path}")
    return 0


def cmd_install(args: argparse.Namespace) -> int:
    apk_path = Path(args.apk).resolve()
    if not apk_path.is_file():
        print(f"错误: 找不到 APK 文件 {apk_path}", file=sys.stderr)
        return 2
    local_sha = sha256_file(apk_path)
    print(f"本地 APK: {apk_path} (SHA-256: {local_sha})")

    adb = AdbClient(args.adb, args.serial)
    probe = collect_probe(adb)
    baseline_path = default_baseline_path(args.serial, args.baseline)
    save_baseline(baseline_path, probe, overwrite=False)
    user = probe["user"]

    print(f"推送 APK 到 {REMOTE_TMP_APK} ...")
    adb.run(["push", str(apk_path), REMOTE_TMP_APK], timeout=120)

    try:
        print(f"临时禁用校验器 {VERIFIER_PKG} (user={user}) ...")
        adb.shell(f"pm disable-user --user {user} {VERIFIER_PKG}")
        print("执行安装 pm install -r ...")
        out = adb.shell(f"pm install -r {shlex.quote(REMOTE_TMP_APK)}", timeout=120)
        print(out)
        if "Success" not in out:
            raise RuntimeError(f"安装未返回 Success: {out}")
    finally:
        try:
            print(f"恢复校验器 {VERIFIER_PKG} ...")
            adb.shell(f"pm enable {VERIFIER_PKG}", check=False)
            disabled_check = adb.shell(f"pm list packages -d {VERIFIER_PKG}", check=False)
            if VERIFIER_PKG in disabled_check:
                print(f"警告: {VERIFIER_PKG} 仍处于禁用状态，请手动执行 pm enable {VERIFIER_PKG}", file=sys.stderr)
            else:
                print(f"已确认校验器 {VERIFIER_PKG} 恢复启用")
        finally:
            adb.shell(f"rm {shlex.quote(REMOTE_TMP_APK)}", check=False)

    pkg_path_out = adb.shell(f"pm path {PACKAGE_NAME}")
    remote_apk = next((line.partition(":")[2].strip() for line in pkg_path_out.splitlines()
                       if line.startswith("package:")), "")
    if not remote_apk:
        print("错误: 安装后未能通过 pm path 读取到已安装 APK 路径", file=sys.stderr)
        return 1

    fd, tmp_name = tempfile.mkstemp(prefix="quiettv-verify-", suffix=".apk")
    tmp_path = Path(tmp_name)
    try:
        import os
        os.close(fd)
        adb.run(["pull", remote_apk, str(tmp_path)], timeout=120)
        remote_sha = sha256_file(tmp_path)
        print(f"设备已安装 APK SHA-256: {remote_sha}")
        if remote_sha != local_sha:
            print("错误: 设备拉回的 APK SHA-256 与本地不一致！", file=sys.stderr)
            return 1
        print("安装与 SHA-256 核对通过。")
    finally:
        if tmp_path.exists():
            tmp_path.unlink()
    return 0


def startup_permissions(adb, probe, baseline_path, restore=False):
    if not re.search(r"\b(?:tcl|ffalcon|iffalcon)\b", probe["brand"] + " " + probe["manufacturer"], re.I):
        return
    path = baseline_path.with_suffix(".startup.jsonl")
    scope = {key: probe[key] for key in ("serial", "fingerprint", "user")}
    if restore and not path.exists():
        return
    if not scope["fingerprint"]:
        raise ValueError("无法核对固件，未修改 TCL 启动权限")
    saved = {}
    if path.exists():
        for line in path.read_text(encoding="utf-8").splitlines():
            event = json.loads(line)
            if event["scope"] != scope:
                raise ValueError("TCL 启动权限记录与当前设备不符，未覆盖")
            if event["mode"] == "restored":
                saved.pop(event["op"], None)
            else:
                saved[event["op"]] = event["mode"]
    if restore and not saved:
        return
    help_text = adb.permission_help("appops")
    sdk, user = int(probe["sdk"]), probe["user"]
    get = guard.user_options(help_text, "get", sdk, user)
    write = guard.user_options(help_text, "set", sdk, user)
    changed = False
    for op in guard.TCL_START_OPS:
        if restore and op not in saved:
            continue
        current = guard.probe_appop(adb, get, PACKAGE_NAME, op).get("mode")
        desired = saved.get(op) if restore else "allow"
        if not current:
            if op in saved:
                raise ValueError("当前固件无法核对 " + op + "，已保留启动权限记录")
            continue
        if current == desired and not restore:
            continue
        expected = "allow" if restore else saved.get(op, current)
        if desired not in guard.APP_OP_MODES or current not in (desired, expected):
            raise ValueError("启动权限已改变，未覆盖 " + op)
        with path.open("a", encoding="utf-8") as record:
            if current != desired:
                if adb.current_user() != user or adb.shell("getprop", "ro.build.fingerprint") != scope["fingerprint"]:
                    raise ValueError("设备或用户已改变，未继续配置")
                if not restore:
                    print(json.dumps(dict(scope=scope, op=op, mode=current)), file=record, flush=True)
                adb.shell("appops", "set", *write, PACKAGE_NAME, op, desired)
                if guard.probe_appop(adb, get, PACKAGE_NAME, op).get("mode") != desired:
                    raise ValueError("TCL 启动权限未读回 " + op)
                changed = True
            if restore:
                print(json.dumps(dict(scope=scope, op=op, mode="restored")), file=record)
        print(f"  {op} -> {desired}")
    if changed and guard.command_signature(help_text, "write-settings"):
        adb.shell("appops", "write-settings")


def cmd_configure(args: argparse.Namespace) -> int:
    adb = AdbClient(args.adb, args.serial)
    probe = collect_probe(adb)
    baseline_path = default_baseline_path(args.serial, args.baseline)
    save_baseline(baseline_path, probe, overwrite=False)
    baseline = load_baseline(baseline_path) or probe
    user = probe["user"]

    check_recovery(probe["home"], adb.shell("dumpsys activity activities"), user)
    print(f"1. 设置系统默认 HOME -> {HOME_COMPONENT} (user={user}) ...")
    adb.shell(f"cmd package set-home-activity --user {user} {shlex.quote(HOME_COMPONENT)}")
    resolved = resolved_home(adb, user)
    if canonical_home(resolved) != HOME_COMPONENT:
        print(f"错误: 默认 HOME 回读未指向 Quiet TV: {resolved}", file=sys.stderr)
        return 1
    print(f"默认 HOME 已确认: {resolved}")

    orig_boot_comp = baseline.get("boot_app_componentname", "")
    if valid_component(orig_boot_comp):
        print("2. 改写 TCL 开机进入 (system boot_app_mode / boot_app_componentname) ...")
        adb.shell("settings put system boot_app_mode boot_launcher")
        adb.shell(f"settings put system boot_app_componentname {shlex.quote(HOME_COMPONENT)}")
        read_mode = parse_setting(adb.shell("settings get system boot_app_mode"))
        read_comp = parse_setting(adb.shell("settings get system boot_app_componentname"))
        if read_mode != "boot_launcher" or read_comp != HOME_COMPONENT:
            print(f"错误: 开机进入回读不一致 (mode={read_mode}, component={read_comp})", file=sys.stderr)
            return 1
        print(f"开机进入已确认: mode={read_mode}, component={read_comp}")
    else:
        print("2. 跳过改写开机进入: 基线未检测到有效的 boot_app_componentname。")

    print("3. 放行 TCL 自启动 AppOps ...")
    try:
        startup_permissions(guard.ComputerAdb(args.adb, args.serial), probe, baseline_path)
    except ValueError as error:
        print(f"默认 HOME 已设置，启动权限待核对。{error}", file=sys.stderr)
        if (adb.shell("am get-current-user") != str(user)
                or adb.shell("getprop ro.build.fingerprint") != probe["fingerprint"]):
            raise ValueError("设备或用户已改变，未继续配置")

    if args.allow_overlay:
        adb.shell(f"appops set {PACKAGE_NAME} SYSTEM_ALERT_WINDOW allow", check=False)
        print("  已尝试放行 SYSTEM_ALERT_WINDOW")

    if not args.skip_guard:
        print("4. 安全追加绑定无障碍守护 (保留已有小T助手等系统服务) ...")
        current_services = adb.shell("settings get secure enabled_accessibility_services", check=False)
        updated_services = append_accessibility_service(current_services, GUARD_SERVICE)
        adb.shell(f"settings put secure enabled_accessibility_services {shlex.quote(updated_services)}")
        adb.shell("settings put secure accessibility_enabled 0")
        time.sleep(2)
        adb.shell("settings put secure accessibility_enabled 1")
        time.sleep(3)
        bound = adb.shell("dumpsys accessibility | grep -A3 'Bound services'", check=False)
        print(f"Bound services:\n{bound}")
    else:
        print("4. 已按参数跳过无障碍守护绑定。")

    print("\n后续步骤提醒:")
    print("  请在电视打开 Quiet TV「桌面设置 -> 桌面守护（实验）」，选择原厂桌面并手动打开守护开关。")
    print(f"  基线文件位置: {baseline_path}")
    print("  重要警示: 卸载 Quiet TV 前必须先执行 restore 还原 boot_app_componentname，否则可能开机黑屏或卡 Logo！")
    return 0


def cmd_verify_reboot(args: argparse.Namespace) -> int:
    if not args.confirm_reboot:
        print("错误: 执行重启验证必须显式传入 --confirm-reboot。", file=sys.stderr)
        return 2

    baseline_path = default_baseline_path(args.serial, args.baseline)
    baseline = load_baseline(baseline_path) or {}
    orig_comp = baseline.get("boot_app_componentname") or baseline.get("home") or ""
    orig_pkg = orig_comp.split("/", 1)[0] if "/" in orig_comp else ""

    print("【重要提示】即将重启电视，全程请勿触碰遥控器！否则将导致误判。")
    adb = AdbClient(args.adb, args.serial)
    user = int(adb.shell("am get-current-user"))
    check_recovery(resolved_home(adb, user), adb.shell("dumpsys activity activities"), user)
    adb.run(["reboot"], check=False)
    if ":" in args.serial:
        adb.disconnect()

    print(f"等待 {args.initial_wait} 秒后开始重连探测...")
    time.sleep(args.initial_wait)

    for attempt in range(1, 21):
        if ":" in args.serial:
            adb.connect()
        res = adb.run(["shell", "getprop sys.boot_completed"], check=False)
        if res.returncode == 0 and res.stdout.strip() == "1":
            print(f"第 {attempt} 次探测: sys.boot_completed=1，开始连续采样...")
            break
        time.sleep(4)
    else:
        print("错误: 重启超时，未能等到 sys.boot_completed=1。", file=sys.stderr)
        return 1

    samples = []
    for i in range(1, 11):
        line = adb.shell("dumpsys activity activities | grep mResumedActivity | head -1", check=False)
        print(f"[{i * 3}s] {line}")
        samples.append(line)
        if i < 10:
            time.sleep(3)

    ok, reason = evaluate_reboot_samples(samples, PACKAGE_NAME, orig_pkg)
    print(f"验证结论: {'通过' if ok else '失败'} - {reason}")
    return 0 if ok else 1


def cmd_restore(args: argparse.Namespace) -> int:
    baseline_path = default_baseline_path(args.serial, args.baseline)
    baseline = load_baseline(baseline_path) or {}
    orig_comp = args.original_component or baseline.get("boot_app_componentname") or ""
    orig_mode = args.original_mode or baseline.get("boot_app_mode", "")
    orig_home = args.original_home or baseline.get("home") or orig_comp

    if (not valid_component(orig_home) or not real_home(orig_home)
            or any(c.strip().startswith(PACKAGE_NAME + "/") for c in (orig_comp, orig_home))):
        print("错误: 缺少可靠的原厂桌面记录，请核对 --original-home 和 --original-component。", file=sys.stderr)
        return 2

    adb = AdbClient(args.adb, args.serial)
    probe = collect_probe(adb)
    user = probe["user"]

    if not valid_component(orig_comp) and probe["boot_app_componentname"].startswith(PACKAGE_NAME + "/"):
        print("错误: 开机进入仍指向 Quiet TV，请提供 --original-component，严禁卸载！", file=sys.stderr)
        return 2

    if valid_component(orig_comp):
        print(f"1. 还原开机进入 -> {orig_comp} ...")
        adb.shell(f"settings put system boot_app_componentname {shlex.quote(orig_comp)}")
        if orig_mode:
            adb.shell(f"settings put system boot_app_mode {shlex.quote(orig_mode)}")
            if parse_setting(adb.shell("settings get system boot_app_mode")) != orig_mode:
                print("错误: 开机模式回读不匹配，严禁卸载 Quiet TV！", file=sys.stderr)
                return 1
        read_comp = parse_setting(adb.shell("settings get system boot_app_componentname"))
        if read_comp != orig_comp:
            print(f"错误: boot_app_componentname 回读不匹配 ({read_comp} != {orig_comp})，严禁卸载 Quiet TV！", file=sys.stderr)
            return 1
        print(f"已回读确认 boot_app_componentname={read_comp}")
    else:
        print("1. 跳过还原 boot_app_componentname（无原值记录）。")

    print(f"2. 恢复默认 HOME -> {orig_home} (user={user}) ...")
    adb.shell(f"cmd package set-home-activity --user {user} {shlex.quote(orig_home)}")
    resolved = resolved_home(adb, user)
    if canonical_home(resolved) != canonical_home(orig_home):
        print(f"错误: 默认 HOME 回读不匹配 ({resolved} != {orig_home})，严禁卸载 Quiet TV！", file=sys.stderr)
        return 1
    print(f"当前默认 HOME: {resolved}")

    print("3. 从无障碍服务列表中移除 Quiet TV (保留系统原有服务) ...")
    current_services = adb.shell("settings get secure enabled_accessibility_services", check=False)
    updated_services = remove_accessibility_service(current_services, GUARD_SERVICE)
    if updated_services != parse_setting(current_services):
        adb.shell(f"settings put secure enabled_accessibility_services {shlex.quote(updated_services)}")
        adb.shell("settings put secure accessibility_enabled 0")
        time.sleep(2)
        adb.shell("settings put secure accessibility_enabled 1")
        time.sleep(3)
        print("已更新无障碍服务列表并重新绑定。")

    startup_permissions(guard.ComputerAdb(args.adb, args.serial), probe, baseline_path, restore=True)
    print("\n已核对默认 HOME 及有记录的开机设置。卸载前请在电视上确认原厂桌面能正常启动。")
    return 0


def build_parser() -> argparse.ArgumentParser:
    parser = argparse.ArgumentParser(description="Quiet TV TCL / 雷鸟 ADB 安装与桌面配置工具")
    parser.add_argument("--serial", required=True, help="目标电视 ADB serial（如 192.168.2.114:5555）")
    parser.add_argument("--adb", default="adb", help="adb 可执行文件路径")
    parser.add_argument("--baseline", help="基线 JSON 文件路径（默认 output/tcl-baselines/<serial>.json）")

    sub = parser.add_subparsers(dest="command", required=True)

    p_probe = sub.add_parser("probe", help="只读探测设备状态与 TCL 设置")
    p_probe.add_argument("--save-baseline", action="store_true", help="保存探测结果为恢复基线")
    p_probe.add_argument("--overwrite-baseline", action="store_true", help="允许覆盖已有基线文件")
    p_probe.set_defaults(func=cmd_probe)

    p_install = sub.add_parser("install", help="绕过 TCL 签名校验器覆盖安装标准包，并自动恢复校验器")
    p_install.add_argument("apk", help="本地 Quiet TV 标准版 APK 路径")
    p_install.set_defaults(func=cmd_install)

    p_cfg = sub.add_parser("configure", help="设置默认 HOME、改写开机进入、放行自启并绑定无障碍守护")
    p_cfg.add_argument("--allow-overlay", action="store_true", help="同时放行 SYSTEM_ALERT_WINDOW")
    p_cfg.add_argument("--skip-guard", action="store_true", help="跳过绑定无障碍守护服务")
    p_cfg.set_defaults(func=cmd_configure)

    p_reboot = sub.add_parser("verify-reboot", help="重启电视并自动采样验证开机直进（全程勿碰遥控器）")
    p_reboot.add_argument("--confirm-reboot", action="store_true", help="确认执行电视重启")
    p_reboot.add_argument("--initial-wait", type=int, default=40, help="重启后首次重连前等待秒数（默认 40）")
    p_reboot.set_defaults(func=cmd_verify_reboot)

    p_restore = sub.add_parser("restore", help="卸载前还原原厂开机进入、默认 HOME 与无障碍列表")
    p_restore.add_argument("--original-component", help="显式指定原厂开机组件（如 com.tcl.cyberui/.MainActivity）")
    p_restore.add_argument("--original-mode", help="显式指定原厂 boot_app_mode")
    p_restore.add_argument("--original-home", help="显式指定原厂 HOME 组件")
    p_restore.set_defaults(func=cmd_restore)

    return parser


def main(argv: list[str] | None = None) -> int:
    parser = build_parser()
    args = parser.parse_args(argv)
    try:
        return args.func(args)
    except ValueError as error:
        print(f"操作已停止。{error}", file=sys.stderr)
        return 1


if __name__ == "__main__":
    raise SystemExit(main())
