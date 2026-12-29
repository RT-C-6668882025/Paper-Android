# Paper 实施追踪表

目标：按 [DEVELOPMENT.md](DEVELOPMENT.md) 完成全部 P0 / P1 / P2 后统一发版。
起点 main: `0880fd8a43ad857c25aefc446651fbe6d2fe7665`；包名 `studio.paper.workspace`；现有 0.4.0, versionCode 4, minSdk 29。
0.4.0 发布脚本要求的签名证书 SHA256：`c26d16f38b20ea081bdbece804c0b182dc96bad7ae7c2311e64561ab24a82b6f`（先记录脚本值，正式发布前独立校验 APK）。
开发分支 `paper/integration`；仅验证，未获整体验收不合并 main，不触发正式发布。

更新规则：实现中 ≠ 已完成。只有实际功能和对应验收通过才记通过；未验证设备明确标注。每批记录提交、测试证据、缺口。
基线：读完现有构建、UI、旧 Probe、网关和发布脚本。旧 Probe 使用生成的英文 PDF，不代表真实用户双语扫描讲义；本分支基线 CI [#11](https://github.com/RT-C-6668882025/Paper-Android/actions/runs/52432173527) apk / gateway / Android 13 emulator 通过，publish 跳过。。

| ID | 范围 | 负责人/分支 | 状态 | 提交 | 测试/证据 | 遗留问题 |
|---|---|---|---|---|---|---|
| A01 | Gradle、依赖、CI 与签名连续性 | paper/a01-build | 实际三版本完整 CI PASS | a51a71d2 | [#26 实测 CI](https://github.com/RT-C-6668882025/Paper-Android/actions/runs/52448645155) | 正式签名包单独全新安装验收中 |
| A02 | PDFBox、OCR、坐标与选择 | paper/p0-recognition | 识别/图像探针 PASS | 3fdb68a0 | [#23 实际 CI](https://github.com/RT-C-6668882025/Paper-Android/actions/runs/52441050288) | 真实试卷 OCR 和自动手写准确率未验证 |
| A03 | 文档布局与可重排编辑 | paper/p1-editor | 编辑器与视觉连续编辑 PASS | 3fdb68a0 | [#23 实际 CI](https://github.com/RT-C-6668882025/Paper-Android/actions/runs/52441050288) | 复杂外部排版和实体输入法未验证 |
| A04 | SQLite 数据合同、原件和事务 | paper/p0-store | 存储/恢复/故障探针 PASS | 3fdb68a0 | [#23 实际 CI](https://github.com/RT-C-6668882025/Paper-Android/actions/runs/52441050288) | 真实 SAF 撤权、物理盘满、云盘未验证 |
| A05 | 授权、本机/网关、回执 | paper/a05-mcp | 未授权 HTTP 拒绝、模型与网关 PASS | a51a71d2 | [#26 实测 CI](https://github.com/RT-C-6668882025/Paper-Android/actions/runs/52448645155) | 实际 Muse 仍待真机联调 |
| P0-01 | 工作区与导入 | paper/p0-store + integration | 导入、存储和故障探针 PASS | 3fdb68a0 | [#23 实际 CI](https://github.com/RT-C-6668882025/Paper-Android/actions/runs/52441050288) | 实际云盘提供方权限未验证 |
| P0-02 | 文字层与 OCR | paper/p0-recognition | 实际合成识别探针 PASS | 3fdb68a0 | [#23 实际 CI](https://github.com/RT-C-6668882025/Paper-Android/actions/runs/52441050288) | 劣化扫描可能误读；复杂手写/合并格人工回退 |
| P0-03 | 识别交互、跨页多选 | integration + paper/p0-recognition | 跨页、旋转与八页实际触控 PASS | a51a71d2 | [#26 实测 CI](https://github.com/RT-C-6668882025/Paper-Android/actions/runs/52448645155) | 实体触笔与真实试卷未验证 |
| P0-04 | 校对、确认与回跳 | integration + paper/p0-store | 八页重启/精确二次来源实际 PASS | a51a71d2 | [#26 实测 CI](https://github.com/RT-C-6668882025/Paper-Android/actions/runs/52448645155) | 实体设备与原始试卷待验证 |
| P0-05 | AI 候选和混合草稿 | paper/a05-mcp + integration | 模型实际本机 HTTP、MCP、草稿 PASS | 3fdb68a0 | [#23 实际 CI](https://github.com/RT-C-6668882025/Paper-Android/actions/runs/52441050288) | 真实模型地址和 Muse 未联调 |
| P1-01 | 段落连续编辑 | paper/p1-editor + integration | 视觉 1/5/19、编辑探针 PASS | 3fdb68a0 | [#23 实际 CI](https://github.com/RT-C-6668882025/Paper-Android/actions/runs/52441050288) | 实体输入法/组合文本未验证 |
| P1-02 | 原版安全修改与重排副本 | paper/p1-editor | 安全替换、原件不变探针 PASS | 3fdb68a0 | [#23 实际 CI](https://github.com/RT-C-6668882025/Paper-Android/actions/runs/52441050288) | 复杂排版、字体缺失采用可重排副本 |
| P1-03 | Markdown 转 PDF、资源与布局 | paper/p1-editor | 中文、图片原像素、PDF/MD 探针 PASS | 3fdb68a0 | [#23 实际 CI](https://github.com/RT-C-6668882025/Paper-Android/actions/runs/52441050288) | 真实文档多样版式未覆盖 |
| P1-04 | 版本、同步与历史 | paper/p0-store + paper/p1-editor | 同步模拟、版本恢复、墨迹探针 PASS | 3fdb68a0 | [#23 实际 CI](https://github.com/RT-C-6668882025/Paper-Android/actions/runs/52441050288) | 实际 Google Drive SAF 同步未验证 |
| P2-01 | 快记、块、大纲与文档树 | paper/p2-knowledge | 知识数据和 UI 探针 PASS | 3fdb68a0 | [#23 实际 CI](https://github.com/RT-C-6668882025/Paper-Android/actions/runs/52441050288) | 实体设备体验 |
| P2-02 | 标签、属性、多视图与双链 | paper/p2-knowledge | 知识/多视图 UI 探针 PASS | 3fdb68a0 | [#23 实际 CI](https://github.com/RT-C-6668882025/Paper-Android/actions/runs/52441050288) | 真实大工作区 |
| P2-03 | 手写、标注、套索与自由布局 | integration | 向量笔迹、平板与外观 PASS | 3fdb68a0 | [#23 实际 CI](https://github.com/RT-C-6668882025/Paper-Android/actions/runs/52441050288) | 实体笔压延迟和 IME 组合输入 |
| P2-04 | 摘录卡与多来源回跳 | paper/p2-knowledge | 双来源、导出 UI/数据探针 PASS | 3fdb68a0 | [#23 实际 CI](https://github.com/RT-C-6668882025/Paper-Android/actions/runs/52441050288) | 真实材料 |
| P2-05 | 间隔复习、附件、导出映射 | paper/p2-knowledge | 复习/附件/WordTok 数据映射 PASS | 3fdb68a0 | [#23 实际 CI](https://github.com/RT-C-6668882025/Paper-Android/actions/runs/52441050288) | 真实 WordTok 远端未联调 |
| P2-06 | 全文检索与上下文 | paper/p2-knowledge | 全文、授权上下文/检索 PASS | 3fdb68a0 | [#23 实际 CI](https://github.com/RT-C-6668882025/Paper-Android/actions/runs/52441050288) | 可选语义检索未宣称完成 |
| T01 | 1/5/19 绘制片段 | integration | 真实视觉 1/5/19 连续编辑 PASS | 3fdb68a0 | [#23 实际 CI](https://github.com/RT-C-6668882025/Paper-Android/actions/runs/52441050288) | 实体 IME |
| T02 | 八页重复词及旋转，重启原位高亮 | integration | 8 页真实触控、重复2次、确认、重启像素 PASS | a51a71d2 | [#26 实测 CI](https://github.com/RT-C-6668882025/Paper-Android/actions/runs/52448645155) | 真实实体设备未验证 |
| T03 | 混合页、CJK、双栏、表格与手写 | integration | 合成实际识别 PASS | 3fdb68a0 | [#23 实际 CI](https://github.com/RT-C-6668882025/Paper-Android/actions/runs/52441050288) | 真实试卷、劣化样本误读、手写需人工核对 |
| T04 | 两页插入、MD/PDF、笔迹和恢复 | integration | 同版本、两页插入、来源/墨迹恢复 PASS | 3fdb68a0 | [#23 实际 CI](https://github.com/RT-C-6668882025/Paper-Android/actions/runs/52441050288) | 真实材料复杂版式 |
| T05 | 断网、撤权、原件移动/替换、空间与冲突 | integration | 断网、确定性故障注入 PASS | 3fdb68a0 | [#23 实际 CI](https://github.com/RT-C-6668882025/Paper-Android/actions/runs/52441050288) | 真实 SAF 撤权/物理磁盘/云盘 |
| T06 | 本机与远程 MCP、安全传输与回执 | integration | 真实本机/网关 HTTP、401 分片、长任务 PASS | a51a71d2 | [#26 实测 CI](https://github.com/RT-C-6668882025/Paper-Android/actions/runs/52448645155) | 真实 Muse/WordTok 客户端 |
| T07 | P2 与 100 页混合讲义 | integration | P2 模块/100 页离线 PASS | a51a71d2 | [#26 实测 CI](https://github.com/RT-C-6668882025/Paper-Android/actions/runs/52448645155) | 实体设备性能未验证 |
| T08 | Android 10 / 13 / 16、手机/平板 | integration | Android 10/13/16 完整回归 PASS | a51a71d2 | [#26 实测 CI](https://github.com/RT-C-6668882025/Paper-Android/actions/runs/52448645155) | 实体手机/平板及真实云盘未验证 |
| R | 验证签名连续性与正式 Release | integration | 新签名 APK 与私有草稿已生成 | a51a71d2 | [#26 实测 CI](https://github.com/RT-C-6668882025/Paper-Android/actions/runs/52448645155) | 签名安装校验/实体设备与真实客户端未验收 |

## 发布门禁
- T01–T08 逐项验收，不能将桌面/模拟数据当作 Android 实测。
- P0 原件不可变；锚点对应重复出现的指定位置，纠错与原文、版本与引用分离。
- 实测 Android 10 / 13 / 16，手机和平板真机；无法取得的设备明确记录未测。
- 必须保留同签名覆盖升级能力；密钥不得进仓库。未验证签名不发正式 Release。

## 阶段记录
- 初批存储、识别、编辑、知识库与 MCP 独立实现已开始集成；包含新增仪器测试。界面集成了识别、跨页草稿、来源回跳与安全 PDF 修改。新版本尚未通过 Android 验收；A01 Gradle 构建调试中，不发布。

### 首轮实际集成（af59b918）
- 六个模块加矢量笔迹已合并到集成分支；接入实际 Home/Board 的导入、识别、选区、校对、回跳、知识、讲义、MCP 与手写入口。原件不可变，编辑走副本。不是验收完成。
- [Gradle A01 #14](https://github.com/RT-C-6668882025/Paper-Android/actions/runs/52432653963)：无签名 APK 构建成功（63,762,023 字节），网关通过，Android 三版本测试进行中。当前集成构建单独运行，签名和用户设备未验收。
- 接下来：收集 CI 编译和仪器测试证据，修复，完善 T03 表格/复杂 OCR、P1 题图摘录、完整备份恢复。T01–T08 和正式签名未全部通过前不发版。

### 第二轮集成（36dfa658）
- 第一轮全模块 [#15](https://github.com/RT-C-6668882025/Paper-Android/actions/runs/52433299653) Gradle APK 63,991,399 字节、网关通过；真实模块模拟器进行中，不算验收。
- A01 实际 #14 Android 29/36 覆盖升级与干净断网启动均通过；API33 因 runner userdata 磁盘空间不足未启动，非 App 功能失败；已取消该失败运行并改为 1536M。下一轮 API29 使用 AOSP 无 GMS，33/36 使用 Google APIs。
- 已集成实图区域转讲义（含 Markdown/PDF/ZIP）、复杂 OCR 几何层、原件/知识备份与新工作区恢复、附件与导出的持久化回执、向量批注 PDF 导出；新增实际 Home 识别/跨两页/校对/回跳 instrumentation。均待第二轮 Android 验收。
- 当前源代码尚未完全满足手册，尤其完整讲义资产备份、移动后笔迹定位、复杂手写、真实平板/本机和实际 Muse 联调、签名连续性。持续推进，不发布。

### 第三轮准备（cb7fff68 / 250bdbd1）
- [#15 API29](https://github.com/RT-C-6668882025/Paper-Android/actions/runs/52433299653/job/162200148647) 与 [API36](https://github.com/RT-C-6668882025/Paper-Android/actions/runs/52433299653/job/162200148614) 均启动成功，仪器测试失败原因一致：`PaperEditor: Chinese PDF text layer`。该问题是正式发布阻断项，不降低断言；编辑器正改为可嵌入 Unicode 中文字体的 PDFBox 真文字渲染。其他模块未出现在该次探针失败汇总中，不等于全部 T01–T08 通过。
- [#16](https://github.com/RT-C-6668882025/Paper-Android/actions/runs/52434026629) 第二轮 APK、网关通过；API29 AOSP、33/36 模拟器进行中。尚未验收第二轮新功能。
- 第三轮代码已集成完整工作区备份/恢复（讲义资产、原件、知识记录、笔迹历史和 ID 映射）、多边形来源元数据、MCP 跨会话持久化回执。新增断网网络状态断言、先 seed 后 force-stop 再 verify 的实际 UI 来源回跳测试、批注 PDF 快照测试。待修复 CJK 后合并新云盘同步和布局持久化，再统一重新构建。

### 第四轮（73ace16c / 下一轮修复）
- [#16](https://github.com/RT-C-6668882025/Paper-Android/actions/runs/52434026629) API36 确认实际来源回跳界面；API29/36 的中文 PDF 文字层仍未通过，API29 另有原生识别超时；API33 磁盘不足。没有降低断言。
- [#17](https://github.com/RT-C-6668882025/Paper-Android/actions/runs/52435498957) 网关通过，固定 SHA 的中文字体生成成功；编辑器一处 Java 转义拼接编译失败，修复后重建。新增真实批量 100 页、恢复与断网、同步及布局探针尚未验收。
- 下一轮：修复 Java 拼接、原生/扫描自动路由和识别失败诊断；API33 改 AOSP 并清理临时 CI 磁盘。独立签名候选验证门禁只接受已通过测试的原始 APK 内容和上一版证书，不自动发版。真实设备和 Muse/WordTok 联调仍待验证。

### 第五轮（f668c263 / 下一轮修复）
- [#18](https://github.com/RT-C-6668882025/Paper-Android/actions/runs/52436059482) 网关、固定中文字体生成通过；编辑器转义编译错误已消除，新编译失败定位到 OCR 普通元素分支漏传图像变换参数。补齐该参数再构建，不降低测试。
- #16 API36 截图目视核对：原生及旋转扫描页均高亮第二处词；非物理平板。新增真实横向平板并排校对界面：支持原件回跳、保留修订输入、确认入库及独立软件平板视口探针。新增 T03 实际耗时、识别输出和回退记录。待 CI 验证。

### 第六轮（1a0e056e / 全模块增强）
- [#19](https://github.com/RT-C-6668882025/Paper-Android/actions/runs/52436440571) 编译及网关通过，0.5.0/5、包名、min29/target33、启动 Activity 校验通过。验证 APK 70,443,728 字节，SHA-256 `c7ca31cbf3fe656db2f6ed238c9240b790a63b56743b80253019f75c0c0c5d1e`，非正式签名包。Android 29/33/36 实际矩阵进行中。
- 集成 T04 同版本 MD/PDF、稳定块内笔迹与重排、可读来源引用和恢复探针；T05 格式/加密/重复导入、SQLite FULL、备份验证与故障恢复；T06 实际 HTTP/OAuth、超过 1MiB PNG 和 25 秒任务、回执与撤销测试；P2 原件版本树、目录、多来源和真实知识 UI 探针。未宣称 Android、实际云盘或 Muse 通过。
- 新一轮独立 CI；不覆盖上一轮矩阵证据，不发版。

- 11:02：[#20](https://github.com/RT-C-6668882025/Paper-Android/actions/runs/52437049245) 实际 Gradle 编译、网关、版本元数据和中文字体校验通过；无正式签名 APK 70,476,496 字节，SHA-256 `c8463e8b75622f2211b3ebe9ae52c5a7333f58df083710d16ad00dcd68346782`。第二轮 Android 29/33/36 矩阵已启动。尚未确认应用测试结果、真机或发布签名。

- 11:05：[#19 三版本](https://github.com/RT-C-6668882025/Paper-Android/actions/runs/52436440571) 均实际启动、覆盖安装并进入仪器测试；磁盘问题已修复，原先 API29 原生识别超时不再列入失败。三版本一致报告两项失败：中文 PDF 文字层、知识库 UI 选择动作。已安排按日志定位根因，不降低断言。首轮仪器失败使同一工作流后续断网/重启/100 页/软件平板阶段未执行，不能标为通过。#20 独立三版本测试仍在运行。

### 第七轮（#21）
- #19 中文文字层失败查明 PDFBox 反向 cmap 选择共享字形首个字符；固定原始字体实际检查 30,890 个码点、497 个共享映射（非/⾮、文/⽂、食/⻝）。使用 fontTools 4.55.3 生成唯一 glyph ID；所有码点、度量与原字形保持，生成字体 10,700,608 字节，固定 SHA-256 `c970c1f869945f7e5a2621d8dd8521d6c6493e28356a63d771282d9c4e40b2cf`。Android PDF 抽取仍须实际严格验证。
- 知识库 UI 评分竞态修复：等待实际新对话框，严格验证四个选择及评分历史；不降低业务断言。
- CI 独立执行覆盖升级、首次断网、重启、100 页、软件平板及深色/大字号/软键盘状态，任一失败最终仍报告失败；保存模块日志。软件模拟不代表物理设备。#20 矩阵仍在运行。

### 第八轮（#22）
- #20 三 Android API 最终一致失败四项：实际 SQLITE_FULL 自动回滚后 Android 清理再次回滚并掩盖主异常；中文 PDF 共享字形；知识库两项 JSON 斜线转义导致测试字符串误判。前两项分别修复事务主异常保留和 #21 字体；目录测试改为精确解析真实 block ID 和目录字段，并新增实际树展开/持久化，不降低断言。
- T01 增加真实 1/5/19 个非空绘制片段的完整视觉行编辑，连续改写、原件保持、邻近像素检查，缺字/多字体/无法安全替换时转可重排副本。P0-05 增加可选 HTTPS 模型 API：设备安全密钥、精确范围预览与用户确认、错误/过期候选拒绝、共用草稿与批准。测试使用本机实际 HTTP 和合成数据，不连接外部真实模型。
- 增加 [依赖和授权清单](DEPENDENCIES.md)、固定 PDFBox 原始许可证/NOTICE、ML Kit 闭源 SDK 条款说明，CI 真实记录解析依赖/文件、APK 分类包体与发布许可检查。T03 识别指标将独立保存，未测指标保持为未验证。
- [#21](https://github.com/RT-C-6668882025/Paper-Android/actions/runs/52438801004) APK、网关、固定字体唯一 glyph ID 检验通过；无正式签名 APK 70,548,264 字节，SHA-256 `fba4097fe6466772644a2760c9ec037a2f8ccc266bc0d5d99031f0c36292ec30`。三版本完整独立阶段正在执行。

- 11:21：[#22](https://github.com/RT-C-6668882025/Paper-Android/actions/runs/52439509256) Gradle APK、网关、依赖审计均成功。无正式签名 APK 70,588,352 字节，SHA-256 `d5529929c4cd712beacdaf2dce2809a5fddee03cc0646661d8150dfb468de88f`。依赖审计 [artifact](https://github.com/RT-C-6668882025/Paper-Android/actions/runs/52439509256/artifacts/18111261585) 已生成；仍需核对实际许可证/NOTICE，不能把自动检查当成法律合规结论。#21 / #22 三版本 Android instrumentation 均在运行，未发版。

### 第九轮（#23）
- #21 API36 实际独立回归获得 `PAPER_OFFLINE_NETWORK_OK`、`PAPER_TABLET_REVIEW_OK`、`PAPER_UI_APPEARANCE_OK`。中文 PDF 断言已越过，随后编辑器图像探针失败：旋转裁剪图分页到下一页，原检查误固定第 1 页。改为读取同稳定块布局实际页号来验证 XObject、中心原图颜色像素与来源引用。整套测试仍须通过，实体设备未验证。
- #22 依赖审计实际解析 70 个运行时模块/71 个构件，六项必要通知检查通过；33 个 Google 上游通知未独立打包，BC/Guava 文本署名及 POM 查询需补救。已加入构建前按真实坐标命名空间原样打包通知、构建后字节校验，以及固定 BC/Guava 原始文本、POM 查询修复；法律/分发门禁仍需实际审核。
- #21/#22 实际 Android 矩阵继续，不发布未验收 APK。

- 11:32：[#21 Android 10](https://github.com/RT-C-6668882025/Paper-Android/actions/runs/52438801004/job/162218227371) 实际断网强制停止/重启后来源回跳通过，100 页混合讲义处理通过（10 个扫描页，88,187 ms，首页 9,455 ms，采样 Java heap 63,075,536 B / Native heap 61,200,840 B / PSS 146,021 KB）。Android 10/13 实际本机 MCP 大图、长任务、重复回执与撤销通过。整轮主探针仍有旧四项失败，不能计整体验收完成。
- [#23](https://github.com/RT-C-6668882025/Paper-Android/actions/runs/52441050288) APK、网关、依赖审计成功；验证 APK 71,239,903 B，SHA-256 `85c12de2e8d34ab647d778c8a2843b2b6bd619418dc8c264fe2abaa2dfe7fb44`。实际 [依赖审计](https://github.com/RT-C-6668882025/Paper-Android/actions/runs/52441050288/artifacts/18111736948) 返回 mechanical_checks_passed、issues=[]、manual_review=[]，9/9 必要通知资产校验通过，70 模块/71 构件、95 网关依赖；仍须遵守 SDK 条款，非法律认证。#22 与 #23 三版本矩阵正运行。

- 11:35：[#22 API36](https://github.com/RT-C-6668882025/Paper-Android/actions/runs/52439509256/job/162220950302) 及 [API33](https://github.com/RT-C-6668882025/Paper-Android/actions/runs/52439509256/job/162220950276) 实际覆盖安装/断网均通过 store、knowledge、knowledge-ui、visual-edit (1/5/19)、模型 API 与工作区 MCP 探针；完整应用测试仍因旧裁剪页断言失败（#23 修复）。不是实际外部模型或 Muse 联调。API36 独立平板/外观测试再次通过。
- [T03 实测表](ci/T03-MEASURED.md) 记录 API36 覆盖安装/断网两次实际识别数据：混合三种层各两个目标词，旋转表格完整单元格，复杂合并格不猜测，低质量照片仍可能高置信误读，必须支持人工校对。

- 11:53：[#23 API36](https://github.com/RT-C-6668882025/Paper-Android/actions/runs/52441050288/job/162225813072) 和 [API33](https://github.com/RT-C-6668882025/Paper-Android/actions/runs/52441050288/job/162225813003) 两次（覆盖安装/首次断网）完整模块、引擎、UI、MCP 均通过；API36 软件平板/外观通过，实际深色阅读页和来源高亮已目视核对。API29 最终矩阵仍运行。增加 [0.5.0 候选交接说明](RELEASE-0.5.0.md) 及网关撤销说明。原签名文件未发现，已向用户询问；真实实体设备、Google Drive 与 Muse/WordTok 仍未验证。未发版。

### 11:55 最终 CI 候选（尚未正式签名）
- [构建与网关、API29/33/36 五个 jobs 全部成功](https://github.com/RT-C-6668882025/Paper-Android/actions/runs/52441050288)，代码 `3fdb68a0ec5016a52e7dfc1b9d68c0ec34e4ddac`；所有 Android 模块在覆盖验证安装及首次断网均通过，API29 额外重启及 100 页批处理均通过；API36 软件平板/外观通过。崩溃日志为空。100 页批处理实测 88,912 ms，首页 9,022 ms，采样 PSS 143,403 KB，10 扫描页。
- 候选 unsigned APK 71,239,903 B，SHA-256 `85c12de2e8d34ab647d778c8a2843b2b6bd619418dc8c264fe2abaa2dfe7fb44`。[交接说明](RELEASE-0.5.0.md) 已备。正式生产签名、真实手机/平板、实际云盘和 Muse/WordTok 仍需资源；不擅自换签名或宣称真机验收。将原本分别验证 8 页几何和 2 页真实重启的 T02 加强为 8 页整链实际重启验证，继续开发。

### 第十轮（#24，仅测例增强）
- 上一轮生产候选代码/三版本完整 CI 已通过。本轮不改生产代码，只补强 DEVELOPMENT.md 的 T02：8 页（原生/扫描各 4 种旋转）、真实触控选第二次 reluctant、同一选区重复提交、逐条校对确认、强制停止进程后验证原件摘要及 8 条原位高亮；使用实际 Android 探针。
- 改善深色大字截图等待，强制实际页面像素包含白纸/文字且主要控件可见，在屏截图中检查 48dp 触控边界。所有断言仍严格，未将模拟器当实体设备。

### 12:19 用户确认新的正式签名
- 用户明确选择 0.5.0 采用新正式签名、全新安装，不能覆盖 0.4.0。这替代原同签名升级约束，仅首次 0.5.0 新安装；未来版本保留新签名。旧版已安装者先安全备份再卸载，Android 卸载会删除应用私有存储。
- 新签名公钥证书 SHA-256：`487c58e54872999aee6caadf5b1995dd5795d85231d7d6f643bd892da2e1fff1`。私钥及密码独立保留于安全离线位置，不提交仓库、不进入 Actions。签名门禁独立核对原证书、批准新证书、精确已验收 APK 内容，并用实际新签名 APK 在 Android 10 模拟器全新断网启动验证。仍不替代物理设备验收。

### 第十一轮（#25）
- #24 APK 与 #23 运行时 639/640 ZIP 项逐字节一致，仅 AGP 提交编号不同。#24 API33/36 覆盖验证阶段均在非法令牌 HTTP 路径连接重置，首次断网正式模块回归全部通过。修复真实 HTTP 401 拒绝路径：对小且格式完整的请求体限时丢弃，不解析、不执行，超大/畸形/slow client 仍早拒；测试分片发送以重现并只读取 HTTP Content-Length，保留 401 及授权断言，没有重试写入。
- #24 API36 严格真实屏幕成功：白纸文字像素（白 63382，深色 1949，59 行）、主要控件可见和尺寸通过、软件平板通过。T02 完整八页探针补充每轮独立 PDF ID、重启笔迹断言，继续最新 Android 验收。
- 用户已批准新签名；先完成最新精确候选验证，再签名，正式签名与用户实体设备测试仍分开。

### 第十二轮（#26，仅八页测试同步修复）
- #24 API29 实际主模块覆盖安装与断网均通过，100 页独立批量也通过；新八页重启 seed 提前读取数据库失败。实际旧两页探针会等待手势确认，此测试遗漏 GestureDetector 单击确认等待。改为等待真实触摸产生的持久化记录后再验证并提交两次，重启截图前等真实 Board 布局。不改产品代码或跳过输入。
- #25 实际 HTTP 拒绝边界修复候选正在构建；本轮同步补齐测试，继续三版本完整回归，与 #25 生产代码相同。新正式签名已准备但暂未发版。

### 12:48 最新候选完整 CI 全绿
- [#26 精确构建及三 Android 模拟器共五个任务全部成功](https://github.com/RT-C-6668882025/Paper-Android/actions/runs/52448645155)，代码 `a51a71d2709dd97583ac6afb993611b8bacfdef1`。
- T02 实际 8/8 页面触控选择、重复提交两次、修订保存；强制停止进程后实际 8/8 页准确来源锚点，仅第二处绿色像素验证通过。Android 10 100 页实际批处理、断网均通过；API36 平板、真实阅读像素与主要触控控件通过。无真机/实际外部服务冒充。
- 新签名 APK 71,246,619 B，SHA-256 `107da81cc2ceb6162e0cb6a17cd66125fb56b6a7c198f192c00a0aae16b80093`，离线 apksigner/zipalign、包名版本校验及原始 APK 全 640 项解压 SHA 完全一致，原无签名候选 SHA `a48b5fe84b2cd10daf441202be73bfdfd1884e86450219c3e4b6fce9a1c1ffca`。
- [GitHub 私有发布草稿](https://github.com/RT-C-6668882025/Paper-Android/releases/edit/untagged-11ba522c4b41b786e631) 已保存，尚未公开。独立 CI 从草稿下载实际资产、核对签名与已验收内容并全新安装，新签名不能覆盖 0.4.0。实体手机/平板及真实云盘/Muse 仍需实际资源验收。

### 12:55 正式签名包验证完成（仍为草稿，等待用户决定）
- [独立签名验证](https://github.com/RT-C-6668882025/Paper-Android/actions/runs/52451956392) 两个任务通过。实际从 GitHub 私有草稿下载的唯一 APK SHA-256 与离线正式签名包完全相同，`PAPER_TEST_RUN_VERIFIED`、`PAPER_NEW_SIGNER_OK`、`PAPER_SIGNED_PAYLOAD_OK 640`，实际新签名 APK 在 API29 断网全新安装并启动 `PAPER_PRODUCTION_SIGNED_CLEAN_INSTALL_OK`；冷启动 1537 ms、崩溃日志为空。
- 用户已收到同一签名包供实体设备试用。设备测试与真实 Muse/WordTok/Google Drive 联调仍标明未验证，等待用户选择先真机验收或确认注明未验收项后正式发布。不会将草稿或模拟器验收冒充正式发布或实体设备验收。
