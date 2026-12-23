#!/usr/bin/env python3
"""Preview or explicitly configure Quiet TV guard through an already-authorized computer ADB."""

import argparse
import ipaddress
import json
import os
from pathlib import Path
import re
import shlex
import subprocess
import sys
import time
import uuid

ERROR_OUTPUT = re.compile(r"(?im)^\s*(?:error:|exception|securityexception|failure|bad argument:|operation not allowed:|unknown (?:command|operation|op)\b|invalid operation)")
TCL_START_OPS = ("APP_AUTO_START", "AUTO_START", "APP_ASSOC_START", "ASSOC_START")
OPTIONAL_OPS = ("ACCESS_RESTRICTED_SETTINGS", *TCL_START_OPS)
APP_OP_MODES = ("allow", "ignore", "deny", "default", "foreground")


class CommandFailure(ValueError):
    def __init__(self, exit_code, output):
        self.exit, self.output = exit_code, output
        super().__init__(f"命令失败（{exit_code}）：{output}")


def command_signature(help_text, name):
    lines = help_text.splitlines()
    for index, line in enumerate(lines):
        if not re.match(r"^\s*(?:(?i:usage):\s*)?(?:(?:pm|appops)\s+)?" + re.escape(name) + r"(?:\s|$)", line):
            continue
        indent = len(line) - len(line.lstrip())
        entry = [line.strip()]
        for following in lines[index + 1:]:
            if not following.strip():
                continue
            if (len(following) - len(following.lstrip()) <= indent
                    or re.fullmatch(r"(?:(?i:usage):\s*)?(?:(?:pm|appops)\s+)?[a-z][a-z0-9-]*(?:\s.*)?", following.strip())):
                break
            entry.append(following.strip())
        return " ".join(entry)
    return ""


def identity_uid(output):
    value = output.strip()
    if re.fullmatch(r"[0-9]{1,6}", value):
        return int(value)
    match = re.fullmatch(r"uid=([0-9]{1,6})\([^\r\n)]*\)(?:[ \t]+[^\r\n]*)?", value)
    return int(match[1]) if match else -1


def verify_identity(adb, sdk):
    try:
        output = adb.shell("id", "-u")
    except ValueError:
        output = adb.shell("id")
    uid = identity_uid(output)
    if uid == 2000:
        return "shell"
    identity = adb.shell("id")
    if uid < 0:
        uid = identity_uid(identity)
    if uid == 2000:
        return "shell"
    # Match the submitted production VIDAA firmware, not arbitrary root/engineering ADB.
    if (uid == 0 and sdk == 22 and identity_uid(identity) == 0
            and re.search(r"\bcontext=u:r:hshell:s0\s*$", identity)
            and adb.shell("getprop", "ro.product.brand").lower() == "hisense"
            and adb.shell("getprop", "ro.product.manufacturer").lower() == "hisense"
            and adb.shell("getprop", "ro.product.model") == "VIDAA_TV"):
        fingerprint = adb.shell("getprop", "ro.build.fingerprint")
        if (fingerprint.startswith("Hisense/VIDAA_TV/MSD6A828:5.1.1/LVY48C/")
                and fingerprint.endswith(":user/release-keys")
                and adb.shell("getprop", "ro.secure") == "1"
                and adb.shell("getprop", "ro.debuggable") == "0"):
            return "hisense_hshell"
    raise ValueError("ADB 身份不受支持；仅接受普通 shell 或已匹配的海信 VIDAA 工厂接口")


def user_options(help_text, operation, sdk, user):
    signature = command_signature(help_text, operation)
    if not signature:
        raise ValueError("本机帮助未确认授权命令，未修改权限")
    if "--user" in signature:
        return ["--user", user]
    if sdk <= 23 and user == 0:
        return []  # Old tools operate on the verified owner user only.
    raise ValueError("本机命令不能明确作用于目标用户，未修改权限")


def broadcast_data(output):
    match = re.search(r'\bdata=(.*?)(?:, extras:.*)?$', output.strip())
    if not match:
        return None
    value = match[1]
    try:
        if value.startswith('"') and value.endswith('"'):
            try:
                value = json.loads(value)
            except ValueError:
                value = value[1:-1]
        result = json.loads(value)
        return result if isinstance(result, dict) else None
    except ValueError:
        return None


def appop_allowed(output, operation):
    return bool(re.search(r'(?m)^\s*' + re.escape(operation) + r':\s*allow(?:[;\s]|$)', output))


def appop_mode(output, operation):
    modes = re.findall(r'(?m)^\s*' + re.escape(operation) + r':\s*([a-z]+)(?:[;\s]|$)', output)
    if len(modes) == 1 and modes[0] in APP_OP_MODES and not re.search(r'(?i)\buid mode:', output):
        return modes[0]
    if re.fullmatch(r'\s*No operations\.?\s*', output, re.I):
        return "default"
    raise ValueError("无法核对 AppOps 原模式：" + operation)


def probe_appop(adb, options, package, operation):
    try:
        output = adb.shell("appops", "get", *options, package, operation)
    except ValueError as error:
        if re.search(r"unknown (?:operation|op)|invalid operation", str(error), re.I):
            return {"status": "unsupported"}
        raise
    return {"status": "supported", "mode": appop_mode(output, operation), "output": output}


