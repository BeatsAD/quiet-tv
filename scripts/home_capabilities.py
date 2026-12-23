#!/usr/bin/env python3
"""Read-only HOME route advice and preconditions, based on observed firmware capabilities."""
import re
import subprocess

from verify_install import (HOME, HOME_ARGS, COMMON_HOME, RECOVERY_WARNING, google_recovery,
                            check_recovery, recovery_windows, component, help_text, resolver)
import configure_home_guard as guard

PROPERTIES = {'brand': 'ro.product.brand', 'manufacturer': 'ro.product.manufacturer',
              'model': 'ro.product.model', 'device': 'ro.product.device',
              'product': 'ro.product.name', 'display': 'ro.build.display.id'}
SETUP = 'com.google.android.tungsten.setupwraith'
GOOGLE = ('com.google.android.apps.tv.launcherx', 'com.google.android.tvlauncher')
CHECKS = ('physical_home', 'user_reboot', 'cold_boot', 'user_wake', 'recovery')


def real_home(value):
    """A HOME claimant can be a recovery placeholder, settings, factory test or input player."""
    if not value or '/' not in value:
        return False
    package, activity = value.split('/', 1)
    return (package not in ('android', SETUP, 'com.android.settings', 'com.android.tv.settings',
                            'com.android.provision', 'com.jmgo.tv', 'com.jmgo.fallbackhome',
                            'com.hisense.uifac', 'com.telink.lt', 'com.xiaomi.mitv.tvplayer',
                            'com.tcl.tv', 'com.skyworth.tv', 'com.hisilicon.tvui', 'com.stv.appdaemon',
                            'com.letv.lekids', 'com.cvte.factory.at')
            and not activity.endswith(('FallbackHome', 'RecoveryActivity', 'ResolverActivity'))
            and not re.search(r'(?i)factory|production|(?:^|\.)fac(?:\.|$)', package))


def matching_references(references, identity):
    # References can restrict a risky action or guide investigation, never grant write eligibility.
    return [ref for ref in references if ref.get('match') and
            all(identity.get(key) == value for key, value in ref['match'].items())]


def preserve_reason(identity, packages, original, references, selected=None):
    stock = original.split('/')[0]
    for ref in matching_references(references, identity):
        if stock in ref.get('preservePackages', []):
            return ref['limitations']
    policy = (selected or {}).get('home', {})
    exact = policy.get('disableVerified') and guard.canonical_home(policy.get('component', '')) == original
    if any(name.startswith('com.cvte.') for name in packages) and not exact:
        return '检测到 CVTE 平台且无本固件精确禁用规则；保留原桌面，先验证默认 HOME 和冷启动'
    return ''


def launcherx_blocker(identity, packages, read, user):
    # Only the US AU12 build is known to loop. GB AU02 must stay eligible.
    build = identity['display'] + ' ' + identity['fingerprint']
    if (identity['sdk'] == 34 and 'G10_4K_US_NF' in (identity['product'], identity['device'])
            and re.search(r'\bUTT2\.250416\.001[ /]+AU12\b', build)):
        return 'TCL G10 美版 AU12 停用 Google TV 桌面有循环重启风险，保留原桌面并使用守护'
    if 'com.smartdevice.global.service' in packages:
        raw = read('userCount', 'sh', '-c', "pm list users | sed 's/:[^}]*}/:}/'")
        ids = re.findall(r'(?m)^\s*UserInfo\{(\d+):[^\n]*\}', raw)
        if ids != [str(user)] or raw.count('UserInfo{') != 1:
            return '创维服务存在多用户启动风险，未确认只有一个系统用户，保留 Google TV 桌面'
    return ''


def setup_wifi_blocker(text):
    owners = re.findall(r'\bcname=([^\s,\]}]+)', text)
    if not owners or any(not re.fullmatch(r'[A-Za-z_][\w]*(?:\.[A-Za-z_][\w]*)+', owner) for owner in owners):
        return '无法确认保存的 Wi-Fi 创建者，不禁用 Google 设置向导'
    if any(SETUP in owner for owner in owners):
        return 'Google 设置向导持有保存的 Wi-Fi；先由用户在系统设置重新配置网络，再重新检查'
    return ''


