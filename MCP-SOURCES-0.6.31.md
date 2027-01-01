# 0.6.31 · 外部资料与 MCP 交互审查

审查基线为 [9920874](https://github.com/RT-C-6668882025/Paper-Android/tree/9920874d5820be8a5955061b84d6592b5ca370e3)。本文记录静态审查与开发建议。下文的现状表描述改造前的基线。P0 第一版已进入开发分支，尚未发版。

## P0 首次实现与取舍

参考 [MCP TypeScript SDK 可选工具参数](https://github.com/modelcontextprotocol/typescript-sdk/blob/09a097deb995baa66467bf044d21b62c1f9a0eef/docs/servers/tools.md#L30) 和 [MCP 安全指引](https://github.com/modelcontextprotocol/modelcontextprotocol/blob/b01915d4bbce59b39f65a36a89282f40e72921a4/SECURITY.md#L179)。对比新增工具、复用库任务列表和单独交付临时任务编号三种方案。新增工具需要升级中继白名单，列出临时任务会让其他共用连接的客户端发现编号。因此沿用目录 28 的图片返回和工具名，使用可选 book 字段区分旧调用，设备端在查找知识库前独立分派无库请求。

用户确认预览后主动复制识别指令，编号通过可信对话交给外部 AI。配对连接与编号共同提供访问条件，不识别同一配对下的不同客户端。用户仍需主动提交指令。旧中继初始化文字可能引导模型先列库，建议同步更新中继和刷新工具定义。

首次发送直接使用本次响应。临时任务不进入设备重试队列，发送图片前再次检查任务有效性。普通写入仍按原规则补交回执。测试范围见 [实施追踪](PROGRESS.md)。

## 先让一张选区独立完成任务

用户从系统文件选择器打开云盘 PDF，框选一段，看到将共享的实际图片。确认仅共享这次选区后，外部 AI 读取图片并返回文字。用户回到原页对照，选择复制、保存为旁注或放弃。全程无需建库，也无需授权 AI 访问其他文件。已有长期授权在确认页单独说明，用户可撤销。共享只提供 MCP 工具，仍需从外部客户端发起模型请求。

## 现状和边界

| 路径 | 代码证据 | 影响与决策 |
|---|---|---|
| 打开与导出 | [Home.java](src/Home.java#L647) 把 URI 读入缓存并生成阅读视图，[保存](src/Home.java#L863)拒绝同 URI，导出 PDF | 保留现有导入、另存与批注能力。单独提供直接打开，明确区分原文件、本地草稿和导出副本。转换得到的 PDF 不得覆盖 Markdown 或图片。 |
| 工作区 | [Home.java](src/Home.java#L1133)、[Spaces.java](src/Spaces.java#L61)、[Catalog.java](src/Catalog.java) 使用应用内 composer 目录和库目录表 | 当前数据仍由本地结构组织。第三方目录直接列出提供方内容，禁止自动生成同名库。旧目录、标签、历史版本、回收站和备份按旧格式读取。 |
| 目录同步 | [PaperSync.java](src/PaperSync.java#L98) 校验清单、哈希和分叉，发布前再读远端 | 保留为旧页面同步。清单版本只能证明 Paper 发布的内容，不能证明任意云盘原件未变。 |
| 授权 | [BookLink.java](src/BookLink.java#L38) 先取 book 再分派识别，[RecognitionRequest.java](src/RecognitionRequest.java#L44) 要求模式 2 或 3 | 当前识别依赖库级询问或编辑授权。用户为了分享选区会同时开放库内其他内容。属于授权范围过宽的交互问题，未发现可据此断言的未授权读取。 |
| 返回结果 | [RecognitionRequest.java](src/RecognitionRequest.java#L59) 禁止答复后再读图，拒绝不同答案覆盖，返回待校对。[AiConnectionService.java](src/AiConnectionService.java#L187) 停止时清任务 | 复用预览、校对和来源定位。区分临时任务与已保存草稿，明确告知失效原因。保留用户已确认的本地草稿，临时图片不进入备份。 |
| 中继 | [relay.mjs](book-relay/relay.mjs#L10) 有工具白名单，目录 28 对读图有[专门处理](book-relay/relay.mjs#L105)。[部署说明](book-relay/README.md) 记录旧目录降级 | 仅改 Android 界面无法解除协议对库的依赖。新旧设备、工具目录与客户端缓存需交叉测试。 |

## GitHub 方案取舍

- [Nextcloud Android DocumentsStorageProvider](https://github.com/nextcloud/android/blob/3b28a997fb5428dc4385781420daf5efd95cb09b/app/src/main/java/com/owncloud/android/providers/documentstorage/DocumentsStorageProvider.kt#L145) 按文档 ID 和打开模式交给提供方处理。首轮沿用 Android 系统文件选择器（SAF），让已安装且支持该接口的云盘负责登录与目录。验证实际能否读、创建、持久授权和离线重开，不能对所有云盘承诺可用。
- [Nextcloud Android Library 上传实现](https://github.com/nextcloud/android-library/blob/a1443de6d52cff5ab1cd7070e508ddc0d92443b7/library/src/main/java/com/owncloud/android/lib/resources/files/UploadFileRemoteOperation.java#L260) 可带 If-Match 并读回 ETag。确需原位写入时再评估 WebDAV 适配。仅在提供方支持可靠的条件更新、用户确认且版本匹配时允许覆盖。普通 SAF 先读再写仍有并发窗口，默认用新文件或本地旁注。
- [MCP 文件系统参考实现](https://github.com/modelcontextprotocol/servers/blob/aeb33c4a7f9761f1428760579209344cbb7cb997/src/filesystem/lib.ts#L327) 将允许目录纳入访问校验。沿用逐次检查的思路。Android 用提供方身份、文档 ID、会话及授权范围校验，禁止模型传任意路径或 URI。仅选区授权不提供目录枚举。以上仅借鉴设计，未引入依赖。

## 实施顺序与验收

### P0 · 临时授权与库授权分开

1. 沿用现有配对和复制地址入口。为临时识别增加独立的工具能力声明和分派路径，先检查配对会话与任务，再处理读图和交回文字。旧工具继续按原库授权校验。禁止仅删除 book 参数或放宽库权限。
2. 在设备端生成不可预测的任务标识，绑定会话、来源版本、页码、实际选区和到期时间。需要向外部客户端传递本次任务凭据，不能仅靠可枚举的任务列表。若连接由多个客户端共用，明确提示共享范围。取消、换配对或到期立即拒绝新读取，发送前再核验。已交给外部 AI 的图片无法远程收回。
3. 同步更新设备工具定义、中继白名单、图像返回、临时记录清理、部署说明和兼容测试。旧中继显示升级提示并提供复制选区或本地校对，禁止自动要求开放整库。提交只生成预览，重试同一结果不重复插入。
4. 验收覆盖零知识库、无库授权、已有只读授权、过期、重复提交、断线、跨配对和服务重启。验证其他文件不可见、旧授权不扩大、任务结束后不可再取图。原有库级编辑另做回归。

### P1 · 来源与结果保存

- 系统选择文件后显示来源、读写能力和本地状态。能持久授权才记住来源，权限失效引导重新选择并核对文件身份。最近使用按来源身份去重，不能按标题合并。
- 默认保存本地旁注，用户主动选择导出副本。支持条件更新后再开放原件写回。原件已变时保留草稿并提供对比、另存和取消。区分本地已保存、提供方已接收和远端已确认。
- 手机与平板复用现有预览及确认组件。保持阅读位置、缩放和选区。测只读 PDF、同名异源文件、取消文件选择、离线重开、权限被撤销、提交时远端更新及返回原页。检查每个状态只有一个同用途主操作。

### P2 · 逐步简化首页

先验证一个真实云盘提供方和本地目录。通过上述验收后，再以最近使用和资料来源为首页重点，将原有库作为兼容入口。暂停扩展独立的云端目录、回收站和同步引擎。迁移前做备份往返和撤回演练，不自动移动原件或继承 AI 授权。

本轮未运行云盘真机、外部模型或新版协议联调。下一次代码提交先用模拟提供方和中继测试固定 P0 的拒绝条件，再接入现有选区 UI。