def restore_appops(args, adb, sdk):
    """Undo only verified named-op transitions from this record, never replay saved commands."""
    source = args.restore_record
    before = json.loads(source.read_text(encoding="utf-8"))
    expected = dict(serial=args.serial, user=args.user, package=args.package, sdk=sdk,
                    fingerprint=adb.shell("getprop", "ro.build.fingerprint"))
    if any(before.get(key) != value for key, value in expected.items()):
        raise ValueError("权限记录与当前设备、固件、用户或应用不一致")
    output = adb.shell("am", "broadcast", "--include-stopped-packages", "--user", args.user,
                       "-a", args.package + ".CONFIGURE_HOME_GUARD", "-n", args.package + "/home.quiet.tv.HomeGuardSetupReceiver",
                       "--ei", "user", args.user, "--ez", "inspect", "true")
    state = broadcast_data(output)
    if not re.search(r"\bresult=-1\b", output) or not state or state.get("package") != args.package or state.get("paused") is not True:
        raise ValueError("请先明确暂停守护并核对回执，再撤回本次新增权限")
    help_text = adb.permission_help("appops")
    get_user = user_options(help_text, "get", sdk, args.user)
    set_user = user_options(help_text, "set", sdk, args.user)
    events = [json.loads(line) for line in source.with_name(source.name + ".results.jsonl").read_text(encoding="utf-8").splitlines()]
    changes, skipped = {}, []
    for event in events:
        if event.get("type") != "appop_change" or event.get("allowed") is not True:
            continue
        op, mode = event.get("operation"), event.get("beforeMode")
        if op not in OPTIONAL_OPS or mode not in APP_OP_MODES or mode == "allow":
            raise ValueError("权限变更记录无效")
        if before.get("optional_appops_before", {}).get(op, {}).get("mode") != mode:
            raise ValueError("权限原值与执行记录不一致")
        current = probe_appop(adb, get_user, args.package, op)
        if current.get("mode") == "allow":
            changes[op] = mode
        else:
            skipped.append(dict(operation=op, reason="current_mode_changed", current=current))
    record = dict(**expected, source=str(source), changes=changes, skipped=skipped)
    print(json.dumps(record, ensure_ascii=False, indent=2))
    if not args.apply:
        print("仅预览；只撤回本次确认新增且当前仍为 allow 的可选权限。")
        return
    descriptor = os.open(args.record, os.O_WRONLY | os.O_CREAT | os.O_EXCL, 0o600)
    with os.fdopen(descriptor, "w", encoding="utf-8") as handle:
        json.dump(record, handle, ensure_ascii=False, indent=2)
    results = args.record.with_name(args.record.name + ".results.jsonl")
    descriptor = os.open(results, os.O_WRONLY | os.O_CREAT | os.O_EXCL, 0o600)
    with os.fdopen(descriptor, "w", encoding="utf-8") as handle:
        for op, mode in changes.items():
            if adb.current_user() != args.user:
                raise ValueError("前台用户已改变，停止权限恢复")
            if probe_appop(adb, get_user, args.package, op).get("mode") != "allow":
                raise ValueError("权限已被其他操作改变，停止恢复")
            adb.shell("appops", "set", *set_user, args.package, op, mode)
            actual = probe_appop(adb, get_user, args.package, op)
            handle.write(json.dumps(dict(operation=op, expected=mode, actual=actual), ensure_ascii=False) + "\n")
            handle.flush()
            if actual.get("mode") != mode:
                raise ValueError("权限原值恢复未读回：" + op)
    print("本次可选权限恢复已读回；既有授权及已改变的模式保留，守护保持暂停。")


def canonical_home(value):
    if not value or "/" not in value:
        return value
    package, activity = value.split("/", 1)
    return package + "/" + (package + activity if activity.startswith(".") else activity)


def legacy_tcp_port(serial, sdk):
    if not 21 <= sdk < 30:
        return None
    host, separator, port = serial.rpartition(":")
    if not separator or not port.isdecimal():
        return None
    try:
        address = ipaddress.ip_address(host[1:-1] if host.startswith("[") and host.endswith("]") else host)
    except ValueError:
        return None
    if address.version == 6 and not (host.startswith("[") and host.endswith("]")):
        return None
    return int(port) if 0 < int(port) <= 65535 else None


