# 品牌、固件与接管路线

[统一入口](../AGENT.md)。首次接管或 HOME 修复进入本页；仅检查、升级、恢复沿用原意图，不借此重新接管。用户只输入统一入口的请求，Agent 负责检测、解释并选择工具，不要求用户决定脚本参数。

## 上游方法及采用范围

核对 [cleanyourtv 的固定源码版本](https://github.com/Gathin23/cleanyourtv/tree/d4ac32c344987ae4e8faf1ee32d8b9572fb57fe3)。上游通过 [PROMPT.md](https://github.com/Gathin23/cleanyourtv/blob/d4ac32c344987ae4e8faf1ee32d8b9572fb57fe3/PROMPT.md)组织现场检测，结合 examples、设备报告及 tools/disable.sh、tools/recovery.py、launcher/build-and-install.sh 实现默认 HOME、可逆禁用和恢复。不是按品牌运行一份通用解锁脚本，亦有明确无法接管的固件。

Quiet TV 复用自己的签名 APK、权限接口和恢复记录，采用上游现场能力检查、真实 HOME 识别、Wi-Fi 依赖保护、保留启动依赖及逐场景验收方法。不运行上游批量精简、不安装上游桌面、不复制其他设备的禁用清单；上游关闭 ADB 的收尾偏好不覆盖本项目用户选择的 ADB 保持。上游改包名的观察不等于获得系统签名或系统权限。

这里的“解锁”指在用户自有电视、现有授权通道内打开调试、配置 HOME 和已实现的厂商路由，不指 root、解锁 Bootloader、刷机、恢复出厂或通用绕过认证。没有 ADB 时先按[连接分流](connect.md#adb开启与连接分流)指导现场授权；不是 Android 的 Tizen、webOS、Roku、SmartCast、Vega、Linux VIDAA 不进入 APK／ADB 路线。VIDAA 品牌本身不能判断操作系统。

### 默认桌面与守护补充

本次还对照了 [CleanYourTV 的机型排障记录](https://github.com/Gathin23/cleanyourtv/blob/2e51b2920d3c1162cdc1cbbcb760ff745a34e29a/docs/TROUBLESHOOTING.md) 和 [Quiet TV 的 INCO 反馈](https://github.com/BeatsAD/quiet-tv/issues/143)。以下限制不会增加任何机型的停用资格。

| 现场证据 | 处理与复核 |
| --- | --- |
| 创维系统服务 `com.smartdevice.global.service` 与 Google TV 桌面共存 | 多用户或无法确认只有一个用户时保留 launcherx。单用户仍需按原有条件核对，尤其要实测设置键和信号源键。 |
| TCL `G10_4K_US_NF`，API 34，`UTT2.250416.001 AU12` | 保留 launcherx 和设置向导，避免循环重启。英国版 AU02 不套用这条限制。 |
| [极米 Z9X DOHKO](https://github.com/Gathin23/cleanyourtv/blob/2e51b2920d3c1162cdc1cbbcb760ff745a34e29a/docs/devices/xgimi-z9x-dohko-android14.md) 指定指纹 | 保护 `com.xgimi.home`，不新增接管路线。 |
| 当前用户默认 HOME 或前台为 setupwraith 的 RecoveryActivity | 停止接管与重启验证。按原记录先恢复 Google TV 桌面，再恢复向导和默认值，保留 ADB 并检查画面。 |
| CVTE 实体键同时携带 HOME 和 COMMON_HOME | 标准包与旧安卓包支持组合请求。比较报告中的 `home` 和 `commonHome`，再从其他应用按实体键。组合请求仍进原桌面时保留原包，评估守护。 |
| 海信工厂菜单或蓝牙升级页也声明 HOME | `com.hisense.uifac` 和 `com.telink.lt` 不作为恢复或守护目标。 |

选择 launcherx 守护时按实际主页组件识别。语音搜索、账号选择、系统设置和信号源需单独测试。Quiet TV 返回可见后仅短时复查一次，只有更新的原主页前台证据才允许补偿。桌面锁定自动修复后，同次开机一分钟内再丢失默认值会暂停本次开机的自动恢复。确认进入新一次开机后才解除该限制。系统已选其他桌面、写入未确认等情况仍须手动核对。

小米 PatchWall 唤醒复查只采用本次唤醒后的前台记录。复查实体 HOME 时还要确认从视频、HDMI 或设置页唤醒不会被旧的主页记录带回桌面。

覆盖升级前后均确认 Quiet TV 为系统 HOME 时，安装器带 HOME 类别打开并记录 `upgrade_home_tasks`。同一用户出现多个 HomeActivity 任务时保留现场，核对主页键和返回键。任务、服务绑定和用户实测结果分别记录。

## 连接前的厂商入口

先检查已有连接；未开启时转[ADB开启指引](adb.md)，读取[资料表](adb-devices.md)对应品牌的全部方法。优先对应型号，匹配不到或方法无效就把同品牌其他路径列为备选，逐个指导用户尝试；缺少固件不阻塞，菜单不符就换下一种。保留各方法来源和验证状态，不把试用候选说成已适配本机。

ADB资料的上游报告、入口完整性和Quiet TV本机验证分别记录。它们不写入 `device-presets.json.devices`，也不增加禁用或HOME接管资格；本页下方使用的 `device-presets.json.references` 仍是另一组固定版本HOME风险参考。ADB连通不能证明安装、实体HOME或电源场景通过。

## AI 实际调用

在[任务工具](session.md)固定目标、用户、工具和恢复目录后，先运行默认只读检测：

```sh
python3 agent_session.py run --session "$SESSION_DIR" --tool device_adaptation --
```

工作区直接检查也可用以下底层命令；已经建立任务时使用上方包装，不另建一套记录：

```sh
python3 scripts/device_adaptation.py --serial "$TV_SERIAL" --user "$TV_USER" --record "$NEW_ROUTE_DIR"
```

工具读取固件身份、当前用户 HOME 候选、解析、设置能力、系统包、厂商属性及需要时的 Wi-Fi 创建者，生成私有 `home-routes.json`，不启动应用、不注入 HOME、不执行应用广播或写入。报告包含：

- `routes`：标准 HOME、VIDAA、HOME.JM、精确禁用、Google HOME、兼容守护的候选和缺失条件。
- `preserveOriginalReason`、`setupWifiBlocker`：保留原桌面或设置向导的实际原因。
- `knownRisks`：按报告中已知型号／API／构建或完整指纹匹配的上游风险线索，保留固定源码来源；不是本机验证。
- `unknown`：未取得的查询；不得补成默认值或当作失败证据。
- `requiredChecks`：实体 HOME、用户观察的重启／冷启动／唤醒及恢复验收。

`candidate` 只表示值得进入现有预览，不能直接执行禁用或宣布可用。实际安装包还须具备所需组件与接口。`device-presets.json.devices` 是精确执行资格，`references` 只用于调查和保留依赖；上游报告不自动授予禁用权限。旧 `disableVerified` 字段不代表实体 HOME、冷启动、唤醒及恢复全通过，必须读取 evidence 备注并验收。

统一请求中对“满足精确适配规则及恢复条件时禁用已确认原桌面”的明确选择可沿用，不反复询问同一授权；先向用户说明本机实际对象与影响，再按现有工具预览及执行。底层安装器未显式指定专项路线时仍保留原桌面；没有该选择的请求亦然。授权不扩展到其他系统应用，也不把社区参考变成执行资格。

## 路线顺序与执行

| 现场条件 | Agent 动作 | 效果边界 |
| --- | --- | --- |
| 已有有效配置 | 沿用原路线、暂停状态和恢复基线 | 更新不重新接管 |
| Quiet TV 是真实 HOME 候选，固件支持当前用户设置 | 首选 `configure_boot_home.py`，保留原桌面 | 默认值读回后仍验实体 HOME、开机 |
| 实际厂商开机指针绕过默认 HOME | 预览现有 VIDAA／`jm` 路线，核对组件、用户、原属性与写权限 | 不是所有海信／坚果都适用；不能扩大到其他属性 |
| 原桌面竞争 HOME，且精确规则／Google 条件允许 | 列明包、影响、恢复办法，按用户已有明确选择执行 `verified`／`google` 专项 | 保留数据；禁用后重设 HOME；不以禁用试错 |
| 固件保留原桌面但支持兼容守护 | `configure_home_guard.py`，核对无障碍、所需通知／用量统计／后台启动能力 | 可先显示原桌面再跳转，称“兼容接管”，不称首屏直达 |
| API19 已安装包声明 `adb-home-guard-v1`，且本机 ADB 可授权连接 | 按[API19 本机 ADB 守护](home.md#api19-本机-adb-桌面守护)显式配置原桌面完整组件及端口 | 电视端观察及跳转，默认不启用；重启后 ADB 可用及脱离电脑运行另验 |
| API18 已安装包声明 `window-home-guard-v1`，用户明确选择兼容守护 | 按[API18 窗口守护](home.md#api18-窗口桌面守护)合并登记无障碍并保存实际系统 HOME 组件 | 保留默认 HOME，须验证绑定、真实页面事件与实体场景，不依赖本机 ADB |
| 厂商 HOME 类别、已安装代理或专用包 | 按[适配规则](../DEVICE_ADAPTATION.zh-CN.md)检查已适配代理／同包名路线 | 不临时构建助手、不覆盖已有独立助手 |
| API24+ 解锁前 HOME 或存储异常 | 按[HOME 专项](home.md)核对实际 APK 的 Direct Boot 与启动日志 | 属于启动兼容，不是额外权限；新增助手须独立开发与发布 |
| 用户提出原厂同名空壳替换 | 按[同包名空壳候选路线](home.md#原厂同包名空壳中转候选路线)只读核对原厂路径、包名／组件、签名、启动依赖和恢复条件 | 不是现有自动路线；文件移除属于独立专项，不从接管授权推导，不先删除原件试错 |
| 以上能力缺失、明确拒绝或证据不足 | 保存实际错误、已完成项和恢复记录，继续不依赖失败结果的只读检查；列明缺失条件及待适配项 | 接管未完成；不转交用户到应用设置页手动接管，不循环试写、卸载或隐藏 |

统一安装器 `--goal takeover` 也记录路线报告。当前 HOME 已确认为小米／Redmi 的 PatchWall 时默认保留该原桌面并配置守护。其他标准包优先走标准 HOME；明确被系统拒绝且读回确认原 HOME 未改变、也未写入厂商属性时，可以继续配置守护。专项路线通过原有 `--adaptation-route` 指定。标准 HOME 写入后实体按键／开机失败时，采集真实前台、启动日志与原记录，再按证据修复；断连或结果未确认时先核对现场。

API19 按实际命令、当前用户和恢复条件判断标准 HOME，不按版本直接拒绝。`configure_boot_home.py` 的命令检测失败与 `configure_home_guard.py` 不支持 API21 以下是两项独立结果，保留各自命令和错误。守护不适用时不再提示“执行时尝试守护”，由 Agent 继续核对本机厂商路线；没有精确资格不得以禁用原桌面试错。系统桌面选择入口只有实际检测存在并可打开时才可作为候选，不能预设 Quiet TV 设置里有切换按钮。

## 已纳入的品牌差异

| 平台／报告 | 采用方法与限制 |
| --- | --- |
| Google TV | 先识别真实 launcher；setupwraith 的 RecoveryActivity、FallbackHome、系统设置、工厂测试和输入播放器不能算可用恢复桌面。禁用 setupwraith 前检查 Wi-Fi 创建者，属于它或无法读取则停止该禁用，先由用户在系统网络设置处理再复查。 |
| Sony | 中国固件可能用当贝，海外固件用 Google HOME；按实际组件及固件匹配。动态 TLS 调试端口随启动变化，不能承诺固定 5555。 |
| Xiaomi／Redmi | 精确固件规则与守护分开。`Success`、无障碍绑定、软件注入与实体 HOME 分开验证。disable-user 被拒绝不改用 uninstall／hide／block 试错；Android 4.x 没有通用守护。 |
| Hisense Android／VIDAA | 优先确认默认 HOME 及已支持的厂商属性；无障碍窗口事件缺失时核对现有用量统计补偿。NOVA72691 指定固件有停用原桌面卡启动报告，保留原 HOME；不能把上游未测属性当已验证方案。 |
| TCL／FFALCON | 安装校验、自启动策略、无障碍绑定与按键过滤分别处理。[T05的MT9655_4K_CN／Android 14 AU01报告](adb-devices.md#tcl)经USB授权进入ADB，不外推其他MT9655机型；T06的98C12L仍保留受阻状态。遇到安装拒绝转[TCL 专项](tcl.md)。G09 开启按键过滤前后实测音量长按，不清空其他服务。 |
| Skyworth／Coocaa | 8R40_K5C 与 7T861_A23 的启动依赖不同；保护各报告的原 HOME 与 ADB 设置依赖。8S61/API19 报告 disable 受限且 block 会卡启动，不换命令绕过；专用助手必须与本机及目标包匹配。 |
| CVTE／海尔等平台 | 存在 `com.cvte.*` 且无精确固件资格时保留原桌面，先验默认 HOME 与冷启动；不启动工厂／生产菜单探测用途。 |
| Acer R4_GTV 指定固件 | 上游报告设置向导冷启动被重新启用，导致恢复页面循环；保留 launcherx 与 setupwraith，评估守护。待机通过不能代替冷启动。 |

## 验收与继续

任务工具在执行接管配置时自动加入 `physical_home,user_reboot,cold_boot,user_wake,recovery` 必需项；这只要求证据，不授权重启或切电源。按用户授权测试，缺项保持 pending，能力受限记 LIMITED，失败记 FAIL，不把配置返回 0 当成“已完成”。网络 ADB 保持再加 `network_adb_after_reboot` 并实际重连。连接器或脚本缺少本页时报告尚未发布，不拿最新源码替代旧工具。

分别记录“系统默认 HOME”“开机首个可操作桌面”“最终前台”“实体 HOME”“播放／HDMI／设置及遥控器功能”“恢复可用”。原厂 LOGO、动画与广告单独判断；守护跳转成功不表示原桌面从未显示。测试前后比较 HOME／包状态，若固件重启改回，不自动重复禁用。保护原记录；无需清理历史文件或用户数据。
