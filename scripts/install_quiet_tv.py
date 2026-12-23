#!/usr/bin/env python3
"""Preview or install a published Quiet TV APK, optionally configure HOME, then print evidence."""
import argparse
import json
from pathlib import Path
import re
import shlex
import subprocess
import sys
import time
from types import SimpleNamespace
import zipfile
import configure_home_guard as guard
import configure_boot_home as boot
import device_adaptation as adaptation
import device_maintenance as maintenance
import computer_resources as resources
import install_tcl as tcl
from verify_install import HOME, HOME_ARGS, COMMON_HOME, collect, component, help_text, resolver

INDEX = "https://beatsad.github.io/quiet-tv/latest.json"
RELEASES = "https://github.com/BeatsAD/quiet-tv/releases/download/"


def read_index(snapshot=None):
    data = json.loads(Path(snapshot).read_text(encoding='utf-8')) if snapshot else resources.read_json(INDEX + "?check=" + str(time.time_ns()))
    if not isinstance(data, dict) or data.get("schemaVersion") != 1 or not isinstance(data.get("releases"), list):
        raise ValueError("发布版本索引无效")
    return data


def choose(index, sdk, abis, installed=None, mode="standard", version=None):
    candidates = []
    compatibilities = {"legacy14", "legacy19"} if sdk < 21 else {"standard"}
    for release in index["releases"]:
        name = release.get("versionName", "")
        if not re.fullmatch(r"\d+\.\d+\.\d+", name) or version and name != version:
            continue
        for asset in release.get("assets", []):
            if (asset.get("packageName") != tcl.PACKAGE or asset.get("compatibility") not in compatibilities
                    or asset.get("homeMode") != mode or not isinstance(asset.get("minSdk"), int)
                    or asset["minSdk"] > sdk or not isinstance(asset.get("abis"), list)
                    or not tcl.compatible_abis(asset["abis"], abis)):
                continue
            if (not isinstance(asset.get("versionCode"), int) or asset["versionCode"] <= 0
                    or not re.fullmatch(r"[a-f0-9]{64}", asset.get("sha256") or "")
                    or not isinstance(asset.get("signerSha256"), list) or not asset["signerSha256"]
                    or any(not isinstance(value, str) or not re.fullmatch(r"[a-f0-9]{64}", value) for value in asset["signerSha256"])
                    or not isinstance(asset.get("bytes"), int) or asset["bytes"] <= 0
                    or not isinstance(asset.get("url"), str) or not asset["url"].startswith(RELEASES)):
                continue
            if installed and (asset["signerSha256"] != installed["signers"]
                              or asset["versionCode"] < installed["version_code"]
                              or asset["versionCode"] == installed["version_code"] and asset["sha256"] != installed["sha256"]):
                continue
            matched = next((i for i, abi in enumerate(abis) if abi in asset["abis"]), len(abis))
            # Prefer the system's first supported ABI; universal and single-ABI APKs are alternatives.
            rank = (tuple(map(int, name.split("."))), -matched, -len(asset["abis"]))
            candidates.append((rank, {**asset, "versionName": name}))
    if not candidates:
        raise ValueError("没有满足系统、架构、HOME 形态及覆盖升级条件的已发布 " + mode + " 包；未降级、构建或改装历史包")
    return max(candidates, key=lambda entry: entry[0])[1]


def download(asset, destination):
    return resources.download(asset['url'], destination, asset['sha256'], size=asset['bytes'])


def pull(adb, sdk, user, destination, pm_help):
    options = guard.user_options(pm_help, "path", sdk, user)
    paths = [line[8:] for line in adb.shell("pm", "path", *options, tcl.PACKAGE).splitlines() if line.startswith("package:")]
    if len(paths) != 1 or not paths[0].startswith("/"):
        raise ValueError("已安装路径不明确或为 split APK，未执行单 APK 覆盖")
    adb.run("pull", paths[0], str(destination), timeout=120)