class ComputerAdb:
    def __init__(self, executable, serial):
        self.executable, self.serial = executable, serial

    def _result(self, *arguments, timeout=20):
        return subprocess.run([self.executable, "-s", self.serial, *arguments],
                              capture_output=True, text=True, encoding="utf-8",
                              errors="replace", timeout=timeout, check=False)

    def run(self, *arguments, timeout=20):
        diagnostic = self._diagnostic_begin(arguments, False)
        success = False
        try:
            result = self._result(*arguments, timeout=timeout)
            output = (result.stdout + "\n" + result.stderr).strip()
            if result.returncode or ERROR_OUTPUT.search(output):
                raise CommandFailure(result.returncode, output or "ADB 命令失败，状态未确认")
            success = True
            return output
        finally:
            self._diagnostic_end(diagnostic, success)

    def shell(self, *arguments):
        diagnostic = self._diagnostic_begin(arguments, True)
        success = False
        try:
            body = self._shell_result(arguments)
            success = True
            return body
        finally:
            self._diagnostic_end(diagnostic, success)

    def _shell_result(self, arguments):
        # adb joins shell arguments; quote for Android's POSIX shell, including on Windows hosts.
        command = " ".join(shlex.quote(str(value)) for value in arguments)
        marker = "__QUIET_GUARD_EXIT_" + uuid.uuid4().hex + "="
        result = self._result("shell", "( " + command + " ); quiet_guard_status=$?; echo; echo \"" + marker + "$quiet_guard_status\"")
        output = (result.stdout + "\n" + result.stderr).strip()
        if result.returncode:
            raise ValueError(output or "ADB 传输失败，状态未确认")
        stdout = result.stdout.strip()
        status = re.search(r"(?:^|\n)" + re.escape(marker) + r"([0-9]+)\s*$", stdout)
        if status is None:
            raise ValueError("ADB 结果不完整，停止后续操作；请重新查询状态")
        body = (stdout[:status.start()].strip() + "\n" + result.stderr).strip()
        exit_code = int(status[1])
        if exit_code or ERROR_OUTPUT.search(body):
            raise CommandFailure(exit_code, body)
        return body

    def _diagnostic_begin(self, arguments, is_shell):
        if not os.environ.get('QUIETTV_BLUETOOTH_CASE'):
            return None
        try:
            import bluetooth_diagnostics
            return bluetooth_diagnostics.begin_command(self.executable, self.serial, arguments, is_shell)
        except Exception as error:
            print('蓝牙诊断未记录操作前现场：'+type(error).__name__+'；不改变原操作结果。', file=sys.stderr)
            return None

    def _diagnostic_end(self, token, success):
        if token is None:
            return
        try:
            import bluetooth_diagnostics
            bluetooth_diagnostics.end_command(token, success)
        except Exception as error:
            print('蓝牙诊断未记录操作后现场：'+type(error).__name__+'；需另行保存现场。', file=sys.stderr)

    def permission_help(self, tool):
        operation = {"pm": "grant", "appops": "set"}[tool]
        for arguments in ((tool, "help"), (tool,)):
            failure = None
            try:
                output = self.shell(*arguments)
            except CommandFailure as error:
                failure, output = error, error.output
            if command_signature(output, operation):
                return output
            if len(arguments) == 2 and re.search(r"(?i)\bunknown command\b[^\r\n]*\bhelp\b", output):
                continue
            if failure is not None:
                raise failure
            break
        raise ValueError("系统帮助未确认 " + tool + " " + operation + " 命令")

    def current_user(self):
        try:
            value = self.shell("am", "get-current-user")
        except ValueError:
            value = ""
        if re.fullmatch(r"[0-9]+", value):
            return int(value)
        activity = self.shell("dumpsys", "activity", "activities")
        users = set(re.findall(r"mResumedActivity:\s*ActivityRecord\{[^\r\n}]*\bu([0-9]+)\b", activity))
        if len(users) != 1:
            raise ValueError("无法唯一核对前台用户；请先在电视打开 Quiet TV")
        return int(users.pop())


HISENSE_REFRESH_PACKAGE = "com.hisense.vidaaassistant"
HISENSE_REFRESH_FINGERPRINT = "Hisense/VIDAA_TV/MSD6A828:5.1.1/LVY48C/01.02.40.01:user/release-keys"


def hisense_refresh_supported(adb, sdk, user, brand, manufacturer):
    return (sdk == 22 and user == 0 and brand.lower() == "hisense" and manufacturer.lower() == "hisense"
            and adb.shell("getprop", "ro.build.fingerprint") == HISENSE_REFRESH_FINGERPRINT)


def hisense_hidden(dump):
    rows = re.findall(r"(?m)^\s*User 0:([^\r\n]+)", dump)
    if (len(rows) != 1 or not re.search(r"\binstalled=true\b", rows[0])
            or not re.search(r"\benabled=[01]\b", rows[0])):
        raise ValueError("上游刷新包未安装、已禁用或当前用户状态不明，未修改厂商包")
    state = re.search(r"\bhidden=(true|false)\b", rows[0])
    if state is None:
        raise ValueError("上游刷新包隐藏状态不明，未修改厂商包")
    return state[1] == "true"


def repair_hisense_accessibility(adb, package, pm_help, record):
    """Explicit Aerial #285 workaround; restore the verified hidden baseline even on failure."""
    own = package + "/home.quiet.tv.HomeGuardService"

    def check():
        if adb.current_user() != 0:
            raise ValueError("前台用户已改变，停止海信恢复；保留恢复记录")

    def run(*command):
        try:
            output = adb.shell(*command)
        except (ValueError, subprocess.TimeoutExpired) as error:
            record({"command": command, "status": "failed", "exit": getattr(error, "exit", None), "output": str(error)})
            raise
        record({"command": command, "output": output})
        return output

    def get(key):
        return run("settings", "--user", 0, "get", "secure", key).strip()

    def accepted():
        current = get("enabled_accessibility_services")
        entries = [canonical_home(entry) for entry in current.split(":")]
        return get("accessibility_enabled") == "1" and own in entries

    def write():
        check()
        current = get("enabled_accessibility_services")
        entries = [entry for entry in current.split(":") if entry and entry != "null" and canonical_home(entry) != own]
        entries.append(own)
        run("settings", "--user", 0, "put", "secure", "enabled_accessibility_services", ":".join(dict.fromkeys(entries)))
        check()
        run("settings", "--user", 0, "put", "secure", "accessibility_enabled", 1)

    check()
    if accepted():
        return
    write()
    if accepted():
        return
    if get("accessibility_enabled") != "0":
        raise ValueError("无障碍配置读回不一致，未修改厂商包")
    check()
    before = run("dumpsys", "package", HISENSE_REFRESH_PACKAGE)
    if not hisense_hidden(before):
        raise ValueError("固件未接受无障碍设置；上游刷新包原本未隐藏，未修改厂商包")
    unhide = ["pm", "unhide", *user_options(pm_help, "unhide", 22, 0), HISENSE_REFRESH_PACKAGE]
    hide = ["pm", "hide", *user_options(pm_help, "hide", 22, 0), HISENSE_REFRESH_PACKAGE]
    check()
    record({"hisense_refresh": "unhide_pending", "package": HISENSE_REFRESH_PACKAGE, "hidden_before": True,
            "package_before": before, "restore_command": hide})
    failure = None
    try:
        run(*unhide)
        if hisense_hidden(run("dumpsys", "package", HISENSE_REFRESH_PACKAGE)):
            raise ValueError("刷新包未解除隐藏")
        write()
        if not accepted():
            raise ValueError("包状态刷新后固件仍未接受无障碍设置")
    except (ValueError, subprocess.TimeoutExpired) as error:
        failure = error
    finally:
        try:
            check()
            run(*hide)
            if not hisense_hidden(run("dumpsys", "package", HISENSE_REFRESH_PACKAGE)):
                raise ValueError("刷新包恢复隐藏未读回")
            record({"hisense_refresh": "restored", "hidden_after": True})
        except (ValueError, subprocess.TimeoutExpired) as restore:
            raise ValueError("刷新包恢复隐藏未确认，请保留恢复记录并重新连接；原错误：" + str(failure or "无")) from restore
    if failure is not None:
        raise failure
    if not accepted():
        raise ValueError("恢复包隐藏状态后无障碍设置未保持，守护未确认")


