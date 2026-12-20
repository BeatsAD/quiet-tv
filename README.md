<h1 align="center">Quiet TV</h1>

<p align="center"><strong>一个可以用遥控器操作、也能用手机扫码设置的开源 Android 电视桌面。</strong></p>

<p align="center">
  <a href="README.en.md">English</a>　|　<a href="https://beatsad.github.io/quiet-tv/">下载 APK</a>　|　<a href="#安装方式">安装指南</a>　|　<a href="docs/USAGE.zh-CN.md">使用指南</a>
</p>

<p align="center"><img src="docs/assets/cover.png" alt="Quiet TV 电视桌面和手机扫码设置" width="100%"></p>

把常用应用、文件夹和信号源放在顺手的位置。换上自己喜欢的壁纸，闲置时让电视显示翻页时钟、照片墙或家庭片库的电影海报。Quiet TV 桌面无内置广告，日常使用无需注册 Quiet TV 账号。

## 安装方式

| 方式 | 怎么开始 |
| --- | --- |
| **使用 AI Skill** | 将[电视桌面切换助手](skills/quiet-tv-switch/SKILL.md)安装到支持 Skill 和终端操作的电脑 AI 工具，请它为你的电视安装或配置 Quiet TV。 |
| **复制 AI 指令** | 打开[安装页](https://beatsad.github.io/quiet-tv/)，复制统一指令交给电脑 AI。安装、升级、排查与恢复共用同一个[入口](docs/AGENT.md)。 |
| **手动安装 APK** | 从[安装页](https://beatsad.github.io/quiet-tv/)或 [GitHub Releases](https://github.com/BeatsAD/quiet-tv/releases)选择 APK，按[安装指南](docs/INSTALL.zh-CN.md)操作。Android 5.0 及以上选标准档，Android 4.0–4.4 选兼容档。已有安装先核对[覆盖升级条件](docs/INSTALL.zh-CN.md#下载安装与试用)。 |

## 功能

| 功能 | 可以做什么 |
| --- | --- |
| **遥控桌面** | 首屏放常用应用，按下浏览全部应用。长按可移动、隐藏应用或放进文件夹。快捷控制可自选按钮和聚焦展开，聚焦受支持的应用时还可显示内容封面。 |
| **桌面个性化** | 切换经典布局与艺术画廊，独立显示或隐藏时间、日期、天气、问候语和快捷按钮，并实时预览。应用图标可从图标库挑选，也可上传自定义图片。 |
| **壁纸与屏保** | 使用每日壁纸、自定义图片或视频。屏保可独立设为翻页时钟、壁纸墙或影视墙。影视墙可从飞牛影视、Jellyfin、Emby、Plex 或 NAS 共享目录同步海报，同步后可离线展示。 |
| **手机扫码设置** | 同一局域网内用浏览器扫码配对。可拖动应用排序、管理文件夹、上传和裁剪图片、调整壁纸与屏保，也能向电视发送中文。完成配对后可收藏入口。 |
| **信号源与自启** | 临时切换 HDMI 等信号源，或用「看电视」直达已保存的输入。可在开机后启动指定应用，并设置等待联网或延迟启动。 |
| **儿童模式** | 家长可锁定指定应用，设置单次或按日期重复的使用时长。单次用完后可由家长重新开始。各应用可按年级和科目定时答题，也可由家长从手机发起。 |
| **文件与维护** | 在电视和手机间传文件，浏览电视存储和 U 盘，预览文件或安装 APK。可分类管理应用、备份与恢复桌面，在应用内检查更新并校验安装包。 |

动态天气壁纸的资源单独下载。电视和扫码设置网页已移除 Tailscale 组网入口。开机广告排查和系统应用管理依赖机型、固件及授权。详见[按需组件](docs/OPTIONAL_COMPONENTS.md)、[应用管理](docs/APP_MANAGEMENT.md)和[应用内更新](docs/UPDATES.md)。

## 界面

<table>
  <tr>
    <td width="50%" valign="top">
      <p><strong>常用应用、时间与天气</strong></p>
      <img src="docs/assets/home.png" alt="Quiet TV 首页的常用应用、时钟、天气与快捷控制" width="100%">
    </td>
    <td width="50%" valign="top">
      <p><strong>影视墙屏保预览</strong></p>
      <img src="docs/assets/media-wall.png" alt="Quiet TV 手机设置中的影视墙预览，用演示片库展示电影海报" width="100%">
    </td>
  </tr>
  <tr>
    <td width="50%" valign="top">
      <p><strong>桌面布局与实时预览</strong></p>
      <img src="docs/assets/desktop-settings.png" alt="桌面显示设置及同步更新的首页预览" width="100%">
    </td>
    <td width="50%" valign="top">
      <p><strong>翻页时钟屏保</strong></p>
      <img src="docs/assets/wallpaper-screensaver.png" alt="电视端屏保设置与翻页时钟预览" width="100%">
    </td>
  </tr>
  <tr>
    <td width="50%" valign="top">
      <p><strong>手机扫码设置壁纸</strong></p>
      <img src="docs/assets/phone-web.png" alt="电视壁纸设置与手机扫码配对后显示已同步的壁纸页" width="100%">
    </td>
    <td width="50%" valign="top">
      <p><strong>默认信号源宫格</strong></p>
      <img src="docs/assets/app-and-input.png" alt="Quiet TV 以宫格显示可保存为默认信号源的 HDMI 输入" width="100%">
    </td>
  </tr>
</table>

[截图版本与素材来源](docs/assets/README.md)

## 兼容性与样机验证

最低安卓版本用于选包。桌面接管、实体 HOME、开机和信号源能否使用，还取决于电视固件与授权。可以先试用，并保留[恢复原桌面](docs/SETUP.md)的路径。

| 样机或平台 | 已有记录 |
| --- | --- |
| Sony BRAVIA VH1，Android 12 | 维护者核对了 2.1.x 本地测试构建的覆盖升级、默认 HOME 配置和原应用文件夹。 |
| 酷开／创维 55G20，Android 8 | 社区在历史版本中确认配置后实体 HOME 与重启进入 Quiet TV。 |
| 小米盒子 2 增强版，Android 4.4.2 | 社区在历史兼容版中确认安装和日常使用。 |
| TCL／雷鸟 | 按具体固件核对第三方桌面安装、实体 HOME 和信号源，相关适配进展见兼容性文档。 |

[按机型与版本查看样机记录](docs/COMPATIBILITY.md#样机验证记录)　[提交机型适配反馈](https://github.com/BeatsAD/quiet-tv/issues/new?template=device_adaptation.yml)

## 文档与参与

- 使用与排查：[使用指南](docs/USAGE.zh-CN.md)、[安装指南](docs/INSTALL.zh-CN.md)、[桌面配置与恢复](docs/SETUP.md)、[文档索引](docs/README.md)。
- 反馈与交流：[反馈问题](https://github.com/BeatsAD/quiet-tv/issues/new?template=bug_report.yml)、[功能建议](https://github.com/BeatsAD/quiet-tv/issues/new?template=feature_request.yml)、[Discussions](https://github.com/BeatsAD/quiet-tv/discussions)。

## 参与开发与维护

欢迎贡献 Android 功能、遥控器交互、翻译和机型验证。可从[新人任务](https://github.com/BeatsAD/quiet-tv/issues?q=is%3Aissue%20is%3Aopen%20label%3A%22good%20first%20issue%22)开始，依照[贡献指南](CONTRIBUTING.md)提交 PR。

| 路径 | 用途 |
| --- | --- |
| [app/](app/) | Android 桌面与电视端功能 |
| [phone-web/](phone-web/) | 电视内置的手机扫码设置网页 |
| [在线服务组件](https://github.com/BeatsAD/quiet-tv-components) | [在线服务首页](https://beatsad.github.io/quiet-tv-components/)，提供应用图标、屏保、电影、格言、天气和桌面素材 |
| [remote-core/](remote-core/) | 按需下载的 Tailscale 组网核心源码 |
| [skills/quiet-tv-switch/](skills/quiet-tv-switch/) | 电脑 AI 安装、升级、排查与恢复入口 |
| [home-proxy/](home-proxy/)、[coocaa-home-shim/](coocaa-home-shim/)、[xiaomi-home-helper/](xiaomi-home-helper/) | HOME 中转及厂商适配模块 |
| [scripts/](scripts/)、[updates/](updates/) | 构建与维护脚本、签名更新清单 |

源码构建需要 Git、Python 3、JDK 17 或 21、Android SDK platform 36 和 build-tools 36.0.0。配置 `ANDROID_HOME` 或在 `local.properties` 中设置 `sdk.dir`，然后运行：

```sh
git clone https://github.com/BeatsAD/quiet-tv.git
cd quiet-tv
./gradlew :app:assembleDebug --console=plain
```

Debug APK 位于 `app/build/outputs/apk/debug/app-debug.apk`。详见[源码构建](docs/INSTALL.zh-CN.md#全新克隆并构建)和[版本规则](docs/VERSIONING.md)。

## 致谢与许可

Quiet TV 基于 [Gathin23/cleanyourtv](https://github.com/Gathin23/cleanyourtv) 开发，感谢 **Gathin** 的原始工作。Quiet TV 由 BeatsAD 独立维护，与上游及电视、应用品牌方无官方关联。

项目代码采用 [MIT 许可证](LICENSE)。第三方代码、字体、图标、天气数据和媒体素材遵循其各自的条款，详见[第三方声明](THIRD_PARTY_NOTICES.md)。

## 保持联系

![WenBin AI LAB 的联系方式与公开二维码](docs/assets/contact-16x9.png)