def check_apk(metadata, sha256, sdk, abis, installed=None, asset=None):
    if (metadata["package"] != tcl.PACKAGE or metadata["sha256"] != sha256
            or metadata["min_sdk"] > sdk or not tcl.compatible_abis(metadata["abis"], abis)):
        raise ValueError("APK 包名、校验值、系统或架构不符")
    if asset:
        fields = {"version_name": "versionName", "version_code": "versionCode", "min_sdk": "minSdk",
                  "signers": "signerSha256", "abis": "abis", "home_mode": "homeMode"}
        if any(metadata[key] != asset[field] for key, field in fields.items()):
            raise ValueError("APK 实际元数据与选定发布配置不符")
    if installed:
        if metadata["signers"] != installed["signers"] or metadata["version_code"] < installed["version_code"]:
            raise ValueError("签名冲突或需要降级，未覆盖")
        if metadata["version_code"] == installed["version_code"] and metadata["sha256"] != installed["sha256"]:
            raise ValueError("相同构建号文件不同，未覆盖")
        if metadata["home_mode"] != installed["home_mode"]:
            raise ValueError("已有包 HOME 形态不同，需单独确认迁移")


def optional_package_absent(arguments, error):
    # Sony may print a domain-verification warning while dumping an absent package.
    if (len(arguments) != 3 or tuple(arguments[:2]) != ("dumpsys", "package")
            or arguments[2] not in ("com.ts.launcher", "com.coocaa.quiettv")
            or not isinstance(error, guard.CommandFailure) or error.exit != 0):
        return False
    package = re.escape(arguments[2])
    return (re.search(r"(?m)^\s*Unable to find package: " + package + r"\s*$", error.output) is not None
            and not re.search(r"Package \[" + package + r"\]", error.output)
            and all(line.strip() == "Failure printing domain verification information"
                    for line in error.output.splitlines() if guard.ERROR_OUTPUT.search(line)))


class RecordedAdb(guard.ComputerAdb):
    """Keep the failing command and original output visible, including legacy shell exits."""
    def __init__(self, executable, serial, journal):
        super().__init__(executable, serial)
        self.journal = journal

    def identity(self):
        return tcl.Adb.identity(self)

    def run(self, *arguments, timeout=20):
        try:
            return super().run(*map(str, arguments), timeout=timeout)
        except (ValueError, OSError, subprocess.TimeoutExpired) as error:
            self.failed(arguments, error)
            raise

    def shell(self, *arguments):
        try:
            return super().shell(*arguments)
        except (ValueError, OSError, subprocess.TimeoutExpired) as error:
            if optional_package_absent(arguments, error):
                self.journal.event("optional_package_absent", package=arguments[2], basis="dumpsys reported absent; exit=0")
                return ""
            if maintenance.is_help_result(arguments, error):
                self.journal.event("help_result", command=list(arguments), exit=error.exit, output=error.output)
            else:
                self.failed(("shell", shlex.join([str(value) for value in arguments])), error)
            raise

    def failed(self, arguments, error):
        command = shlex.join([self.executable, "-s", self.serial, *map(str, arguments)])
        self.journal.event("command_failed", command=command, exit=getattr(error, "exit", None), output=str(error))
        print("命令失败：" + command + "\n原始错误：" + str(error), file=sys.stderr, flush=True)


def unchanged_user(adb, user):
    if adb.current_user() != user:
        raise ValueError("前台用户已变化，停止后续修改；已完成步骤保留在记录中")


def configured_stock_guard(snapshot):
    routes = snapshot.get('routes', {})
    original = snapshot.get('originalHome')
    return (bool(original) and snapshot.get('systemHome') == original
            and routes.get('homeRoute') == 'RELAY' and routes.get('relaySource') == 'OBSERVER'
            and routes.get('automatic') is True and not snapshot.get('paused'))


