# 第三方组件、字体与许可证

本项目原创 Java、HTML、CSS、JS 和工具代码采用 Apache License 2.0。第三方组件按各自许可证提供，项目许可证不替代它们。完整版本清单见 `docs/audit/2026-12-06/licenses.csv`，实际依赖见同目录 CycloneDX SBOM。

| 组件 | 版本 | 上游声明 |
|---|---|---|
| OneNET protocol-adapter-sdk / core | 1.0.4 | Apache-2.0（父 POM 继承） |
| 所选 Netty MQTT、Handler、Transport 等模块 | 4.1.141.Final | Apache-2.0，保留上游 NOTICE |
| Gson | 2.15.0 | Apache-2.0 |
| Commons IO | 2.22.0 | Apache-2.0，保留原 LICENSE/NOTICE |
| Typesafe Config | 1.4.10 | Apache-2.0 |
| SLF4J | 2.0.20 | MIT，保留版权与许可文本 |
| Logback Core / Classic | 1.6.8 | EPL-2.0 或 LGPL-2.1-only；本项目按 EPL-2.0 路径使用未修改组件 |
| JavaFX Base | 17.0.21 | GPLv2 + Classpath Exception，保留 GPL 及附加许可说明 |
| Error Prone annotations | 2.50.0 | Apache-2.0 |
| JUnit Jupiter / Platform（仅测试） | 6.1.3 | EPL-2.0 |
| OpenTest4J、API Guardian、JSpecify（仅测试链路） | 见清单 | Apache-2.0 |

`licenses/` 保存通用许可文本及取得的组件通知。原始组件不经修改，由 Maven 下载到 `target/lib/`，不会提交到 GitHub 或本次源码压缩包。若日后发布可运行二进制、修改第三方组件或进行商业再分发，应一并保留通知、原许可证以及适用的源码获取说明，重新复核完整发行物。

通用 Apache-2.0、EPL-2.0、LGPL-2.1-only 和 MIT 文本从 [SPDX 官方许可证数据](https://github.com/spdx/license-list-data/tree/main/text) 获取并校验为 UTF-8，避免元数据附带正文的编码异常。具体组件的通知仍按组件原文保留。

JavaFX Base 仅用于兼容 SDK 引用的 `javafx.util.Pair`，不包含 JavaFX Graphics、Controls 或应用字体。它的 Classpath Exception 需连同 GPL 说明一起阅读，不能删掉附加许可，也不能把 JavaFX 本身重新标为 Apache-2.0。

## 字体和前端资源核对

- 未打包或下载 `.ttf`、`.otf`、`.woff`、`.woff2`、`.eot` 等字体文件。
- CSS 仅保留 `system-ui, sans-serif` 和 `ui-monospace, monospace` 通用字体族。
- 已删除对 SF、Segoe UI、Microsoft YaHei、Consolas 等具体厂商字体的点名引用。
- 没有 `@font-face`、远程字体服务、字体 CDN、外部图标库或页面图片。
- 通用 CSS 字体族由用户设备和浏览器选择本机字体；此项目没有取得或再分发厂商字体文件，也不对厂商字体文件授予使用许可。

## 证据与来源

许可证识别基于 Maven 实际解析依赖的 POM（包含父 POM）、CycloneDX 报告及原始通知的人工复核。BOM 仅保留 SPDX/许可声明；插件曾从失效 URL 取到 JavaFX 的“404”作为文本，因此本项目改为单独保存上游许可原文，没有将该错误文本视为许可证。

- [OneNET 父 POM](https://repo.maven.apache.org/maven2/com/github/cm-heclouds/protocol-adapter-parent/1.0.4/protocol-adapter-parent-1.0.4.pom)
- [Netty 4.1.141.Final NOTICE](https://github.com/netty/netty/blob/netty-4.1.141.Final/NOTICE.txt)
- [Logback 许可证说明](https://logback.qos.ch/license.html)
- [OpenJFX 17u LICENSE](https://github.com/openjdk/jfx17u/blob/master/LICENSE)
- [OpenJFX 17u 附加说明](https://github.com/openjdk/jfx17u/blob/master/ADDITIONAL_LICENSE_INFO)

OpenJFX 原文取自 17u 上游维护分支，记录日期 2026-12-06。driver-box 只用于分层思路参考，未复制其实现和美术资源。其他工具（Maven、JDK、SpotBugs、FindSecBugs、CycloneDX、Gitleaks）用于构建/审计，不打入应用运行依赖。
