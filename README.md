# OneNET 泛协议接入 · Java 私有系统

关键词：**OneNET · 泛协议 · Protocol Adapter · Java · 私有系统 · HTTP 接入**。

一个轻量的 Java 17 私有设备接入项目：浏览器或 Postman 通过本地 HTTP 提交温湿度，Java 校验请求、映射云端设备，再通过 OneNET 泛协议 SDK 完成上线、属性上报和下线。

页面采用 iOS 风格的圆角分组布局，只使用操作系统通用字体，没有前端框架、CDN、图标库、字体包或构建依赖。

```text
浏览器 / Postman
       │ POST /api/device，携带本地口令
       ▼
DeviceHttpServer：来源、鉴权、大小和类型检查
       ▼
DeviceCommand：严格 JSON、字段白名单、采样范围
       ▼
Telemetry + PropertyMapping：业务采样 → 物模型属性
       ▼
DeviceAdapter → OneNetDeviceAdapter → OneNET 泛协议 SDK
```

## 快速开始

要求：JDK 17、Maven 3.9 或更新版本。构建需要访问 Maven Central。

1. 克隆项目并在 IDEA 中作为 Maven 项目打开。
2. 复制 `config/local.example.properties` 为 `config/local.properties`。
3. 按模板中的中文注释填写实例、产品和设备信息，并设置至少 24 位随机本地口令。
4. 在项目根目录执行：

   ```shell
   mvn verify
   java -jar target/onenet-private-system.jar
   ```

5. 打开 `http://127.0.0.1:8090/`。填写设备编号与本地口令，依次执行“设备上线 → 上报数据 → 设备下线”。

在 IDEA 中运行 `io.github.paopaoyyy.onenet.PrivateSystem`，工作目录设为项目根目录。也可传入单个配置路径：`java -jar target/onenet-private-system.jar /path/to/config.properties`。配置和代码变更后重新构建、重启。

生成本地随机口令可运行：`python -c "import secrets; print(secrets.token_urlsafe(32))"`。把结果写入本机配置，并在页面中填写相同值；它与 OneNET Key 是不同的凭据。不要把真实口令放入命令行参数、截图或 Git。

## OneNET 平台配置

1. 在“设备接入管理 → 泛协议接入”创建服务实例，取得服务 ID、实例名称及该实例当前 Key。
2. 创建代理直连产品，接入协议选择“其他”。
3. 添加 `private_temp` 和 `private_hum` 两项 double 属性，范围分别为 −40～125 和 0～100。
4. 在上述产品下创建设备，把产品 ID、设备名称、设备 Key 填入本机配置。
5. 启动程序后确认实例鉴权成功；设备上线并上报后，到设备属性页核对数据及时间。

`onenet.device.key` 支持原始设备 Key，或与当前产品/设备对应且未过期的签名 token。程序预检资源路径和有效期，签名真实性由 OneNET 验证。`onenet.instance.key` 必须来自泛协议实例“查看 KEY”，不能用产品 AccessKey 代替。

模板保留官方示例的 1883 明文地址；这并非 TLS 通道。跨网络部署须按 OneNET 当前接入说明选择支持 TLS 的地址和端口，并设置 `onenet.tls=true`。项目本地 HTTP 仅监听 `127.0.0.1`，不应直接暴露到公网。