def home_tasks(text, user):
    # Repeated activity records within a single task are not duplicate desktop tasks.
    tasks = {}
    for line in text.splitlines():
        task = re.search(r'\bTask(?:Record)?\{[^}]*?#(\d+)\b[^}]*?\btype=(home|standard)\b', line)
        if task:
            tasks[task[1]] = task[2]
    ids = {task for owner, value, task in re.findall(r'\bActivityRecord\{\S+\s+u(\d+)\s+([\w.]+/[\w.$]+)\s+t(\d+)\b', text)
           if int(owner) == user and guard.canonical_home(value) == HOME}
    return {task: tasks.get(task, "unknown") for task in sorted(ids)}


def launch_installed(adb, sdk, user, original, standard, journal):
    # Keep the existing home task on upgrades. Never send an implicit HOME to a chooser.
    as_home = (standard and original == HOME
               and component(adb.shell(*resolver(adb, sdk, user))) == HOME)
    intent = HOME_ARGS if as_home else ()
    unchanged_user(adb, user)
    output = adb.shell("am", "start", "--user", user, "-W", *intent, "-n", HOME)
    journal.event("launch", output=output, asHome=as_home)
    if "Status: ok" not in output or guard.ERROR_OUTPUT.search(output):
        raise ValueError("未确认应用启动：" + output)
    if as_home:
        try:
            # Keep only task ids/types and Quiet TV activity records in the local journal.
            rows = adb.shell("sh", "-c", "dumpsys activity activities | grep -Eo "
                             "'Task(Record)?[{][^}]*#[0-9]+[^}]*type=(standard|home)|"
                             "ActivityRecord[{][^ ]+ u[0-9]+ home[.]quiet[.]tv/[^ ]+ t[0-9]+' || true")
            tasks = home_tasks(rows, user)
            journal.event("upgrade_home_tasks", tasks=tasks)
            if len(tasks) > 1:
                print("检测到多个 Quiet TV 桌面任务，请核对返回和主页键。已保留现场。", flush=True)
        except ValueError as error:
            journal.event("upgrade_home_tasks_unavailable", error=str(error))