def confirm_adb(adb, args, confirmed):
    if not confirmed or confirmed.get("keepAdb") is not args.keep_adb:
        raise ValueError("应用未读回确认 ADB 保持选项；已完成的授权保留")
    if args.keep_adb:
        status = confirmed.get("adb", {})
        if not all(status.get(key) is True for key in ("supported", "selected", "ready", "settingEnabled")):
            raise ValueError("ADB 常开配置未确认，不能仅凭偏好已保存报告完成")
        if adb.current_user() != args.user or adb.shell("settings", "get", "global", "adb_enabled") != "1":
            raise ValueError("ADB 调试开关未读回为开启，或前台用户已变化")


def confirm_required_services(adb, args, selected, record=None):
    """MFTR0's notification recovery is required; observe binding without replaying setup writes."""
    deadline = time.monotonic() + 10
    while True:
        if adb.current_user() != args.user:
            raise ValueError("前台用户已改变，停止守护绑定核验")
        output = adb.shell("am", "broadcast", "--include-stopped-packages", "--user", args.user,
                           "-a", args.package + ".CONFIGURE_HOME_GUARD",
                           "-n", args.package + "/home.quiet.tv.HomeGuardSetupReceiver",
                           "--ei", "user", args.user, "--ez", "inspect", "true")
        state = broadcast_data(output)
        if record is not None:
            record({"type": "guard_binding_readback", "output": output})
        if (not re.search(r"\bresult=-1\b", output) or not state or state.get("schemaVersion") != 1
                or state.get("package") != args.package or state.get("paused") is not False
                or state.get("supported") is not True or selected not in state.get("candidates", [])
                or canonical_home(state.get("selected", "")) != selected):
            raise ValueError("守护绑定核验身份或路线已变化，保留当前配置")
        permissions = state.get("permissions", {})
        if permissions.get("notificationRequired") is not True:
            raise ValueError("小米待机恢复条件已变化，请重新核对配置")
        if (state.get("configurationProblem") == "" and state.get("accessibilityAllowed") is True
                and state.get("accessibilityBound") is True and permissions.get("notificationAllowed") is True
                and permissions.get("notificationBound") is True):
            print("小米待机恢复的通知授权、通知绑定和无障碍绑定已读回；实体唤醒仍待验收。")
            return
        if time.monotonic() >= deadline:
            raise ValueError("小米待机恢复未就绪：通知授权=" + str(permissions.get("notificationAllowed"))
                             + "，通知绑定=" + str(permissions.get("notificationBound"))
                             + "，无障碍绑定=" + str(state.get("accessibilityBound"))
                             + "；保留当前配置，不能以同步恢复代替本机通知恢复验收")
        time.sleep(0.5)


def configure_adb_only(args, adb, sdk, package, inspection, port):
    """Keep maintenance access without enabling or changing any HOME guard route."""
    if not inspection.get("adbOnlySupported"):
        raise ValueError("已安装 APK 不支持独立 ADB 保持；需更新 APK，不改桌面路线")
    if sdk < 21 and args.keep_adb and inspection.get("adb", {}).get("permissionGranted") is not True:
        raise ValueError("安卓4需要应用已拥有写安全设置权限；不自动提权或把 ADB 连接当作授权")
    broadcast = ["am", "broadcast", "--include-stopped-packages", "--user", args.user,
                 "-a", args.package + ".CONFIGURE_HOME_GUARD", "-n", args.package + "/home.quiet.tv.HomeGuardSetupReceiver",
                 "--ei", "user", args.user, "--ez", "adb_only", "true", "--ez", "keep_adb", str(args.keep_adb).lower()]
    if port is not None:
        broadcast += ["--ei", "adb_port", port]
    plan = [broadcast]
    if sdk >= 21:
        options = user_options(adb.permission_help("pm"), "grant", sdk, args.user)
        plan.insert(0, ["pm", "grant", *options, args.package, "android.permission.WRITE_SECURE_SETTINGS"])
    print("计划：独立配置 ADB 保持，保留桌面路线及暂停选择。")
    if not args.apply:
        for command in plan:
            print("shell " + " ".join(shlex.quote(str(value)) for value in command))
        return
    before = {"serial": args.serial, "user": args.user, "package_before": package, "inspection": inspection,
              "adb_enabled_before": adb.shell("settings", "get", "global", "adb_enabled"), "plan": plan}
    descriptor = os.open(args.record, os.O_WRONLY | os.O_CREAT | os.O_EXCL, 0o600)
    with os.fdopen(descriptor, "w", encoding="utf-8") as handle:
        json.dump(before, handle, ensure_ascii=False, indent=2)
        handle.flush(); os.fsync(handle.fileno())
    results = args.record.with_name(args.record.name + ".results.jsonl")
    descriptor = os.open(results, os.O_WRONLY | os.O_CREAT | os.O_EXCL, 0o600)
    with os.fdopen(descriptor, "w", encoding="utf-8") as handle:
        for command in plan:
            if adb.current_user() != args.user:
                raise ValueError("前台用户已改变，停止 ADB 配置")
            handle.write(json.dumps({"attempt": command}, ensure_ascii=False) + "\n")
            handle.flush(); os.fsync(handle.fileno())
            try:
                output = adb.shell(*command)
            except (ValueError, OSError, subprocess.TimeoutExpired) as error:
                handle.write(json.dumps({"command": command, "error": str(error)}, ensure_ascii=False) + "\n")
                raise
            handle.write(json.dumps({"command": command, "output": output}, ensure_ascii=False) + "\n")
            if command is broadcast:
                print(output)
                if not re.search(r"\bresult=-1\b", output):
                    raise ValueError("应用未确认独立 ADB 配置；已完成的授权保留")
                confirmed = broadcast_data(output)
                confirm_adb(adb, args, confirmed)
                if port is not None and (confirmed.get("adbPort") != port or confirmed.get("adbPortSupported") is not True):
                    raise ValueError("ADB 恢复端口未读回确认")
    print("ADB 保持选项已读回；未改变桌面路线。重启后实际连接尚未验收。")