官方参考：[泛协议 SDK 指南](https://open.iot.10086.cn/doc/aiot/fuse/detail/1587)。项目只通过 Maven 引用 SDK，没有复制第三方 SDK 源码或提供其二进制下载。

## 可调整的配置

| 配置项 | 用途 |
|---|---|
| `server.port` | 本机 HTTP 端口，默认 8090 |
| `local.device.id` | 私有系统编号，对应请求头 `X-Device-Id` |
| `local.token` | 本地请求口令，至少 24 位，不得复用平台密钥 |
| `onenet.service.id`、`onenet.instance.*` | 泛协议实例鉴权 |
| `onenet.product.id`、`onenet.device.*` | 云端代理设备映射和鉴权 |
| `property.temperature`、`property.humidity` | 平台温湿度属性标识符，可换成自己的名称 |
| `onenet.timeout.seconds` | SDK 应答等待时长，1～30 秒，默认 12 秒 |

敏感项支持环境变量覆盖文件，例如 `LOCAL_TOKEN`、`ONENET_INSTANCE_KEY`、`ONENET_DEVICE_KEY`。完整允许列表见 `AppConfig.load()`。本地配置受 `.gitignore` 排除；上线前仍需检查 Git 暂存区和历史。

## HTTP API 与 Postman

导入 `postman/onenet-private-system.postman_collection.json`，填写 `base_url`、`device_id`、`local_token` 集合变量。

接口：`POST http://127.0.0.1:8090/api/device`。

请求头：`Content-Type: application/json`、`X-Device-Id`、`X-Local-Token`。

```json
{"action":"online"}
```

```json
{"action":"report","temperature":28.6,"humidity":62.3}
```

```json
{"action":"offline"}
```

上报可附加数字 `sampleTime`，必须是 13 位 Unix 毫秒整数；省略时服务器生成一次，两项属性共用。`online/offline` 只允许 `action` 字段，`report` 仅允许上述四个字段；未知属性、重复字段、非标准 JSON、错误类型和越界值会被拒绝。

| HTTP 状态 | 含义 |
|---|---|
| 200 | SDK 业务应答成功（`code=200`） |
| 400 | JSON、字段、数值或采样时间错误 |
| 401 / 403 / 404 | 本地口令不正确 / 来源不受信任 / 路由或设备不存在 |
| 405 / 413 / 415 | 方法错误 / 请求超过 4096 字节 / 内容类型错误 |
| 429 | 已有设备操作尚未完成 |
| 502 / 504 | 平台操作失败 / 等待平台应答超时 |

只开放 `/`、`/app.css`、`/app.js` 和 `/api/device`。旧 `/health`、调试路由和配置文件访问均返回 404。页面显示的是本次请求结果，不持续监控在线状态。

## 阅读与二次开发

| 文件 | 职责 |
|---|---|
| `PrivateSystem` | 启动编排，不承载具体业务 |
| `AppConfig` | UTF-8 配置、环境变量覆盖、配置校验 |
| `DeviceHttpServer` | 本机 HTTP、安全响应头、鉴权和设备操作串行约束 |
| `DeviceCommand` | 严格协议解析；可注入 Clock 验证时间行为 |
| `Telemetry` | 不可变采样，构造时检查物理范围 |
| `PropertyMapping` | 业务属性与云端标识符解耦 |
| `DeviceAdapter` | 上线、上报、下线的扩展接口 |
| `OneNetDeviceAdapter` | 官方 SDK 调用及双向设备身份映射 |
| `SdkLogging` | 日志接入、凭据隐藏、换行清理 |

先阅读入口，再看 HTTP 校验与数据转换，最后看 SDK 适配器。Java 方法、JS 函数和审计工具函数有中文注释。

更换物模型名称只改配置；增加新的采样类型时同步修改 `Telemetry`、`DeviceCommand`、映射、页面和测试；更换平台时实现 `DeviceAdapter`。当前为单设备温湿度项目，多设备需要增加设备注册表和按设备串行控制，不能仅把鉴权或校验删除。

## 测试与安全检查

```shell
mvn verify "-Psecurity,sbom"
python tools/check_source.py
node --check src/main/resources/app.js
python tools/audit_dependencies.py
gitleaks git --redact --report-format json --report-path target/gitleaks.json
```

`security` 使用 SpotBugs + FindSecBugs；`sbom` 生成 CycloneDX `target/bom.json`，包含运行和测试依赖。OSV 只接收公开组件名与版本，不读取代码、配置或密钥。网络失败、已知漏洞命中或许可证元数据缺失均导致脚本失败。

自动测试在随机本机端口运行，不需要 OneNET 账号。测试替身仅位于 `src/test`，不打入应用 JAR；应用没有本地模拟模式。升级依赖后的此公开版本仍须使用你自己的测试设备完成一次真实平台联调；本仓库未重连个人实例，以免打断原项目会话。

公开前的结果和范围见 [安全审计报告](docs/SECURITY_AUDIT.md)，许可证清单见 [第三方说明](THIRD_PARTY_NOTICES.md)。零匹配不代表不存在未知漏洞，也不包含对 OneNET 平台或完整 JDK 的渗透测试。

## 许可证

本项目原创代码采用 [Apache-2.0](LICENSE)。第三方组件保留各自许可证；JavaFX Base 带 Classpath Exception，Logback 为双重许可，不能把全部依赖简单标为 Apache-2.0。前端没有打包、下载或再分发厂商字体；只让浏览器使用本机字体渲染。

参考 driver-box 的分层思路，未复制其代码、图片或字体。发现问题可提交 Issue；安全问题请按 [SECURITY.md](SECURITY.md) 私下报告。
