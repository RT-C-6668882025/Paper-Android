# 第三方依赖、许可证与 A01–A05 选型记录

审查基线：df82878bc10c33a04dbce19df77289adc39817ce，Paper 0.5.0 候选，Android API29 起。以下是源码、正式文件及构建配置核查，不是新一轮真机/性能通过。没有引入新的运行时依赖。包体由 CI 产物实际测量；首次离线、冷启动、内存和 OCR 准确率必须由设备/模拟器验收。未执行的测量留空或标待测，绝不将文献数字当 Paper 实测。

## 决策表

| 任务 / 候选 | 版本、来源与许可证 | 技术或兼容性约束 | 结论 / 包体与性能 |
|---|---|---|---|
| A01 Gradle + AGP + Kotlin | Wrapper 8.9（分发包 SHA256 固定），AGP 8.7.3，Kotlin 2.0.21。[Gradle 工具](https://github.com/gradle/gradle/blob/master/LICENSE)本身采用 Apache-2.0，Android 构建工具受 Android SDK 条款约束；Kotlin 插件有自身构建依赖，实际 Kotlin runtime 则以 CI 解析版本为准。 | [AGP 8.7](https://developer.android.com/build/releases/past-releases/agp-8-7-0-release-notes) 对应 Gradle 8.9、最高 compile API35，最低 JDK17；现 CI JDK21、compile/Build Tools 35、target33、Java/Kotlin JVM 字节码 1.8，min29。 | 采用；只把实际 runtime 依赖计入 APK，不把 CI 工具大小记成 APK。待完整回归/升级/签名。 |
| A02 PDFBox-Android | [2.0.27.0 pinned source](https://github.com/TomRoush/PdfBox-Android/tree/v2.0.27.0)，Apache-2.0；[LICENSE](https://github.com/TomRoush/PdfBox-Android/blob/v2.0.27.0/LICENSE.txt) 还列 PDFBox/FontBox、Adobe AFM/CMap、PaDaF 等额外版权条件；[NOTICE](https://github.com/TomRoush/PdfBox-Android/blob/v2.0.27.0/NOTICE.txt) 含 Adobe Glyph List、Unicode 等署名。 | Java 集成，原有引擎保留；Android SDK PdfRenderer 用作阅读。已有真实文本定位实例；复杂字体和布局仍需校验。 | 采用原固定版。完整上游 LICENSE/NOTICE 放进 APK；不能只放通用 Apache 文本。包体及回归待 CI。 |
| A02 ML Kit 中英文 | [官方 Android 指南](https://developers.google.com/ml-kit/vision/text-recognition/v2/android) 指定 bundled Latin/Chinese：com.google.mlkit:text-recognition:16.0.1 与 text-recognition-chinese:16.0.1。模型/SDK受[ML Kit Terms & Privacy](https://developers.google.com/ml-kit/terms)和 Google API 服务条款；**不是可任意二次分发的 Apache 开源模型**，不得从 SDK 提取或逆向模型。 | 官方描述 bundled 无首次模型下载等待，文本识别可设备端完成；SDK 联网时可能发送性能/利用率指标并获取更新。仅通过原 SDK 集成，不单独分发模型。 | 采用；API29 无 GMS 的离线首启、包体增量、多语言准确率、耗时/峰值内存须由 T03/T07/T08 实测。官方约数不是测量。 |
| A02 AndroidX PDF | [发行说明](https://developer.android.com/jetpack/androidx/releases/pdf) 1.0.0-beta01（2026-08-26），[AndroidX 源代码](https://github.com/androidx/androidx) Apache-2.0。 | 官方读/渲染回移至 minSdk28，但不能推定 OCR/编辑 API 均支持 API29。OcrProvider、EditablePdfViewerFragment 在 beta01 标为实验性。默认实施例 pdf-ocr-play-services 也需离线模型路径核查。编辑器接口含批注/表单，不证明任意原文替换。 | 暂不引入；现有 PDFBox/自有坐标层独立验证。若替换先做实际依赖 AAR 打包、API29/33/36 与同一来源锚点测试。包体/冷启/内存未测。 |
| A02 TextGrab | [源码](https://github.com/AhmetCanArslan/TextGrab)，当前查看的 app 3.5，min26，compile/target36，Java/Kotlin17；[MIT LICENSE](https://github.com/AhmetCanArslan/TextGrab/blob/main/LICENSE)（含前项目/维护者署名）。 | app 含界面、ABI 分包及其它依赖；代码许可证不自动授予模型再分发许可。 | 只参考交互和 OCR 区域设计，不把整个 app 或模型并入；若复制源代码须保留 MIT 原署名。无新增 APK 包体。 |
| A02 Docling / PDF++ | [docling-core MIT](https://github.com/docling-project/docling-core/blob/main/LICENSE)，[PDF++ MIT](https://github.com/RyotaUshio/obsidian-pdf-plus/blob/main/LICENSE)。 | Python/Obsidian 插件，不是可直接运行在 Android 的 Java OCR 后端；只参考数据源锚点语义。 | 未打包；没有声称运行。 |
| A03 自有排版 + PDFBox + CJK 字体 | 原生 Android StaticLayout/PdfDocument 与 PDFBox 可搜索排版。字体取 [google/fonts pinned d50d12f162ef](https://github.com/google/fonts/tree/d50d12f162efc7bde4ce60f64b03949c56c9f317/ofl/notosanssc)，[Noto Sans SC OFL 1.1](https://github.com/google/fonts/blob/d50d12f162efc7bde4ce60f64b03949c56c9f317/ofl/notosanssc/OFL.txt)，fonttools 4.55.3 [MIT](https://github.com/fonttools/fonttools/blob/main/LICENSE) 仅构建时。生成 weight400 静态 TrueType，名称 Paper Sans SC，不使用原保留字体名；原版权与许可证保留。 | PDFBox 需要 TrueType 可嵌入/Unicode 映射；实际中文可搜索/复制与重排仍由 T04 验证，字体大小不能假定。 | 采用固定 SHA 下载及离线内置字体；保留 OFL/来源说明；包体以 font_assets 组实测。 |
| A03 pdfmake | [pdfmake MIT](https://github.com/bpampuch/pdfmake/blob/master/LICENSE)，未固定依赖/版本。 | JS/browser 或 Node 排版不是 Android 原生可复用 UI；另一个布局引擎可能造成预览/导出不一致。 | 本次不打包，只有一个主要排版路径；未测试 Android 包体。 |
| A03 KillerPDF | [应用 GPL-3.0](https://github.com/SteveTheKiller/KillerPDF/blob/main/LICENSE)；[独立 engine MPL-2.0](https://github.com/SteveTheKiller/KillerPDF/blob/main/engine/LICENSE)，[csproj](https://github.com/SteveTheKiller/KillerPDF/blob/main/engine/KillerPdf.Engine/KillerPdf.Engine.csproj) 实际版本 2.0.2，net10.0。两者不能按同一许可证看待。 | Engine .NET10/AOT 配置不能证明 Java JNI 兼容、Android ABI 或 APK 体积。MPL 覆盖文件的分发需相应源码/许可证义务；app GPL 有独立义务。 | 未使用任何两个组件，仅研究，不引入 .NET 存储或 UI；无新增包体。若未来复用 engine 先做 ABI/字体/内存、许可证和源代码提供方式专项。 |
| A04 Android 平台 SQLite | 使用 Android SQLiteOpenHelper/SQLiteDatabase。[SQLite 上游版权](https://sqlite.org/copyright.html) 为公共领域声明；Android 平台其余代码按 SDK/AOSP 适用条款。 | 不另捆数据库引擎或依赖服务，单一权威本地事务库；全文索引、块关联、恢复还需测试。 | 采用；没有单独 SQLite AAR 体积，设备数据库大小/查询冷启动待测。 |
| A04 思源 mobile 内核 | [SiYuan AGPL-3.0](https://github.com/siyuan-note/siyuan/blob/master/LICENSE)；[kernel/mobile](https://github.com/siyuan-note/siyuan/tree/master/kernel/mobile)。 | AGPL 对复制/修改/网络交互分发有独立源码义务；Go 内核在 Android UI 脱离后如何启动、同步、许可证与性能未验证。 | 仅借鉴块关系和知识管理交互，未并入、不提供第二权威库；包体零新增（未集成）。 |
| A05 WordTok 参考 | 自己的 [word-dictation](https://github.com/RT-C-6668882025/word-dictation/blob/main/LICENSE) MIT；[relay.mjs](https://github.com/RT-C-6668882025/word-dictation/blob/main/mcp/relay.mjs) 参考固定配对/操作回执。 | 独立服务、数据和凭据；不得覆盖实际 WordTok；如果复制代码要携带来源/原 MIT 署名。 | Paper 独立实现，参考协议；不将整个 WordTok 打包。实际目标 Muse 与远程域名联调待完成。 |
| A05 MCP Gateway & RAGFlow | Gateway [package-lock.json](gateway/package-lock.json) 固定 Node SDK 1.32.3、express 5.3.0、express-rate-limit 8.7.6（直接项 lock 声明 MIT）；所有传递项以 CI lock 报告为准，不能简单声称全部 MIT。[RAGFlow](https://github.com/infiniflow/ragflow/blob/main/LICENSE) Apache-2.0。 | Gateway 在独立 Node24/HTTPS 网络服务，不是离线阅读的依赖；RAGFlow 是整套服务器，不适合作为此 Android app 的强制运行时。 | 采用 Paper 独立网关/本地连接；RAGFlow 仅参考分块，不打包其服务或模型；APK 不含 Node gateway。 |
| P2-03 AndroidX Ink | [AndroidX Ink releases](https://developer.android.com/jetpack/androidx/releases/ink)，Apache-2.0，未锁定任何实际 Ink AAR。 | 笔迹延迟、橡皮擦稳定性、API29/真实压感笔/页面重排仍需测。 | 当前平台 Canvas/MotionEvent + PaperInk 矢量模型，无新增 Ink AAR。 |

## 发布前的许可证与隐私验收

- PDFBox 上游完整的固定版 LICENSE、NOTICE 随 APK 分发，包含其外部资源署名。改造源代码并不自动改变外部资产条款。
- ML Kit 采用 Google 支持的应用 SDK 集成方式；不提供模型文件拆包/下载、不声称模型有 Apache/MIT 许可。用户资料的输入/输出设备端处理不同于在线 SDK 指标；APK 第三方说明和用户发布说明应明确指标行为。使用 API 即受其条款约束。
- Noto OFL 原文和源码/静态实例修改说明随 APK 分发，fonttools 只构建时使用。检查字体名与原版权元数据；不得将字体视为 Paper 专有许可。
- CI 解析所有 releaseRuntimeClasspath 模块、实际 AAR/JAR SHA256、POM 声明和归档的命名许可/notice，并对 APK notice 文本做匹配；Node lock 单独报告。POM 无许可证、父 POM 继承未找到、二进制 SDK 及未定位的 notice 进入人工检查清单，不能自动判为可发布。任何缺失的明确 redistributable notice 都阻止正式发布，先补全上游来源和许可证，再复跑清单。
- `bash ci/dependency-audit.sh aligned.apk` 写 `build/dependency-audit/report.json`、`summary.md`；归档到 unsigned-validation-build。检查固定直接依赖版本、PDFBox 原文、字体 OFL 与来源及 MLKit 披露文件；缺失或不符导致验证失败。报告必须保留明确的人工审计状态而不是伪造全绿。
- APK 文件大小按 ZIP 压缩/解压大小与路径分类（ABI native libraries、DEX、字体、按名称识别的模型资产、其他 assets/resources、notice、ZIP overhead）。这不是每个依赖的边际大小，模型可能位于 .so/DEX 内，不做反向拆解。对比 A01 基线时使用同签名/打包模式，逐阶段差分实际 APK。冷启动和每页耗时、Java/native heap/PSS 使用设备日志 T07/T08，不由脚本推断。
- 该审查仅作工程许可证与来源溯源；不是法律意见，也未改变私有仓库许可。尚未取得此报告真实 CI 产物时状态仍是待验证。

## #22 实际包审计修正

- 70 个模块、71 个归档；原报告 33 项 Google AAR 命名 notice 未定位。构建前从实际解析的 AAR/JAR 复制命名许可文本到 `assets/notices/runtime/<group>/<module>/<version>/<artifact>/<entry-hash>-<name>`，保持原字节；索引含来源、原路径、SHA256。构建后检查每一份精确匹配，缺失直接失败；不读取或提取模型文件。
- Bouncy Castle 1.72 使用 [r1rv72 LICENSE.java 版权与许可文本](https://github.com/bcgit/bc-java/blob/r1rv72/core/src/main/java/org/bouncycastle/LICENSE.java) 的可读纯文本（去 Javadoc 标记）；覆盖该版本 BC provider/pkix/util。LICENSE.class 是编译类型，不是许可文本；不反编译。原二进制仍正常打包。
- Guava listenablefuture:1.0 的 [引入提交、源文件、POM](https://github.com/google/guava/commit/b62d52926b904a8def90fd427acad53d79fa0e9f) 明确源文件 Apache-2.0、2007 Guava Authors 原署名。POM 继承 guava-parent:26.0-android，没有直接许可证字段；提供源文件原始版权头及标准完整 Apache 许可文本，明确来源而非虚构上游 NOTICE 文件。
- Gradle ArtifactResolutionResult 不依赖不存在的 unresolvedComponents 属性，改按实际 resolvedComponents 及缺失坐标报告。仍须复核完整 SDK 条款、安全版本及发布义务；机械检查通过不等于法律认证。
