# 安装与恢复说明已按任务拆分

用户和 Agent 请从[统一短入口](AGENT.md)开始。已有链接仍可使用，下方只指向当前步骤，不需要逐项读取。

## 当前交付范围

见[连接、检测与工具准备](agent/connect.md)。

## 复制安装请求

见[连接、检测与工具准备](agent/connect.md)。

## 版本选择：包含预发布，避免误装历史包

见[安装与首次接管](agent/install.md)。

## 分包选择与覆盖升级

见[安装与首次接管](agent/install.md)。

## 统一安装入口

见[安装与首次接管](agent/install.md)。

### 原始验收输出

见[安装与首次接管](agent/install.md)。

## Agent 操作顺序

见[连接、检测与工具准备](agent/connect.md)。

## 海信开机接管排查

见[HOME、守护与 ADB 配置](agent/home.md)。

### AI 实际调用的开机桌面脚本

见[HOME、守护与 ADB 配置](agent/home.md)。

### 线索来源与适用边界

见[HOME、守护与 ADB 配置](agent/home.md)。

### 按现场证据分流

见[HOME、守护与 ADB 配置](agent/home.md)。

### 轻量启动中转候选路线

见[HOME、守护与 ADB 配置](agent/home.md)。

### 原桌面、动画与恢复

见[HOME、守护与 ADB 配置](agent/home.md)。

## TCL／雷鸟安装受限候选方案

见[TCL／雷鸟安装受限处理](agent/tcl.md)。

### 默认路线：relay 包与现有桌面守护

见[TCL／雷鸟安装受限处理](agent/tcl.md)。

### 识别实际失败（临时停用安装器的独立方案）

见[TCL／雷鸟安装受限处理](agent/tcl.md)。

### 临时安装与恢复

见[TCL／雷鸟安装受限处理](agent/tcl.md)。

### 专用脚本 `scripts/tcl_setup.py`

针对搭载 CyberUI 等存在“校验器拒装 + `boot_app_componentname` 覆盖默认 HOME + 禁止自启”三道锁的 TCL / 雷鸟机型，可使用 [tcl_setup.py](../scripts/tcl_setup.py) 分步执行（需先 `adb connect <IP:端口>` 并由用户确认目标设备）：

1. **只读探测并保存基线**：`python3 scripts/tcl_setup.py --serial <IP:端口> probe --save-baseline`
2. **绕过校验器安装标准包**：`python3 scripts/tcl_setup.py --serial <IP:端口> install <标准版APK>`（在 `try...finally` 中临时禁用并强制恢复 `com.android.packageinstaller`，随后拉回已安装 APK 核对 SHA-256）
3. **设置默认 HOME、开机进入与兜底守护**：`python3 scripts/tcl_setup.py --serial <IP:端口> configure`（设置系统默认 HOME、检测到原厂值时改写 `boot_app_mode` 与 `boot_app_componentname`、放行 `APP_AUTO_START`/`APP_ASSOC_START`，并以冒号追加方式保留原有小T助手等无障碍服务后重绑 `HomeGuardService`）
4. **重启验证（全程勿碰遥控器）**：`python3 scripts/tcl_setup.py --serial <IP:端口> verify-reboot --confirm-reboot`
5. **卸载前必做还原**：卸载 Quiet TV 前**必须先执行** `python3 scripts/tcl_setup.py --serial <IP:端口> restore` 并确认 `boot_app_componentname` 已回读为原厂组件，否则可能开机黑屏或卡 Logo。

## 已有安装：覆盖校验与仅更新

见[保留数据升级](agent/update.md)。

## 首次安装：试用、默认桌面与可选管理

见[安装与首次接管](agent/install.md)。

## 失败时直接在 AI 对话显示

见[验证、失败报告与交付](agent/acceptance.md)。

## 结果要求

见[验证、失败报告与交付](agent/acceptance.md)。

## 请求恢复原桌面

见[恢复原桌面与历史配置](agent/restore.md)。

## 兼容守护的权限与范围

见[HOME、守护与 ADB 配置](agent/home.md)。

## ADB 常开与重启验收

见[HOME、守护与 ADB 配置](agent/home.md)。

## 电脑维护：检查、修复与恢复

见[电脑维护指南](AGENT_ADAPT.zh-CN.md)。
