# OneNET 泛协议公开版安全与许可证审计

审计日期：2026-12-06（Asia/Shanghai）。对象为本仓库 Java 17 公开副本；原 IDEA 工程不在修改范围内。

## 执行结果

| 检查 | 工具/方法 | 结果 |
|---|---|---|
| Java 构建与回归测试 | Maven / JUnit | 31 项通过，0 失败、0 错误 |
| Java 静态安全扫描 | SpotBugs 4.10.5 + FindSecBugs 1.14.0，Max/Low | 最终 0 告警、0 分析错误；没有告警排除规则 |
| 已知组件漏洞 | OSV API，对 CycloneDX 实际解析出的 Maven 组件查询 | 29 项组件，0 个有效公告匹配 |
| 开源许可元数据 | CycloneDX 2.9.3、父 POM 及通知复核 | 29 项均识别到许可证声明 |
| 目录密钥扫描 | Gitleaks 8.30.1，遮盖输出 | 0 命中；另在提交后检查完整 Git 历史 |
| 源码/字体策略 | `tools/check_source.py` | 0 违反项 |
| JavaScript 语法 | `node --check` | 通过 |
| 原工程保护 | 修改前后 SHA-256 比对 | 结果见 `original-integrity.json` |

证据存放于 [audit/2026-12-06](audit/2026-12-06/)。SBOM 包含测试依赖；其 `required` 是 CycloneDX 的组件范围字段，不能据此把测试依赖当作生产依赖。运行依赖由 Maven `copy-dependencies` 的 runtime 范围独立确定。

## 本次修复与清理

- 旧依赖基线在 Netty All、Commons IO 和 Logback 的坐标上查询到已知漏洞记录。改为新版 Netty 4.1 系列的 MQTT/TLS/传输必要模块，并升级日志、IO、配置、JSON 和 JavaFX Base。基线 `netty-all` 是旧聚合包，按坐标查询不能覆盖其中每个嵌入模块，不能把基线匹配数视为完整漏洞总数。
- 初次静态扫描有 11 条告警；修复日志中的 CR/LF 注入风险，移除非必要异常泛化并改为明确捕获，采用精确媒体类型检查。最终重新扫描为 0，没有通过提高阈值或添加全局忽略规则隐藏问题。
- 移除旧 `/health` 入口及其 Postman 请求；没有测试、调试、配置导出或任意文件访问入口。只允许三个固定静态资源和 `POST /api/device`。
- 本机监听、Host/Origin 校验、不开放 CORS、本地口令恒定时间比较、4096 字节请求限制、有限工作队列、云端操作互斥及超时。
- 严格 JSON、拒绝重复字段、未知字段和不正确类型；采样范围与时间戳在进入 SDK 前校验。
- HTML/JS/CSS 分离；禁止行内脚本的 CSP、禁止嵌入、nosniff、no-store。页面使用 `textContent`，不使用 `innerHTML`。
- 删除厂商字体名称，仅保留 CSS 通用系统字体族。没有字体文件、CDN、远程资源、图片或第三方前端框架。
- 不复制本机真实配置、IDE 文件、日志、截图、旧报告和构建输出。所有平台账号字段模板为空，测试只使用明确标记的非秘密字符串。

## 许可证复核

SDK/Netty/Gson/Commons IO 等为 Apache-2.0，SLF4J 为 MIT，Logback 声明 EPL-2.0 或 LGPL-2.1-only，JavaFX Base 声明 GPLv2 + Classpath Exception。JUnit 为仅测试的 EPL-2.0 依赖。原文及第三方说明保存在仓库中。

CycloneDX 插件在尝试获取 JavaFX 许可证正文时曾得到“404: Not Found”。已禁用插件抓取正文，改为保留组件许可证元数据，并单独从 OpenJFX 上游获取 LICENSE 和 ADDITIONAL_LICENSE_INFO。没有把错误网页当作许可证明。

这是实际组件及许可证声明的技术核对，不是对任意修改、二进制再分发或商业场景作无条件许可保证。若发布包含依赖的安装包，应重新核对发行物和源码获取义务。

## 扫描范围和未验证项

1. OSV 结果只表示查询时数据库没有匹配到这些组件版本的有效已知公告；不等于不存在未知漏洞，SDK 冷门组件也可能覆盖不足。
2. 静态扫描针对本项目生产 Java 字节码；没有反编译审计第三方 SDK，也没有对 OneNET 云平台、操作系统或完整 JDK 做渗透测试。
3. 本次做了 HTTP 集成测试和 SDK/日志离线连接点检查。为避免影响原项目实例会话，没有用本机凭据重连 OneNET；升级版本还需使用独立实例和设备做真实上线、上报、查询、下线联调。
4. 默认模板沿用官方 1883 明文接入地址，不能声称端到端加密；如需跨网络部署，须按官方文档选择 TLS 接入配置。
5. 本机 JDK HTTP Server 未提供生产级慢连接防护、用户体系或多租户隔离；不可直接作为公网服务发布。
6. Maven 构建/扫描插件和 JDK 工具链不属于 OSV 运行组件清单的同一范围，不能用本结果证明整个构建环境安全。

## 复查命令

```shell
mvn verify "-Psecurity,sbom"
python tools/check_source.py
node --check src/main/resources/app.js
python tools/audit_dependencies.py
python tools/run_gitleaks.py --directory
python tools/run_gitleaks.py
```

CI 在 push 和 PR 时重新执行检查，网络或扫描服务失败会报告失败，不会被当成“无漏洞”。依赖更新后，应重新生成审计快照，不能沿用本次日期冒充新的扫描结果。
