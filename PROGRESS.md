# Paper 实施追踪表

目标：按 [DEVELOPMENT.md](DEVELOPMENT.md) 完成全部 P0 / P1 / P2 后统一发版。
起点 main: `0880fd8a43ad857c25aefc446651fbe6d2fe7665`；包名 `studio.paper.workspace`；现有 0.4.0, versionCode 4, minSdk 29。
0.4.0 发布脚本要求的签名证书 SHA256：`c26d16f38b20ea081bdbece804c0b182dc96bad7ae7c2311e64561ab24a82b6f`（先记录脚本值，正式发布前独立校验 APK）。
开发分支 `paper/integration`；仅验证，未获整体验收不合并 main，不触发正式发布。

更新规则：实现中 ≠ 已完成。只有实际功能和对应验收通过才记通过；未验证设备明确标注。每批记录提交、测试证据、缺口。
基线：读完现有构建、UI、旧 Probe、网关和发布脚本。旧 Probe 使用生成的英文 PDF，不代表真实用户双语扫描讲义；本分支基线 CI [#11](https://github.com/RT-C-6668882025/Paper-Android/actions/runs/52432173527) apk / gateway / Android 13 emulator 通过，publish 跳过。。

| ID | 范围 | 负责人/分支 | 状态 | 提交 | 测试/证据 | 遗留问题 |
|---|---|---|---|---|---|---|
| A01 | Gradle、依赖、CI 与签名连续性 | paper/a01-build | 已提交首版；集成验收中 | af59b918 | A01 Actions #14 APK / gateway 通过；29/33/36 pending | 未完成全部手册验收 |
| A02 | PDFBox、OCR、坐标与选择 | paper/p0-recognition | 已提交首版；集成验收中 | af59b918 | 模块测试已纳入 Probe；待 CI 结果 | 未完成全部手册验收 |
| A03 | 文档布局与可重排编辑 | paper/p1-editor | 已提交首版；集成验收中 | af59b918 | 模块测试已纳入 Probe；待 CI 结果 | 未完成全部手册验收 |
| A04 | SQLite 数据合同、原件和事务 | paper/p0-store | 已提交首版；集成验收中 | af59b918 | 模块测试已纳入 Probe；待 CI 结果 | 未完成全部手册验收 |
| A05 | 授权、本机/网关、回执 | paper/a05-mcp | 已提交首版；集成验收中 | af59b918 | 模块测试已纳入 Probe；待 CI 结果 | 未完成全部手册验收 |
| P0-01 | 工作区与导入 | paper/p0-store + integration | 已提交首版；集成验收中 | af59b918 | 模块测试已纳入 Probe；待 CI 结果 | 未完成全部手册验收 |
| P0-02 | 文字层与 OCR | paper/p0-recognition | 已提交首版；集成验收中 | af59b918 | 模块测试已纳入 Probe；待 CI 结果 | 未完成全部手册验收 |
| P0-03 | 识别交互、跨页多选 | integration + paper/p0-recognition | 已提交首版；集成验收中 | af59b918 | 模块测试已纳入 Probe；待 CI 结果 | 未完成全部手册验收 |
| P0-04 | 校对、确认与回跳 | integration + paper/p0-store | 已提交首版；集成验收中 | af59b918 | 模块测试已纳入 Probe；待 CI 结果 | 未完成全部手册验收 |
| P0-05 | AI 候选和混合草稿 | paper/a05-mcp + integration | 已提交首版；集成验收中 | af59b918 | 模块测试已纳入 Probe；待 CI 结果 | 未完成全部手册验收 |
| P1-01 | 段落连续编辑 | paper/p1-editor + integration | 已提交首版；集成验收中 | af59b918 | 模块测试已纳入 Probe；待 CI 结果 | 未完成全部手册验收 |
| P1-02 | 原版安全修改与重排副本 | paper/p1-editor | 已提交首版；集成验收中 | af59b918 | 模块测试已纳入 Probe；待 CI 结果 | 未完成全部手册验收 |
| P1-03 | Markdown 转 PDF、资源与布局 | paper/p1-editor | 已提交首版；集成验收中 | af59b918 | 模块测试已纳入 Probe；待 CI 结果 | 未完成全部手册验收 |
| P1-04 | 版本、同步与历史 | paper/p0-store + paper/p1-editor | 已提交首版；集成验收中 | af59b918 | 模块测试已纳入 Probe；待 CI 结果 | 未完成全部手册验收 |
| P2-01 | 快记、块、大纲与文档树 | paper/p2-knowledge | 已提交首版；集成验收中 | af59b918 | 模块测试已纳入 Probe；待 CI 结果 | 未完成全部手册验收 |
| P2-02 | 标签、属性、多视图与双链 | paper/p2-knowledge | 已提交首版；集成验收中 | af59b918 | 模块测试已纳入 Probe；待 CI 结果 | 未完成全部手册验收 |
| P2-03 | 手写、标注、套索与自由布局 | integration | 已提交首版；集成验收中 | af59b918 | 模块测试已纳入 Probe；待 CI 结果 | 未完成全部手册验收 |
| P2-04 | 摘录卡与多来源回跳 | paper/p2-knowledge | 已提交首版；集成验收中 | af59b918 | 模块测试已纳入 Probe；待 CI 结果 | 未完成全部手册验收 |
| P2-05 | 间隔复习、附件、导出映射 | paper/p2-knowledge | 已提交首版；集成验收中 | af59b918 | 模块测试已纳入 Probe；待 CI 结果 | 未完成全部手册验收 |
| P2-06 | 全文检索与上下文 | paper/p2-knowledge | 已提交首版；集成验收中 | af59b918 | 模块测试已纳入 Probe；待 CI 结果 | 未完成全部手册验收 |
| T01–T08 | 最终 Android 与网关完整验收 | integration | 待执行 | — | — | 待真实验收 |
| R | 验证签名连续性与正式 Release | integration | 待执行 | — | — | 待真实验收 |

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