def run_install(args, adb, tools, journal):
    if getattr(args, "native_observer", False) and (args.goal != "takeover" or getattr(args, "adaptation_route", None)):
        raise ValueError("原桌面观察仅用于标准接管，不能同时选择专项 HOME 路线")
    if adb.run("get-state") != "device":
        raise ValueError("需要用户已选定并授权的 ADB 目标；本工具不扫描或自动连接电视")
    unchanged_user(adb, args.user)
    sdk = int(adb.shell("getprop", "ro.build.version.sdk"))
    identity = guard.verify_identity(adb, sdk)
    device = {name: adb.shell("getprop", name) for name in tcl.PROPERTIES}
    abis = [abi for abi in (device["ro.product.cpu.abilist"] or device["ro.product.cpu.abi"]).split(",") if abi]
    if not abis:
        journal.event("device_abis_unknown", fallback="universal")
        print("设备 ABI 未确认，仅选择完整通用备用包；实际兼容性仍须由安装器及安装后核验确认。", flush=True)
    pm_help = help_text(adb, "pm")
    try:
        home_before = adb.shell(*resolver(adb, sdk, args.user))
    except ValueError as error:
        home_before = ""
        journal.event("home_query_unavailable", error=str(error))
        print("原 HOME：未确认；仅试用／更新可继续，接管需先补齐恢复基线。", flush=True)
    original = component(home_before)
    package_before = adb.shell("dumpsys", "package", tcl.PACKAGE)
    state = tcl.user_state(package_before, args.user)
    if state and not tcl.usable(state) or not state and re.search(r"(?m)^\s*User \d+:", package_before):
        raise ValueError("当前用户未启用／安装此包或其他用户保留了安装；需先确认，不自动恢复")
    if original.split("/")[0] in ("com.ts.launcher", "com.coocaa.quiettv"):
        raise ValueError("当前使用专用包名桌面，需要先核对迁移；未另装普通包")
    for special in ("com.ts.launcher", "com.coocaa.quiettv"):
        special_dump = adb.shell("dumpsys", "package", special)
        if ("home.quiet.tv.HomeActivity" in special_dump
                and re.search(r"(?m)^\s*User \d+:[^\n]*\binstalled=true\b", special_dump)):
            raise ValueError("发现已安装的专用 Quiet TV（" + special + "），请沿用同包名更新／配置路径；未另装普通包")
    unresolved = args.goal == "takeover" and original == boot.CHOOSER
    if unresolved:
        if not state or "DeviceMaintenanceReceiver" not in package_before:
            raise ValueError("系统尚未选定 HOME，请先试用安装支持确认原桌面的 Quiet TV，再确认原桌面")
        original = boot.confirmed_stock(adb, args.user)
    stock_dump = adb.shell("dumpsys", "package", original.split("/")[0]) if original else ""
    journal.event("baseline", serial=args.serial, user=args.user, identity=identity, device=device,
                  home_before=home_before, original_package=stock_dump, package_before=package_before,
                  goal=args.goal, keep_adb=args.keep_adb)
    advice = {}
    if args.goal == 'takeover':
        scope, selected = adaptation.discover(adb, args.user)
        advice = adaptation.home.collect(adb, scope, adaptation.catalog().get('references', []), selected)
        boot.check_device(adb, scope)
        journal.event('home_route_advice', advice=advice)
        (journal.directory / 'home-routes.json').write_text(json.dumps(advice, ensure_ascii=False, indent=2) + '\n', encoding='utf-8')
        print('桌面路线检查：' + json.dumps(advice, ensure_ascii=False), flush=True)
    installed = None
    if state:
        old = journal.directory / "installed-before.apk"
        pull(adb, sdk, args.user, old, pm_help)
        installed = tools.inspect(old)
    if args.goal == "update" and not installed:
        raise ValueError("未确认已有安装，不能将仅更新请求当作首次安装")
    if args.goal == "takeover" and not installed:
        raise ValueError("首次安装须先 --goal trial，记录基础试用结果后再配置接管；未安装或修改 HOME")
    index, asset = None, None
    if args.apk:
        apk_path, expected = args.apk, args.sha256
    else:
        index = read_index()
        asset = choose(index, sdk, abis, installed, installed["home_mode"] if installed else "standard")
        journal.event("selected_release", asset=asset)
        print("选定发布：" + json.dumps(asset, ensure_ascii=False), flush=True)
        expected = asset["sha256"]
        if installed and installed["sha256"] == expected:
            apk_path = journal.directory / "installed-before.apk"
        else:
            apk_path = download(asset, journal.directory / "selected.apk")
    metadata = tools.inspect(apk_path)
    if getattr(args, 'release_index', None):
        index = read_index(args.release_index)
        asset = choose(index, sdk, abis, installed, metadata['home_mode'], metadata['version_name'])
        if asset['sha256'] != expected:
            raise ValueError('预览发布索引与 APK 不匹配，未安装')
    check_apk(metadata, expected, sdk, abis, installed, asset)
    index_path = journal.directory / 'release-index.json' if index is not None else None
    if index_path:
        index_path.write_text(json.dumps(index, ensure_ascii=False, indent=2) + '\n', encoding='utf-8')
    journal.event("apk_verified", apk=metadata, path=str(apk_path.resolve()),
                  index_path=str(index_path.resolve()) if index_path else '', index_sha256=tcl.digest(index_path) if index_path else '')
    vendor = (device["ro.product.brand"] + " " + device["ro.product.manufacturer"]).lower().split()
    is_tcl = bool(set(vendor).intersection(("tcl", "ffalcon", "iffalcon")))
    keep_adb = args.keep_adb and sdk >= 21
    if args.keep_adb and not keep_adb:
        journal.event("keep_adb_unsupported")
        print("保持 ADB：当前档位未支持；独立安装／HOME 步骤继续，整体常开目标仍未完成。", flush=True)
    if args.goal == "takeover":
        wizard = (getattr(args, "adaptation_route", None) == "google"
                  and original.startswith(adaptation.SETUP + "/") and not adaptation.home.google_recovery(original))
        if (not wizard and not adaptation.home.real_home(original)) or not tcl.usable(tcl.user_state(stock_dump, args.user)):
            raise ValueError("原桌面或恢复基线未确认；Agent 须先核对原记录并继续只读检测，未执行安装及接管")
    same = installed is not None and installed["sha256"] == metadata["sha256"]
    if same and args.goal == "update":
        journal.event("unchanged_apk_verified", actual=installed)
        print("已安装 APK 与适用附件一致，无需更新；未安装、启动或重新配置。", flush=True)
        return
    install_options = guard.user_options(pm_help, "install", sdk, args.user)
    print("计划：" + ("沿用相同 APK" if same else "保留数据安装") + "；目标=" + args.goal + "；ADB 设置恢复=" + str(keep_adb), flush=True)
    # Check the selected installed APK before launching it or writing recovery/configuration state.
    native_observer = getattr(args, 'native_observer', False)
    stock_guard = (metadata['home_mode'] == 'standard' and not native_observer
                   and advice.get('preferStockGuard') is True and advice['home'] == original)
    if stock_guard and not getattr(args, 'adaptation_route', None):
        journal.event('stock_guard_preferred', home=advice['home'])
        print('检测到小米原桌面作为当前 HOME，优先保留它并配置守护。', flush=True)
    preflight_stock_guard = stock_guard
    if args.goal == 'takeover' and same and 'DeviceMaintenanceReceiver' in package_before:
        current_routes = maintenance.inspect(adb, tcl.PACKAGE, args.user)
        if current_routes.get('paused'):
            raise ValueError('守护已暂停，请通过维护流程明确恢复')
        if current_routes.get('routes', {}).get('relaySource') == 'PROXY':
            raise ValueError('已有 HOME 代理配置，请沿用原维护流程')
        preflight_stock_guard = stock_guard or (not native_observer and configured_stock_guard(current_routes))
    if (not getattr(args, "adaptation_route", None) and same and metadata["home_mode"] == "standard"
            and args.goal == "takeover" and not preflight_stock_guard):
        preflight = tcl.Journal(journal.directory / "boot-preflight")
        try:
            boot.configure(adb, args.user, tools, apk_path, preflight)
        except boot.NoNativeRoute as error:
            journal.event("boot_native_unavailable", error=str(error))
            if sdk < 21:
                raise ValueError("接管未完成：" + str(error) + "；现有兼容守护不支持 API " + str(sdk)
                                 + "。Agent 须继续核对本机适配与恢复条件，不转交用户在应用内手动接管。") from error
            print("标准开机 HOME 路线不可用：" + str(error) + "；执行时评估现有兼容守护及实际 APK 能力。", flush=True)
        finally:
            preflight.close()
    if not args.apply:
        if getattr(args, "adaptation_route", None):
            if same:
                adaptation.prepare(adb, args.user, journal, args.adaptation_route)
            else:
                print("专项路线=" + args.adaptation_route + "；安装后仍须核对本机规则、原包版本及恢复能力，不匹配则停止。")
        print("仅预览，未修改电视。核对目标和授权后，以新的 --record 目录加 --apply 执行。", flush=True)
        return
    unchanged_user(adb, args.user)
    if tcl.digest(apk_path) != expected:
        raise ValueError("APK 在执行前改变，未安装")
    if not same:
        if is_tcl:
            # Reuse the complete TCL installer; never opt into stopping its package installer.
            relay_path, relay_sha = None, None
            if index and not installed and metadata["home_mode"] == "standard":
                try:
                    relay = choose(index, sdk, abis, mode="relay", version=metadata["version_name"])
                except ValueError:
                    print("当前发布没有适配 relay 候选；若普通安装被拒将停止，不构建或停用安装器。", flush=True)
                else:
                    relay_path = download(relay, journal.directory / "relay.apk")
                    relay_sha = relay["sha256"]
            tcl_args = SimpleNamespace(**{**vars(args), "apk": apk_path, "sha256": expected,
                "relay_apk": relay_path, "relay_sha256": relay_sha, "allow_temporary_installer_disable": False,
                "install_timeout": 180, "tcast_host": args.tcast_host})
            nested = tcl.Journal(journal.directory / "tcl")
            try:
                tcl.install(tcl_args, adb, tools, nested)
            finally:
                nested.close()
            # The TCL route may have installed the validated relay alternative.
            metadata, apk_path = tools.inspect(tcl_args.apk), tcl_args.apk
        else:
            output = adb.run("install", "-r", *install_options, str(apk_path), timeout=180)
            journal.event("install", output=output)
            if not re.search(r"(?m)^Success\s*$", output):
                raise ValueError("安装命令未返回 Success：" + output)
    unchanged_user(adb, args.user)
    actual_path = journal.directory / "installed-after.apk"
    pull(adb, sdk, args.user, actual_path, pm_help)
    actual = tools.inspect(actual_path)
    if actual != metadata:
        raise ValueError("已安装 APK 与目标文件不一致，未启动或配置桌面")
    journal.event("installed_apk_verified", actual=actual)
    # Baseline exists before the first launch, which can trigger app recovery of existing settings.
    launch_installed(adb, sdk, args.user, original, metadata["home_mode"] == "standard", journal)
    if args.goal != "takeover":
        try:
            after_home = adb.shell(*resolver(adb, sdk, args.user))
        except ValueError as error:
            journal.event("home_query_unavailable_after_launch", error=str(error))
            after_home = ""
        if original and after_home and component(after_home) != original:
            journal.event("home_changed_after_launch", before=home_before, after=after_home)
            raise ValueError("安装／启动后 HOME 与原配置不同，结果需核对；未重新配置或自动恢复")
        print("安装核验完成，未主动配置 HOME 或守护；原 HOME 读回" + ("一致。" if original and after_home else "未确认。"), flush=True)
        return
    installed_dump = adb.shell("dumpsys", "package", tcl.PACKAGE)
    baseline = {}
    if "DeviceMaintenanceReceiver" in installed_dump:
        baseline = maintenance.inspect(adb, tcl.PACKAGE, args.user)
        if baseline.get("paused"):
            raise ValueError("守护已暂停，接管不覆盖暂停选择；明确恢复时使用维护 repair --resume")
        if unresolved and (component(adb.shell(*resolver(adb, sdk, args.user))) != boot.CHOOSER
                           or boot.confirmed_stock(adb, args.user) != original):
            raise ValueError('系统 HOME 或已确认的原桌面发生变化，请重新预览')
        if baseline.get('systemHome') and baseline['systemHome'] != original:
            raise ValueError('系统 HOME 已变化，请重新核对，未继续接管')
        if baseline.get('routes', {}).get('relaySource') == 'PROXY':
            raise ValueError('已有 HOME 代理配置，请沿用原维护流程')
        if not baseline.get("originalHome") and original != HOME and not wizard:
            unchanged_user(adb, args.user)
            baseline = maintenance.remember_home(adb, tcl.PACKAGE, args.user, original)
        journal.event("app_recovery_baseline", snapshot=baseline)
        if not baseline.get("originalHome") and not wizard:
            print("应用内原桌面记录缺失，请保留历史电脑安装记录用于恢复。", flush=True)
        if "adaptation-rules-v1" in baseline.get("capabilities", []):
            adaptation.sync_rules(adb, args.user, journal, apply=True)
    else:
        print("旧 APK 无电脑维护接口；恢复依赖电脑记录，新功能需更新 APK。", flush=True)
    native = False
    route = getattr(args, "adaptation_route", None)
    if not route and not native_observer and configured_stock_guard(baseline):
        stock_guard = True
        journal.event('stock_guard_reused', home=baseline['originalHome'])
    if route:
        if metadata["home_mode"] != "standard" or sdk < 21:
            raise ValueError("专项 HOME 路线需要安卓 5 及以上标准 HOME 包")
        values = adaptation.prepare(adb, args.user, journal, route)
        if keep_adb:
            adaptation.keep_adb(adb, args.user, journal)
            values = adaptation.prepare(adb, args.user, journal, route)
        adaptation.apply_plan(adb, *values[:3], values[3], journal)
        native = True
    elif metadata["home_mode"] == "standard" and not stock_guard:
        try:
            boot.configure(adb, args.user, tools, actual_path, journal, apply=True)
            native = True
        except boot.NoNativeRoute as error:
            journal.event("boot_native_unavailable", error=str(error))
            print("标准开机 HOME 路线不可用：" + str(error), flush=True)
    observer = native and (getattr(args, "native_observer", False) or maintenance.native_observer_needed(baseline))
    if getattr(args, "native_observer", False) and not native:
        raise ValueError("系统 HOME 未设置成功，不能使用直接 HOME 原桌面观察")
    if not native or observer or keep_adb and not route:
        if sdk < 21:
            raise ValueError("接管未完成：现有兼容守护不支持 API " + str(sdk)
                             + "；Agent 须核对本机适配与恢复条件，不转交用户在应用内手动接管")
        guard_args = SimpleNamespace(serial=args.serial, user=args.user, package=tcl.PACKAGE,
            adb=args.adb, apply=True, pause=False, direct_home=False, adb_only=native and not observer,
            native_observer=observer,
            home=(original if original != HOME else baseline.get("originalHome")) if not native or observer else None,
            keep_adb=True if keep_adb else None,
            record=journal.directory / "guard-before.json")
        guard.configure(guard_args, adb)
    journal.event("desktop_configured", route="native_observer" if observer else "native" if native else "guard", keep_adb_requested=keep_adb)
    if native and advice.get("cvte"):
        try:
            common = component(adb.shell(*resolver(adb, sdk, args.user), "-c", COMMON_HOME))
        except ValueError:
            common = ""
        journal.event("cvte_common_home", component=common, physicalHome=None)
        if common != HOME:
            print("CVTE 组合 HOME 未确认指向 Quiet TV，请核对实体主页键和守护。", flush=True)
    if args.keep_adb and not keep_adb:
        raise ValueError("安装／桌面步骤已执行，但当前档位不支持 ADB 保持，未满足重启常开目标")
    print("桌面配置已执行；实体 HOME、开机、唤醒和 ADB 重连等待分别验收。", flush=True)


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--serial", required=True, help="用户已确认并授权的 ADB 目标")
    parser.add_argument("--user", type=int, required=True, help="已核对的前台用户")
    parser.add_argument("--adb", default="adb")
    parser.add_argument("--record", type=Path, required=True, help="全新私有记录目录，不覆盖历史基线")
    parser.add_argument("--adaptation-route", choices=("verified", "google", "jm", "vidaa"),
                        help="AI 核对影响后明确选择专项路线；默认仍优先普通 HOME 与兼容守护")
    parser.add_argument("--goal", choices=("trial", "takeover", "update"),
                        help="默认 trial；接管须在本任务基础试用通过后显式指定 takeover")
    parser.add_argument("--native-observer", action="store_true", help="已确认厂商绕过默认 HOME 时，增加原桌面观察")
    adb_choice = parser.add_mutually_exclusive_group()
    adb_choice.add_argument("--keep-adb", dest="keep_adb", action="store_const", const=True, default=None,
                            help="开启适用设备的 ADB 设置恢复；takeover 默认开启")
    adb_choice.add_argument("--no-keep-adb", dest="keep_adb", action="store_const", const=False,
                            help="仅配置桌面，保留已有 ADB 选择")
    parser.add_argument("--apply", action="store_true", help="执行本次目标；省略时只读预览")
    parser.add_argument("--apk", type=Path, help="Agent 已核验发布来源的本地 APK；省略时按实时索引选择")
    parser.add_argument("--release-index", type=Path, help="本次预览保存的发布索引；复用原 TCL relay 候选")
    parser.add_argument("--sha256", type=str.lower, help="本地 APK 的可信发布校验值，必须与 --apk 一起给出")
    parser.add_argument("--aapt2")
    parser.add_argument("--apksigner")
    parser.add_argument("--tcast-host", help="USB 连接的 TCL 电视实际地址，交由现有安装助手核对")
    parser.add_argument("--verify-only", action="store_true", help="只采集原始验收输出，不启动应用或配置设备")
    parser.add_argument("--physical-home", action="store_true", help="用户刚按过实体 HOME；仅用于 --verify-only")
    args = parser.parse_args()
    if args.goal is None:
        args.goal = "trial"
    if args.keep_adb is None:
        args.keep_adb = args.goal == "takeover" and not args.verify_only
    if args.adaptation_route and (args.goal != "takeover" or args.verify_only):
        parser.error("专项路线仅用于明确的接管操作")
    if args.native_observer and (args.goal != "takeover" or args.verify_only or args.adaptation_route):
        parser.error("原桌面观察仅用于标准接管，不与专项路线或只读验收混用")
    if args.release_index and not args.apk:
        parser.error("预览发布索引须与已核验的本地 APK 一起使用")
    if args.user < 0 or bool(args.apk) != bool(args.sha256) or args.sha256 and not re.fullmatch(r"[a-f0-9]{64}", args.sha256):
        parser.error("用户无效，或本地 APK 未同时提供完整 SHA-256")
    if args.keep_adb and args.goal != "takeover":
        parser.error("保持 ADB 仅在明确选择 takeover 时启用；试用或仅更新保留原选择")
    if args.physical_home and not args.verify_only:
        parser.error("实体 HOME 证据须在安装／启动流程之外通过 --verify-only 单独采集")
    if args.verify_only and (args.apply or args.apk or args.keep_adb or args.goal != "trial"):
        parser.error("只读验收不能同时安装、配置或选择接管目标")
    journal = None
    adb = None
    status = 0
    try:
        journal = tcl.Journal(args.record)
        adb = RecordedAdb(args.adb, args.serial, journal)
        if args.verify_only:
            result = collect(adb, args.user, journal, args.physical_home)
            return 0 if result["physicalHome"] is True else 1 if result["physicalHome"] is False else 2
        tools = tcl.ApkTools(tcl.sdk_tool("aapt2", args.aapt2), tcl.sdk_tool("apksigner", args.apksigner))
        run_install(args, adb, tools, journal)
    except (OSError, ValueError, subprocess.TimeoutExpired, zipfile.BadZipFile, KeyboardInterrupt) as error:
        if journal:
            journal.event("incomplete", error=str(error) or "用户取消")
        print("安装流程未完成：" + (str(error) or "用户取消") + "；已完成变更请查本次私有记录，不自动重试。", file=sys.stderr)
        status = 1
    finally:
        if journal:
            if args.apply and not args.verify_only:
                try:
                    collect(adb, args.user, journal)
                except (OSError, ValueError, subprocess.TimeoutExpired) as error:
                    journal.event("acceptance_incomplete", error=str(error))
                    print("原始验收采集未完成：" + str(error), file=sys.stderr)
                    status = 1
            journal.close()
    return status


if __name__ == "__main__":
    sys.exit(main())
