# Quiet TV 和风天气服务

电视向此 Worker 请求按坐标查询的实时天气。Worker 使用 Cloudflare Secrets 请求和风天气，返回天气文字、图标、摄氏温度、可用的风速、风向、阵风、相对湿度和云量（后两项范围为 0 到 1）、数据时间和来源标注。坐标精度为两位小数。边缘缓存保留十分钟，客户端响应禁止外部共享缓存。缓存未命中时按客户端 IP 限流，由 SQLite Durable Object 对所有边缘位置共用的凭据执行每天 1,000 次回源上限，按 UTC 日期重置。

## 配置 Worker

在 Cloudflare 的 Worker 设置中配置下列 Secrets。

| Secret | 值 |
| --- | --- |
| `QWEATHER_HOST` | 和风天气控制台分配的 API 纯域名 |
| `QWEATHER_API_KEY` | 用于服务端调用实时天气的凭据 |
| `WEATHER_PILOT_CLIENT_IPS` | 试点模式的公网 IPv4 或 IPv6 地址，以逗号分隔 |

从 `weather-service` 执行 `npx wrangler@4.170.0 deploy`。这个配置会创建回源计数用的 SQLite Durable Object，并保留 Cloudflare 运行环境已配置的变量。先用试点 IP 验证，需要向 Quiet TV 用户开放时以 `--var WEATHER_PUBLIC_ENABLED:true` 部署。传入 `--var WEATHER_PUBLIC_ENABLED:false` 可恢复到 IP 授权模式。可在 Cloudflare Workers Builds 中设置相同的根目录、部署命令及运行时变量。

## 接入电视

主程序构建使用 `gradle.properties` 中的服务地址。自设 Worker 可用 Gradle 属性 `quietQWeatherProxyOrigin` 或环境变量 `ORG_GRADLE_PROJECT_quietQWeatherProxyOrigin` 覆盖，留空可关闭代理。独立测试包及带私有天气配置的构建默认沿用原来的行为，显式接入代理时包内会排除直连和风用的 Host 和 Key。

电视与扫码页沿用同一个和风天气选项。先用「自动切换」，刷新天气并确认「当前来源」显示和风天气。试点服务不可用时，自动切换继续使用现有 UAPI 路线。保留手动固定来源的原有处理。
