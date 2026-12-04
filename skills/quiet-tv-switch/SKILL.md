---
name: quiet-tv-switch
description: 通过电脑为 Android 电视安装、升级、适配修复或恢复 Quiet TV，保留数据、既有路线和原始恢复记录。
---

# Quiet TV 电脑助手

用户只需说明要安装、升级、修复或恢复原桌面。先读取[统一短入口](https://beatsad.github.io/quiet-tv/agent.md)，再按意图只读取对应分支，不预读全部说明或厂商文档。

- **同步机制与安全边界**：从同一次 `latest.json` 下载并校验工具、说明与规则；通过 `agent_session.py` 记录每一步，中断后先 `resume` 核对现场再继续。遵守 `agent.md` 中的红线（不卸载原桌面、不清数据、不猜恢复值、不精简无关系统应用；旧 APK 缺接口时停止依赖步骤）。本地 `scripts/inspect_tv.py` 可辅助只读采集，不能替代恢复基线。
- **参考资料**：仅在明确需要历史入口时才读取[旧操作参考](references/operations.md)。
- **交付验收**：必要的电视授权、实体按键和电源测试请用户实机配合；完成后按 `agent.md` 与 `acceptance.md` 逐项汇报实际结果与恢复方法，未测不报通过。
