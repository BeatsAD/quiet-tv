# Quiet TV 和风天气服务试点

电视向此 Worker 请求按坐标查询的实时天气。Worker 使用配置在 Cloudflare 的系统凭据请求和风天气，返回天气文字、图标、摄氏温度和上游数据时间。坐标精度为两位小数。试点仅开放给指定的客户端出口 IP，并对回源请求限流。已获准的请求可复用十分钟的边缘缓存。客户端响应禁止外部共享缓存。

## 配置试点

在 Cloudflare 的 Worker 设置中配置下列 Secrets。缺少授权地址时，服务会拒绝天气请求。

| Secret | 值 |
| --- | --- |
| `QWEATHER_HOST` | 和风天气控制台分配的 API 纯域名 |
| `QWEATHER_API_KEY` | 用于服务端调用实时天气的凭据 |
| `WEATHER_PILOT_CLIENT_IPS` | 要参与试点的公网 IPv4 或 IPv6 地址，以逗号分隔 |

在 Cloudflare Workers Builds 连接 GitHub 仓库，选择试点分支，根目录设为 `weather-service`，部署命令使用 `npx wrangler@4.170.0 deploy`。本机试部署也可从该目录执行同一命令。Secrets 保存在 Cloudflare 运行环境。

## 接入电视

使用 Gradle 属性 `quietQWeatherProxyOrigin` 填写试点 Worker 的 HTTPS 源地址，例如 `https://weather.example.com`。构建脚本也可通过环境变量 `ORG_GRADLE_PROJECT_quietQWeatherProxyOrigin` 接收该地址。接入服务的 APK 会排除直连和风用的 Host 和 Key。

电视与扫码页沿用同一个和风天气选项。先用「自动切换」，刷新天气并确认「当前来源」显示和风天气。试点服务不可用时，自动切换继续使用现有 UAPI 路线。保留手动固定来源的原有处理。
