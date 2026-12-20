# 在线屏保库

电视端和手机扫码设置页都从「桌面显示 → 屏保和壁纸 → 屏保内容」选择「节日祝福」。优先预览上次的作品，没有记录时显示第一款。电视上按确定原位展开作品列表，焦点移动时右侧同步预览。浏览不改变当前屏保。按确定应用作品，未下载时由电视下载并校验，失败后可重试。长按已下载作品可重新下载或删除。删除正在使用的作品须确认，完成后恢复「跟随桌面」。缩略图使用作品示例文字，完整作品使用电视保存的自定义标题和祝福语。

## 分发与离线使用

[统一组件仓库](https://github.com/BeatsAD/quiet-tv-components/tree/main/screensavers) 将[当前签名目录](https://beatsad.github.io/quiet-tv-components/screensavers/latest.signed.json) 放在 `main` 分支的 `screensavers/` 目录。电视与在线图标库共用 [镜像列表](../app/src/main/java/home/quiet/components/DownloadSources.java) 和 [地址生成逻辑](../app/src/main/java/home/quiet/tv/OnlineSources.java)。签名目录、在线缩略图、高清预览和 ZIP 均按镜像优先级请求。遇到网络错误、错误响应或验证失败后依次换源，镜像耗尽后尝试 GitHub Pages 和 GitHub Raw。镜像请求只能重定向到允许的镜像站点。

| 路径 | 内容 |
| --- | --- |
| `latest.signed.json` | 供电视刷新使用的当前签名目录 |
| `catalogs/r<revision>.json` | 可复核的历次签名目录 |
| `previews/<id>-v<version>.jpg` | 384 × 216 预览图 |
| `hd/<id>-v<version>-<sha256>.webp` | 按需加载的 1280 × 720 高清预览，单张不超过 512 KiB |
| `packs/<id>-v<version>.zip` | 独立的 1920 × 1080 屏保资源包 |
| `public-key.der` | RSA 公钥副本，客户端始终使用应用内置公钥 |

应用的 [初始资源](../app/src/main/assets/saver-library/) 只含公钥、签名目录和六张列表缩略图。进入屏保库自动检查目录，同一进程 15 分钟内可手动刷新。普通启动、浏览和目录更新均不会自动下载完整屏保。已安装资源带有原始签名目录，断网或新版目录下架后仍可使用。

未下载的作品先展示缩略图。焦点稳定 300 毫秒后，电视或扫码页按需请求当前作品的高清图，失败时保留缩略图。电视端在独立缓存目录中按 SHA-256 复用高清图，最多 30 MiB，超限时先淘汰最久未浏览的预览。已缓存的预览可离线查看，系统清理缓存后会按需重新获取。已下载作品优先使用本地完整资源。

签名数据顶层的可选 `hd` 以作品 ID 为键。每项记录作品 `version`、高清预览的 `bytes` 和 `sha256`。同一版本更新高清图时只需递增目录 revision，保留已有的 items、缩略图和作品包。旧客户端及缺少高清图的作品继续使用缩略图。

目录的 `payload` 和 `signature` 以 Base64 编码。电视用 SHA256withRSA 校验原始 payload 字节，拒绝回退的目录和资源。资源按长度、SHA-256、ZIP 条目及图片尺寸验证。电视只读取指定图片，由本地 Canvas 绘制文字。手机通过现有配对会话读取电视生成的效果预览。下载源接收公共资源路径，用户文字不随资源请求发送。

每张屏保独立保存为应用私有目录下的 `saver-library/<id>.qtv`。下载、验证全部成功后才替换旧文件。下载中另选屏保会保留后一次选择。同步设置或恢复备份不会自动下载缺失的包。

## 生成目录

[打包脚本](../scripts/build_saver_library.py) 使用 Python 3 和 OpenSSL。私钥单独保管，始终使用与应用内置公钥对应的屏保库签名密钥。普通应用构建只使用已经签名的初始资源，无需访问私钥或高清源文件。

素材源目录包含 `templates.json` 数组和按作品 ID 命名的子目录。每个子目录包含背景 `base.jpg`、透明题字 `title.png`、可选的透明祝福 `message.png` 和缩略图 `preview.jpg`。有高清预览的作品另放 `preview.webp`，从 1920 × 1080 含示例文字的原稿等比例缩至 1280 × 720，再编码为不含元数据的单帧有损 WebP，建议质量 88。不分发字体文件、网页、脚本或应用安装包。

- 每个作品指定 `id`、`version`、`name`、`nameEn`、`theme`、`title`、`message`。主题可选 `wedding`、`birthday`、`anniversary`、`custom`。
- `titleRect` 和非空祝福的 `messageRect` 依次为左、上、宽、高。坐标基于 1920 × 1080 画面，宽高与透明图片像素一致。
- `x`、`y`、`width` 控制自定义文字区域，`size`、`small` 控制字号，`ink`、`sub` 为十六进制颜色，`vertical` 决定短中文是否竖排。

在保留历史版本的资源库目录上执行打包。以下命令只生成本地文件。

```sh
python3 scripts/build_saver_library.py \
  --source "$SAVER_ART" --output "$SAVER_LIBRARY" \
  --key "$SAVER_SIGNING_KEY" --revision "$SAVER_REVISION"
```

首版初始化可加 `--bootstrap app/src/main/assets/saver-library`。后续增加作品只需更新远程目录。每次变更递增目录 revision，修改既有作品还须递增该作品的 version。保留历史文件，核对新增预览、完整包和签名目录后再更新线上入口。若需撤回，发布更高修订号的目录。