def role_home_command(adb, sdk, user):
    """Android 10+ fallback when set-home-activity is missing or overridden by RoleManager."""
    if sdk < 29:
        return None
    try:
        usage = help_text(adb, 'cmd', 'role')
        options = guard.user_options(usage, 'add-role-holder', sdk, user)
        return ['cmd', 'role', 'add-role-holder', *options, 'android.app.role.HOME']
    except (ValueError, OSError, subprocess.TimeoutExpired):
        return None


def collect(adb, device, references=(), selected=None):
    """Only system reads: no broadcasts, launches, installs, discovery, reboots or settings writes."""
    unknown = {}
    def read(name, *args):
        try:
            return adb.shell(*args)
        except (ValueError, OSError, subprocess.TimeoutExpired) as error:
            unknown[name] = str(error)
            return ''

    identity = {key: read(key, 'getprop', value) for key, value in PROPERTIES.items()}
    identity.update(sdk=device['sdk'], fingerprint=device['fingerprint'])
    homes, setter = set(), None
    for tool in (('cmd', 'package'), ('pm',)):
        try:
            usage = help_text(adb, *tool)
            query = guard.user_options(usage, 'query-activities', device['sdk'], device['user'])
        except (ValueError, OSError, subprocess.TimeoutExpired):
            continue
        raw = read('homeCandidates', *tool, 'query-activities', '--brief', *query, *HOME_ARGS)
        if not raw:
            continue
        homes = {value for line in raw.splitlines() if (value := component(line))}
        try:
            options = guard.user_options(usage, 'set-home-activity', device['sdk'], device['user'])
            setter = [*tool, 'set-home-activity', *options]
        except ValueError:
            pass
        break
    if setter is None:
        setter = role_home_command(adb, device['sdk'], device['user'])
    if not homes:
        unknown['homeCandidates'] = '未取得当前用户的 HOME 候选'
    try:
        resolve = resolver(adb, device['sdk'], device['user'])
        resolved = read('resolvedHome', *resolve)
        actual = component(resolved)
    except (ValueError, OSError, subprocess.TimeoutExpired) as error:
        actual = ''
        unknown['resolvedHome'] = str(error)
    # Package identities only; do not export the full system package dump in the advice.
    package_dump = read('packages', 'dumpsys', 'package')
    packages = set(re.findall(r'(?m)^\s*Package \[([\w.]+)\]', package_dump))
    if not packages:
        unknown['packages'] = '未取得系统包身份，不能确认厂商启动依赖'
    own = read('quietPackage', 'dumpsys', 'package', 'home.quiet.tv')
    native = bool(setter and HOME in homes and real_home(actual))
    risks = matching_references(references, identity)
    reason = preserve_reason(identity, packages, actual, references, selected)
    launcherx = launcherx_blocker(identity, packages, read, device['user']) if GOOGLE[0] in packages or any(
        h.startswith(GOOGLE[0] + '/') for h in homes) else ''
    if google_recovery(actual):
        reason = RECOVERY_WARNING
    elif actual.split('/')[0] in (GOOGLE[0], SETUP):
        reason = reason or launcherx
    cvte = any(name.startswith('com.cvte.') for name in packages)
    common = None
    if cvte and actual:
        common = component(read('commonHome', *resolve, '-c', COMMON_HOME))
    wifi = read('wifi', 'dumpsys', 'wifi') if any(h.startswith(SETUP + '/') for h in homes) else ''
    setup_blocker = setup_wifi_blocker(wifi) if any(h.startswith(SETUP + '/') for h in homes) else ''
    vendor = set((identity['brand'] + ' ' + identity['manufacturer']).lower().split())
    stock_guard = (device['sdk'] >= 21 and bool(vendor.intersection(('xiaomi', 'redmi')))
                   and actual.startswith('com.mitv.tvhome/') and actual in homes)
    tcl_power_on = None
    if (device['user'] == 0 and vendor.intersection(('tcl', 'ffalcon', 'iffalcon'))
            and actual.startswith('com.tcl.cyberui/') and 'com.tcl.ttvs' in packages):
        tcl_power_on = {
            'mode': read('tclBootMode', 'settings', '--user', '0', 'get', 'system', 'boot_app_mode'),
            'component': read('tclBootComponent', 'settings', '--user', '0', 'get', 'system', 'boot_app_componentname'),
            'verified': False,
        }
    properties = {key: read(key, 'getprop', key) for key in ('persist.vt.use_home_pkg', 'persist.sys.home.selectpkg')}
    policy = (selected or {}).get('home', {})
    def route(name, possible, detail):
        return dict(route=name, status='candidate' if possible else 'unconfirmed', detail=detail)
    routes = [route('native', native, '保留原桌面；实际 APK 核验后由 configure_boot_home.py 配置并读回'),
              route('vidaa', bool(device['user'] == 0 and vendor.intersection(('hisense', 'vidaa', 'vidda'))
                                  and any(h.startswith('com.jamdeo.tv.vod/') for h in homes)
                                  and properties['persist.vt.use_home_pkg'] in ('com.jamdeo.tv.vod', 'home.quiet.tv')),
                    '核对实际系统 HOME 和厂商属性；属性可读不代表可写或重启有效'),
              route('jm', bool(device['user'] == 0 and 'com.jm.jmlauncher' in packages),
                    '由专项预览另验 HOME.JM 组件、系统包和原属性，不按 JMGO 品牌直接套用'),
              route('verified', bool(policy.get('disableVerified') and not policy.get('disableRetestRequired') and not reason),
                    reason or ('历史实验规则待复验，保留已有恢复资格，不新增禁用' if policy.get('disableRetestRequired')
                               else '仅精确固件规则授予禁用候选资格；证据备注和实体验收另看')),
              route('google', bool(setter and HOME in homes and
                                   (actual.split('/')[0] in GOOGLE or actual.startswith(SETUP + '/') and
                                    len([h for h in homes if h.split('/')[0] in GOOGLE and real_home(h)]) == 1)
                                   and not reason and not setup_blocker and packages),
                    reason or setup_blocker or '先确认系统初始化及恢复基线；可选禁用须明确选择'),
              route('guard', device['sdk'] >= 21 and 'HomeGuardService' in own,
                    '保留原桌面，核验绑定、事件、自启动和实体按键；可能先显示原桌面再跳转'),
              route('legacy-adb', device['sdk'] == 19 and 'LegacyAdbHomeGuardService' in own,
                    '新 APK 的 API19 本机 ADB 守护；须确认原桌面完整组件、端口、应用独立授权及断开电脑后的开机，不修改系统 HOME'),
              route('legacy-window', device['sdk'] == 18 and 'LegacyWindowHomeGuardService' in own,
                    'API18 窗口守护候选；须由实际 APK 确认 window-home-guard-v1、原主页与真实窗口，配置后另验绑定和实体 HOME，不修改默认 HOME')]
    return dict(schemaVersion=1, identity=identity, user=device['user'], home=actual, preferStockGuard=stock_guard,
                tclPowerOn=tcl_power_on,
                homeCandidates=sorted(homes), realHome=real_home(actual), setter=setter,
                cvte=cvte, commonHome=common, launcherxBlocker=launcherx,
                routes=routes, preserveOriginalReason=reason, setupWifiBlocker=setup_blocker,
                knownRisks=risks, unknown=unknown, requiredChecks=list(CHECKS),
                next='沿用有效路线；检测到当前小米 PatchWall 时优先守护；其他设备有标准 HOME 时优先使用；专项单独核对',
                note='candidate 仅为配置候选，不是开机验收。ADB、APK安装、HOME、禁用、首屏及广告分别报告。')


def check_stock_change(adb, device, selected, references, original, targets):
    """Recheck only destructive HOME handover preconditions before any package change."""
    advice = collect(adb, device, references, selected)
    if 'packages' in advice['unknown']:
        raise ValueError(advice['unknown']['packages'])
    reason = preserve_reason(advice['identity'], ['com.cvte.'] if advice['cvte'] else [],
                             original, references, selected)
    if GOOGLE[0] in targets:
        reason = reason or advice['launcherxBlocker']
        if not reason:
            check_recovery(advice['home'], recovery_windows(adb), device['user'])
    if reason:
        raise ValueError('原桌面须保留：' + reason)
    if not real_home(original):
        raise ValueError('恢复基线不是可用原桌面，不能禁用 HOME 候选')
    if SETUP in targets:
        blocker = setup_wifi_blocker(adb.shell('dumpsys', 'wifi'))
        if blocker:
            raise ValueError(blocker)
    return advice