def configure(args, adb):
    if adb.run("get-state") != "device":
        raise ValueError("需要已授权的 ADB 连接")
    sdk = int(adb.shell("getprop", "ro.build.version.sdk"))
    profile = verify_identity(adb, sdk)
    if adb.current_user() != args.user:
        raise ValueError("指定用户不是当前前台用户")
    if sdk < 21 and (sdk < 17 or not getattr(args, "adb_only", False)):
        raise ValueError("旧版仅开放 API17～20 的独立 ADB 开关恢复；API19 桌面守护使用维护入口")
    keep_adb = getattr(args, "keep_adb", None)
    adb_only = getattr(args, "adb_only", False)
    native_observer = getattr(args, "native_observer", False)
    resume = getattr(args, "resume", False)
    restore_record = getattr(args, "restore_record", None)
    if restore_record and (args.pause or args.home or adb_only or native_observer or resume or getattr(args, "direct_home", False) or keep_adb is not None):
        raise ValueError("权限恢复不能同时配置桌面或 ADB")
    if native_observer and (args.pause or adb_only or getattr(args, "direct_home", False)):
        raise ValueError("原桌面观察不能同时暂停、独立配置 ADB 或启用直接按键补偿")
    if resume and (args.pause or adb_only):
        raise ValueError("恢复守护不能同时暂停或独立配置 ADB")
    if adb_only and (keep_adb is None or args.pause or args.home or getattr(args, "direct_home", False)):
        raise ValueError("独立 ADB 配置需明确保持选项，不能同时修改桌面路线或暂停")
    if args.pause and keep_adb is not None:
        raise ValueError("暂停不能同时修改 ADB 保持选项")
    package = adb.shell("dumpsys", "package", args.package)
    user_state = re.search(r"(?m)^\s*User " + str(args.user) + r":([^\n]+)", package)
    if not user_state or not re.search(r"\binstalled=true\b", user_state[1]) or re.search(r"\b(?:hidden|suspended)=true\b|\benabled=[2-9]\b", user_state[1]):
        raise ValueError("当前用户上的 Quiet TV 未安装、被隐藏或已停用")
    if not re.search(r"(?<![\w.$])home\.quiet\.tv(?:\.|/\.)HomeGuardSetupReceiver(?![\w.$])", package):
        raise ValueError("已安装 APK 不包含电脑守护配置入口；请先核对并更新到包含本修复的版本")
    if restore_record:
        return restore_appops(args, adb, sdk)
    if args.pause:
        command = ["am", "broadcast", "--include-stopped-packages", "--user", args.user,
                   "-a", args.package + ".CONFIGURE_HOME_GUARD", "-n", args.package + "/home.quiet.tv.HomeGuardSetupReceiver",
                   "--ei", "user", args.user, "--ez", "pause", "true"]
        if not args.apply:
            print("仅预览，未修改电视：shell " + " ".join(shlex.quote(str(value)) for value in command))
            return
        descriptor = os.open(args.record, os.O_WRONLY | os.O_CREAT | os.O_EXCL, 0o600)
        with os.fdopen(descriptor, "w", encoding="utf-8") as handle:
            json.dump({"serial": args.serial, "user": args.user, "package_before": package, "plan": [command]}, handle, ensure_ascii=False, indent=2)
        if adb.current_user() != args.user:
            raise ValueError("前台用户已改变，未暂停")
        output = adb.shell(*command)
        print(output)
        if not re.search(r"\bresult=-1\b", output):
            raise ValueError("应用未确认暂停；已安装 APK 可能不支持该入口")
        print("中转已暂停；系统默认 HOME 保持原状，原桌面保护不解除。")
        return
    direct_home = getattr(args, "direct_home", False)
    if direct_home and args.home:
        raise ValueError("直接 HOME 补偿不能同时指定原桌面")
    port_candidate = legacy_tcp_port(args.serial, sdk) if keep_adb else None
    selected = canonical_home(args.home or "")
    if selected:
        from home_capabilities import real_home
        if not real_home(selected):
            raise ValueError("所选组件不是可用的原桌面，未配置守护")
    inspection = None
    if args.apply or direct_home or native_observer or resume or keep_adb is not None:
        # New APKs answer without changing preferences or enabling the guard. Old APKs
        # reject inspect before the explicit enable branch; retain their existing setup path.
        output = adb.shell("am", "broadcast", "--include-stopped-packages", "--user", args.user,
                           "-a", args.package + ".CONFIGURE_HOME_GUARD",
                           "-n", args.package + "/home.quiet.tv.HomeGuardSetupReceiver",
                           "--ei", "user", args.user, "--ez", "inspect", "true")
        inspection = broadcast_data(output)
        if re.search(r"\bresult=-1\b", output) and inspection and inspection.get("schemaVersion") == 1:
            if inspection.get("package") != args.package or not inspection.get("adbOnlySupported" if adb_only else "supported"):
                raise ValueError("应用身份或守护能力不匹配，未修改权限")
            if not adb_only and inspection.get("paused") and not resume:
                raise ValueError("守护已暂停；明确恢复时使用 --resume，未修改权限")
            if native_observer and (inspection.get("nativeObserverSupported") is not True
                    or inspection.get("nativeObserverAvailable") is not True
                    or canonical_home(inspection.get("resolvedHome", "")) != args.package + "/home.quiet.tv.HomeActivity"):
                raise ValueError("已安装 APK 或系统 HOME 不支持直接 HOME 原桌面观察，未修改权限")
            if keep_adb and inspection.get("adb", {}).get("supported") is not True:
                raise ValueError("已安装 APK 未确认 ADB 保持能力；需更新或核对档位，未修改权限")
            if adb_only:
                pass  # No stock HOME selection is needed to keep maintenance access.
            elif direct_home:
                if not inspection.get("directHomeAvailable"):
                    raise ValueError("本机设备或系统 HOME 不适用直接按键补偿；未修改权限")
            else:
                homes = inspection.get("candidates", [])
                resolved = inspection.get("resolvedHome", "")
                selected = selected or inspection.get("selected") or (resolved if resolved in homes else "") or (homes[0] if len(homes) == 1 else "")
                if not selected or selected not in homes:
                    raise ValueError("原主页未唯一确定或已失效，请使用 --home 指定本机候选；未修改权限")
        elif direct_home or native_observer or resume or keep_adb is not None:
            raise ValueError("已安装 APK 未提供所需 HOME／ADB 能力核对；未修改权限")
    port_to_write = port_candidate if inspection and inspection.get("adbPortSupported") is True else None
    if keep_adb and port_candidate and not args.apply:
        print("已识别传统 TCP 端口 " + str(port_candidate) + "；执行时核对 APK 端口保存能力。")
    if keep_adb and args.apply and port_candidate and port_to_write is None:
        print("本机/API 或 APK 未确认传统 TCP 端口恢复能力；仅配置调试开关恢复，网络常开仍需验证。")
    elif keep_adb and args.apply and port_candidate is None:
        print("未取得适用的传统 TCP 端口（USB、未知标识或 Android11+）；不猜测端口，仅配置调试设置恢复。")
    if adb_only:
        return configure_adb_only(args, adb, sdk, package, inspection, port_to_write)
    pm_help = adb.permission_help("pm")
    ops_help = adb.permission_help("appops")
    pm_user = user_options(pm_help, "grant", sdk, args.user)
    ops_user = user_options(ops_help, "set", sdk, args.user)
    ops_get_user = user_options(ops_help, "get", sdk, args.user)
    plan = [["pm", "grant", *pm_user, args.package, "android.permission.WRITE_SECURE_SETTINGS"]]
    if sdk >= 23:
        plan.append(["appops", "set", *ops_user, args.package, "SYSTEM_ALERT_WINDOW", "allow"])
    vendor = " ".join(adb.shell("getprop", key) for key in ("ro.product.manufacturer", "ro.product.brand")).lower().split()
    if (args.apply and sdk == 34 and set(vendor).intersection(("xiaomi", "redmi"))
            and selected == "com.mitv.tvhome/com.mitv.tvhome.MainActivityUserMode"
            and adb.shell("getprop", "ro.product.model") == "MiTV-MFTR0"
            and adb.shell("getprop", "ro.product.device") == "freeguy"
            and (not inspection or inspection.get("patchwallRecoverySupported") is not True)):
        raise ValueError("已安装 APK 缺少此小米机型的待机恢复适配，请先更新；未修改权限")
    if not direct_home and (inspection and inspection.get("homeEventUsageSupported") is True or sdk <= 23 or "xiaomi" in vendor or "redmi" in vendor or selected.startswith("com.jamdeo.tv.vod/")
            or sdk == 25 and selected.startswith("com.amazon.tv.launcher/")):
        plan.append(["appops", "set", *ops_user, args.package, "GET_USAGE_STATS", "allow"])
    vendor_before = {}
    optional_before = {}
    if sdk >= 33:
        optional_before["ACCESS_RESTRICTED_SETTINGS"] = probe_appop(adb, ops_get_user, args.package, "ACCESS_RESTRICTED_SETTINGS")
    brand = adb.shell("getprop", "ro.product.brand")
    manufacturer = adb.shell("getprop", "ro.product.manufacturer")
    hisense = hisense_refresh_supported(adb, sdk, args.user, brand, manufacturer)
    if re.search(r"\b(?:tcl|ffalcon|iffalcon)\b", brand + " " + manufacturer, re.I):
        # TCL's process-start gate is independent of accessibility. Probe names rather than
        # hard-coding numeric app-op IDs shared with unrelated Android permissions.
        for operation in TCL_START_OPS:
            optional_before[operation] = probe_appop(adb, ops_get_user, args.package, operation)
            if optional_before[operation]["status"] == "supported":
                vendor_before[operation] = optional_before[operation]["output"]
    for operation, before in optional_before.items():
        if before["status"] == "unsupported":
            print("本机不支持命名权限：" + operation + "；不使用数字编号替代。")
        elif before["mode"] != "allow":
            plan.append(["appops", "set", *ops_user, args.package, operation, "allow"])
    if any(optional_before[op]["mode"] != "allow" for op in vendor_before) and command_signature(ops_help, "write-settings"):
        plan.append(["appops", "write-settings"])
    # Old firmware has no cmd. Its notification list is merged by the app with its granted permission.
    if sdk >= 27:
        try:
            help_text = adb.shell("cmd", "notification", "help")
        except CommandFailure as error:
            # Android 12 can print valid command help with exit status 255.
            help_text = error.output if error.exit == 255 and not ERROR_OUTPUT.search(error.output) else ""
        except ValueError:
            help_text = ""
        if "user_id" in command_signature(help_text, "allow_listener"):
            plan.append(["cmd", "notification", "allow_listener",
                         args.package + "/home.quiet.tv.HomeGuardRevivalListener", args.user])
    broadcast = ["am", "broadcast", "--include-stopped-packages", "--user", args.user, "-a", args.package + ".CONFIGURE_HOME_GUARD",
                 "-n", args.package + "/home.quiet.tv.HomeGuardSetupReceiver", "--ei", "user", args.user,
                 "--ez", "enable", "true"]
    if direct_home:
        broadcast += ["--ez", "direct_home", "true"]
    if native_observer:
        broadcast += ["--ez", "native_observer", "true"]
    if resume:
        broadcast += ["--ez", "resume", "true"]
    if getattr(args, "match_package", False):
        broadcast += ["--ez", "match_package", "true"]
    if selected:
        broadcast += ["--es", "home", selected]
    if keep_adb is not None:
        broadcast += ["--ez", "keep_adb", str(keep_adb).lower()]
    if port_to_write is not None:
        broadcast += ["--ei", "adb_port", port_to_write]
    plan.append(broadcast)
    if not args.apply:
        print("仅预览，未修改电视。确认原主页及授权范围后，使用 --apply --record <新的私有记录路径> 执行：")
        if not selected and not direct_home:
            print("执行时先核对应用所选原主页；VIDAA 原主页可能还需要 GET_USAGE_STATS。")
        if hisense:
            print("若无障碍写入被固件丢弃，仅对原本隐藏的 com.hisense.vidaaassistant 临时 unhide，恢复无障碍后还原 hide；原桌面保留。")
        for command in plan:
            print("shell " + " ".join(shlex.quote(str(value)) for value in command))
        return
    # Save original settings and grant state before the first write, without replacing any baseline.
    record = {"serial": args.serial, "user": args.user, "package": args.package, "sdk": sdk, "identity_profile": profile,
              "fingerprint": adb.shell("getprop", "ro.build.fingerprint"), "optional_appops_before": optional_before,
              "tcl_appops_before": vendor_before, "inspection": inspection,
              "hisense_refresh_fingerprint": HISENSE_REFRESH_FINGERPRINT if hisense else None,
              "package_before": package, "plan": plan,
              "adb_port_candidate": port_candidate, "adb_port_to_write": port_to_write,
              "adb_enabled_before": adb.shell("settings", "get", "global", "adb_enabled"),
              "accessibility_enabled_before": adb.shell("settings", "--user", args.user, "get", "secure", "accessibility_enabled"),
              "accessibility_before": adb.shell("settings", "--user", args.user, "get", "secure", "enabled_accessibility_services"),
              "notification_before": adb.shell("settings", "--user", args.user, "get", "secure", "enabled_notification_listeners"),
              "appops_before": adb.shell("appops", "get", *ops_get_user, args.package)}
    descriptor = os.open(args.record, os.O_WRONLY | os.O_CREAT | os.O_EXCL, 0o600)
    with os.fdopen(descriptor, "w", encoding="utf-8") as handle:
        json.dump(record, handle, ensure_ascii=False, indent=2)
        handle.write("\n")
    results_path = args.record.with_name(args.record.name + ".results.jsonl")
    descriptor = os.open(results_path, os.O_WRONLY | os.O_CREAT | os.O_EXCL, 0o600)
    os.close(descriptor)
    def record_result(value):
        with results_path.open("a", encoding="utf-8") as handle:
            handle.write(json.dumps(value, ensure_ascii=False) + "\n")

    for command in plan:
        if adb.current_user() != args.user:
            raise ValueError("前台用户已改变，停止后续配置；已完成的授权保留")
        optional_op = command[-2] if command[:2] == ["appops", "set"] and command[-2] in optional_before else None
        if optional_op and probe_appop(adb, ops_get_user, args.package, optional_op).get("mode") != optional_before[optional_op]["mode"]:
            raise ValueError("权限原值已改变，停止配置：" + optional_op)
        try:
            try:
                output = adb.shell(*command)
            except CommandFailure as error:
                if command[0] == "appops" and "GET_USAGE_STATS" in command and "Unknown operation" in error.output:
                    output = adb.shell(*(value if value != "GET_USAGE_STATS" else "android:get_usage_stats" for value in command))
                elif command[:2] == ["cmd", "notification"] and re.search(r"(?i)securityexception|unknown command|not allowed", error.output):
                    output = "通知授权不可用，继续核对应用内同步恢复"
                else:
                    raise
        except (ValueError, subprocess.TimeoutExpired) as error:
            detail = "ADB 命令超时，结果未确认" if isinstance(error, subprocess.TimeoutExpired) else str(error)
            with results_path.open("a", encoding="utf-8") as handle:
                handle.write(json.dumps({"command": command, "status": "failed", "exit": getattr(error, "exit", None), "output": detail}, ensure_ascii=False) + "\n")
            raise ValueError("配置步骤失败（" + " ".join(map(str, command)) + "）：" + detail
                             + "；已完成的授权保留") from error
        with results_path.open("a", encoding="utf-8") as handle:
            handle.write(json.dumps({"command": command, "output": output}, ensure_ascii=False) + "\n")
        if command is broadcast:
            print(output)
            confirmed = broadcast_data(output)
            if (hisense and confirmed and confirmed.get("problem") == "无障碍权限未开启"
                    and confirmed.get("enabled") and not confirmed.get("accessibilityAllowed")):
                repair_hisense_accessibility(adb, args.package, pm_help, record_result)
                if adb.current_user() != args.user:
                    raise ValueError("前台用户已改变，停止后续配置；已完成的授权保留")
                output = adb.shell(*broadcast)
                record_result({"command": broadcast, "after_hisense_refresh": True, "output": output})
                print(output)
            required_binding = (confirmed and confirmed.get("enabled") is True
                                and confirmed.get("permissions", {}).get("notificationRequired") is True)
            if required_binding:
                confirm_required_services(adb, args, selected, record_result)
            if not re.search(r"\bresult=-1\b", output) and not required_binding:
                raise ValueError("应用未确认全部权限配置完成；已完成的授权保留，请检查上方结果")
            confirmed = broadcast_data(output)
            if keep_adb is not None:
                confirm_adb(adb, args, confirmed)
            if port_to_write is not None and (not confirmed or confirmed.get("adbPort") != port_to_write
                    or confirmed.get("adbPortSupported") is not True):
                raise ValueError("ADB 恢复端口未读回确认；已完成的授权保留")
            if port_to_write is not None:
                print("ADB 恢复端口已保存并读回：" + str(port_to_write) + "；重启／唤醒后的网络重连仍待验收。")
            if direct_home:
                if not confirmed or not confirmed.get("directHomeConfigured"):
                    raise ValueError("直接 HOME 路线未读回确认；已完成的授权保留")
            if native_observer and (not confirmed or confirmed.get("nativeObserverConfigured") is not True):
                raise ValueError("直接 HOME 原桌面观察未读回确认；已完成的授权保留")
        if optional_op:
            operation = command[-2]
            if adb.current_user() != args.user:
                raise ValueError("前台用户已改变，停止后续配置；已完成的授权保留")
            after = adb.shell("appops", "get", *ops_get_user, args.package, operation)
            with results_path.open("a", encoding="utf-8") as handle:
                handle.write(json.dumps({"type": "appop_change", "operation": operation,
                                         "beforeMode": optional_before[operation]["mode"], "readback": after,
                                         "allowed": appop_allowed(after, operation)}, ensure_ascii=False) + "\n")
            if not appop_allowed(after, operation):
                raise ValueError("可选守护权限未读回 allow：" + operation + "；已完成的授权保留")
    print("权限已配置；实际绑定、实体 HOME、冷启动及待机唤醒仍需逐项验证。")


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--serial", required=True, help="本次明确选定且已授权的电视")
    parser.add_argument("--user", type=int, required=True, help="已经核对的前台用户，不预设 0")
    parser.add_argument("--package", choices=["home.quiet.tv", "com.coocaa.quiettv", "com.ts.launcher"], default="home.quiet.tv")
    parser.add_argument("--direct-home", action="store_true", help="配置已核对的 MiBOX3 直接 HOME 按键补偿，不要求原桌面")
    parser.add_argument("--native-observer", action="store_true", help="已确认厂商绕过默认 HOME 时，保留 Quiet TV HOME 并观察原桌面")
    parser.add_argument("--match-package", action="store_true", help="可选：按原桌面包名识别多页面/alias 桌面（默认关闭，仅精确匹配不命中时显式开启）")
    parser.add_argument("--resume", action="store_true", help="明确恢复已暂停的守护")
    parser.add_argument("--restore-record", type=Path, help="守护暂停后，仅恢复此记录中本次新增的可选 AppOps")
    parser.add_argument("--home", help="本机实际检测到的原主页组件；多候选时指定")
    parser.add_argument("--adb", default="adb")
    parser.add_argument("--apply", action="store_true", help="执行所选授权配置；--adb-only 不启用守护")
    parser.add_argument("--pause", action="store_true", help="暂停全部中转，不修改系统 HOME 或授予权限")
    parser.add_argument("--adb-only", action="store_true", help="独立配置 ADB 保持，不启用守护或改变桌面路线")
    adb_choice = parser.add_mutually_exclusive_group()
    adb_choice.add_argument("--keep-adb", dest="keep_adb", action="store_const", const=True, default=None,
                            help="明确开启支持档位的 ADB 设置恢复，重启后实际连接另行验收")
    adb_choice.add_argument("--no-keep-adb", dest="keep_adb", action="store_const", const=False,
                            help="明确关闭 ADB 设置恢复；省略两项则保持原选择")
    parser.add_argument("--record", type=Path, help="新的本机私有授权前记录，不覆盖")
    args = parser.parse_args()
    if args.user < 0 or (args.home and not re.fullmatch(r"[A-Za-z0-9_]+(?:\.[A-Za-z0-9_]+)+/[A-Za-z0-9_.$]+", args.home)):
        parser.error("用户或原主页组件格式无效")
    if args.apply and not args.record:
        parser.error("执行配置必须使用 --record 保存原始状态")
    if args.pause and (args.home or args.direct_home):
        parser.error("暂停不能同时选择原主页或直接 HOME 补偿")
    if args.pause and args.keep_adb is not None:
        parser.error("暂停不能同时修改 ADB 保持选项")
    if args.pause and args.match_package:
        parser.error("暂停不能同时修改包名匹配选项")
    if args.direct_home and args.home:
        parser.error("直接 HOME 补偿不能同时指定原主页")
    try:
        configure(args, ComputerAdb(args.adb, args.serial))
    except (OSError, ValueError, subprocess.TimeoutExpired) as error:
        print("配置未完成：" + str(error), file=sys.stderr)
        return 1
    return 0


if __name__ == "__main__":
    sys.exit(main())
