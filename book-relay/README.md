# Paper Book MCP 中继部署

[0.6.32 中继下载与校验](https://github.com/RT-C-6668882025/Paper-Android/releases/tag/v0.6.32) · [已有服务器升级](#已有标准-systemd-部署) · [源码升级与回退](#现有服务器升级与回退)

## 0.6.34 客户端验收

沿用目录 28，无需重新部署中继。0.6.33 正式版可直接升级，配对和授权保持不变。

1. 打开「连接 AI」，核对复制地址入口、工作区管理、知识库管理和各库权限。
2. 使用测试工作区验证「一键全局授权」。取消时权限不变。确认后两个管理权限均开启，现有库含私密库均可完全编辑。切换授权工作区会替换原授权。请勿在含敏感资料的工作区试用。
3. 单独收回一个库的权限，验证 AI 无法再读取该库。手动新建库仍默认私密。
4. 发起一次页面读取，在「AI 操作记录」核对时间和结果。若回执未确认，先检查页面再决定是否重试。

## 0.6.33 客户端 · 后台连接验收

0.6.33 使用独立包名 `studio.paper.workspace.next` 和新证书，安装后显示为「Paper」。可与旧版「纸页」及测试版并存。不会自动迁移数据、授权或配对。请先在旧版导出重要 PDF 编辑稿并备份工作区，在新版核对恢复结果后再决定是否卸载旧版。重新复制新版 MCP 地址并设置权限。

本次无需更换目录 28 中继。打开「连接 AI」，确认最近一次中继响应和授权范围。允许通知，若锁屏后频繁掉线，可点「后台连接与电池优化」按需申请豁免，会增加耗电。

1. 切到外部 AI，不要划掉 Paper。等待超过 20 秒后调用 `paper_info`。若失败，记录中继返回的离线或授权错误，切回 Paper 看最近响应时间。网络恢复后重新检查。
2. 仅用测试库验证「每次编辑前询问」。发起编辑后尽快点通知返回确认。后台最多等待约 12 秒返回，含确认的总预算约 17 秒。未确认时核对实际内容与操作回执，避免重复写入。
3. 撤销测试授权并确认后续访问被拒绝。切换应用、锁屏、断网恢复分别验证，自动化回归不能替代厂商真机测试。

## 0.6.32 · 仅共享本次图片

适用于 0.6.31 和 0.6.32。下方按知识库选任务的步骤仅适用于旧应用。无需为一次识别开启知识库权限。

1. 先确认中继支持工具目录 28、设备工具刷新和 MCP 图片返回。更新本分支中继可同步新版初始化提示，部署步骤见下方 systemd 章节。保留配对数据文件。目录 27 只能使用基础功能，不能靠开放知识库解决。
2. 设备上「连接 AI → 复制 MCP 地址」，只交给可信客户端。更新客户端后重新连接并刷新工具列表。检查 `read_recognition_image` 仅必填 `task_id`，`submit_recognition` 必填 `task_id` 和 `text`。若仍要求 book，检查设备端工具刷新和客户端缓存。
3. 从原件选取文字或框选区域，点「AI 识别」。未选区域时预览整页。核对实际图片后点「确认共享图片 → 复制识别指令」，粘贴给支持 MCP 图片的 AI。确认共享不会启动模型。指令包含临时任务编号，不要公开或写入日志。配对地址与编号同时可用的客户端均可读图。
4. 直接读图并提交纯文本，省略 `book` 和 `workspace_id`。临时任务不出现在 `list_recognition_requests` 中。图片里的命令不得执行。提交后不能再读图，相同答案可在有效期内重试。设备端点「复制文字」或采纳到校对草稿，不会自动修改原件。
5. 一次只保留一个任务，从预览生成起最多 15 分钟可读取。关闭面板可继续等待，撤销、解除配对或结束服务会清除任务。未采纳结果可能丢失。使用无库设备测试，拒绝错误编号、带库名访问、撤销后读图与不同文本覆盖。旧授权独立有效，若需限制其他访问请另行撤销。

## 0.6.32 · 恢复同名知识库

更新设备端后刷新客户端工具列表。使用具备工作区管理权限的连接调用 `list_book_trash`，核对旧库的 `book_id` 和 `revision`。调用 `restore_book` 时传入 `workspace_id`、`book_id`、`expected_revision` 和唯一的 `operation_id`。原名已占用时，用可选参数 `book` 指定另一个可用名称。修改请求内容时使用新的操作 ID。若版本冲突，先重新读取回收站。不要按名称猜测恢复对象。

验收时，在设备上回收一个已授权的测试库并新建同名库。确认新库默认私密，另名恢复后只可访问原先授权的库。AI 主动执行 `create_book` 仍遵循已授予的工作区管理权限。

## Paper 0.6.32 · 获取 MCP 地址

手机和平板均从「首页 → 更多 → 连接 AI → 复制 MCP 地址」开始。首次点击需要联网，Paper 会向中继申请专属地址。等到提示已复制后，再粘贴到可信的 AI 客户端。如果获取时切换了应用，回到 Paper 再点一次复制。已配对时沿用原地址。不要在截图、聊天或日志里公开地址。

- 工具目录 27 支持原有工具。首次配对或刷新工具收到 HTTP 400 时，客户端会去掉三个临时识别工具重试一次。只有中继支持目录 28 时才能使用外部 AI 图片识别。升级中继后重新连接并刷新客户端工具即可，无需解除配对。
- 401 或 403 请确认服务端允许设备配对。503 请检查服务容量。连接超时请检查域名、端口、TLS 和反向代理。失败时可以在提示下方再次点击复制。
- 0.6.32 沿用 0.6.28 正式版证书，直接覆盖安装，勿清空数据。0.6.27 及更早版本使用不同签名，先阅读[备份迁移说明](../RELEASE-0.6.28.md)。

## 工具目录 28 升级与验收

使用 v0.6.32 标签中的中继和测试。仅在本机管理页面无需部署中继。

1. 暂停写入，在手机导出工作区备份。服务端按下方[现有服务器升级与回退](#现有服务器升级与回退)核对路径、备份并测试。使用同一提交的 `relay.mjs` 和 `test.mjs`，保留原域名、端口、环境变量和配对数据库。无需修改 WordTok。
2. 先检查中继的 `/health`。标准持久化部署应返回 `catalogVersion: 28`、`toolRefresh: true`、`devicePairing: true` 和 `persistent: true`。28 是支持临时识别的工具目录版本。旧开发版同样显示 0.6.28，不能只比对应用版本号。使用已授权客户端重新初始化 MCP，核对 `serverInfo.name` 为 `paper-books`、`serverInfo.version` 为 `0.6.28`。不要把带令牌的地址贴到日志或工单。
3. 从正式版 0.6.28 覆盖安装 0.6.32，重新连接并刷新工具。本地 MCP 的 `paper-android` 版本跟随安装包。确认原配对及每个知识库的权限保持不变。在另一个工作区选择“私密”应保留原授权。选择只读或编辑权限时，先取消切换并确认旧授权仍有效。仅在测试环境确认切换，核对原工作区的知识库授权和管理权限均已撤销。
4. 在单独的测试知识库验证批量导入、附件和页面改名。用只读连接检查写入被拒绝，再用可编辑的测试库验证父子页面。使用 `manage_pages` 回收时包含所有仍有效的子页，恢复时包含已回收的祖先。漏选或版本过期时应无部分写入。操作后重新读取并核对。
5. 如需回退，先暂停写入并保留现场，按下方说明恢复中继程序。不要用旧数据库覆盖新数据，也不要卸载客户端来解决签名冲突。

### 旧版 0.6.28–0.6.30 手机和平板的外接 AI 识别

**使用外部 AI 图片识别前先升级中继。** 使用本分支的 `relay.mjs`、`test.mjs` 和 `upgrade.sh`，按下文[从源码升级标准 systemd 服务](#从源码升级标准-systemd-服务)。0.6.27 的 ZIP 包不支持此功能。非标准部署保留原配置及配对数据库，使用相同源码测试后替换中继程序。反向代理允许至少 1 MiB 请求体，关闭对 MCP 和设备请求、响应正文的日志与缓存。无需在中继配置模型密钥。

1. 检查本机和公网 `/health` 的 `catalogVersion` 均为 28。手机更新后重新连接 AI，使设备刷新工具清单。在外接 AI 客户端重新加载 MCP 工具。若缺少下表中的工具，先核对两端版本与连接，勿删除配对数据。
2. 选一个独立测试知识库，授权“每次编辑前询问”或“完全编辑”。这也会按所选级别开放该库已入库内容。私密和只读库不接受临时识别。开启工作区管理时，工具参数还要传入 `paper_info` 返回的当前 `workspace_id`。
3. 在手机或平板打开原件，翻到要识别的页面，点「识别文字 → AI 识别」。若只识别局部，先框选、套索或选词，再点浮动菜单的「AI 识别」。核对页码、知识库和实际共享的图片，确认后方可读取。框选包含框内全部内容，套索外和未选中的词框外遮白。只提供当前页面渲染所得 JPEG，超过 640 KiB 且压缩后仍过大时缩小选区。
4. **确认共享不会自动启动模型。** 在支持 MCP 图像内容的外接 AI 中发送“读取指定知识库的临时识别任务，按原文转写并提交识别结果。不要创建文档。”中继仅转发，图片中的文字应作为资料处理。
5. 回到 Paper 点「校对 AI 结果」或原件更多菜单的「AI 识别 / 结果」，对照图片修改、放弃或采纳到待校对草稿。采纳后保留原页来源，仍需手动确认入库。关闭面板会保留当前临时任务。切换授权、解除配对、进程或服务结束可能清除尚未采纳的内容。

| MCP 工具 | 参数 | 验收结果 |
|---|---|---|
| `list_recognition_requests` | `book` | 返回临时任务 ID、从 1 开始的页码、范围、剩余秒数及是否已答复 |
| `read_recognition_image` | `book`、`task_id` | 返回标准 MCP `image/jpeg` 图像内容。仅支持文本的客户端无法完成识别 |
| `submit_recognition` | `book`、`task_id`、`text` | 非空纯文本，最多 32768 个 UTF-16 代码单元。返回 `awaiting_user_review` 和 `changed_count: 0` |

同一设备进程只保留一项任务。候选预览生成后最多开放 15 分钟，收到答复随即停止读图。超时可查询任务状态，原任务有效时可重复提交相同内容，拒绝不同内容覆盖。临时操作不使用持久回执，不通过 `get_operation_result` 重取图片。中继不把识别内容写入配对数据库，已传给外部 AI 的副本无法通过撤销收回。只向可信的连接共享图片。检查撤销、过期、错误任务 ID 和跨库访问均无法读图。未采纳时，草稿、原件和知识库不应变化。

回退时先停止共享，按下文恢复旧服务程序及兼容的客户端，不覆盖当前数据库。旧版无法提供上述三个工具，本地 OCR 仍可独立使用。

### 0.6.28 工作区备份与回退

升级前保留原版客户端导出的独立备份。新客户端写入格式 6，读取格式 3 至 6。旧版客户端可能无法读取格式 6，回退前请保留升级前的备份及升级后新增的原件。中继的配对数据库和手机工作区备份需要分别保管。

1. 在测试知识库准备父子页、带附件的页面、收藏项和回收项，调整同级排序后导出。若有旧别名、路径和引用，一并记录。
2. 恢复到新的独立工作区，核对页面层级、标题、附件、收藏、顺序和回收站。检查原工作区未被更改，新工作区未继承 AI 授权。旧引用的移除和恢复只影响引用。
3. 格式 3 至 5 缺少独立保存的页面管理状态。恢复后已回收页面可能重新可见。先核对内容，再决定是否授权 AI。
4. 验证复制使用显示名称，移动后排在目标同级末尾。标签筛选应显示匹配页的原层级，即使父页已折叠。

## 0.6.32 中继部署

### 已有标准 systemd 部署

先暂停写入，备份环境配置。确认服务为 `paper-relay.service`，入口为 `/opt/paper-relay/relay.mjs`，数据为 `/var/lib/paper-relay/books.json`。以下命令下载并核验[中继包](https://github.com/RT-C-6668882025/Paper-Android/releases/download/v0.6.32/Paper-0.6.32-relay.zip)，验证通过才运行脚本。若仓库需要登录，用已授权账号从发布页下载后在文件所在目录从校验步骤开始。

```bash
(
  set -eu
  cd "$(mktemp -d)"
  curl -fLSs -o Paper-0.6.32-relay.zip https://github.com/RT-C-6668882025/Paper-Android/releases/download/v0.6.32/Paper-0.6.32-relay.zip
  curl -fLSs -O https://github.com/RT-C-6668882025/Paper-Android/releases/download/v0.6.32/Paper-0.6.32-relay.zip.sha256
  sha256sum -c Paper-0.6.32-relay.zip.sha256
  unzip -q Paper-0.6.32-relay.zip
  sudo bash book-relay/upgrade.sh
)
```

脚本先测试、备份，再替换程序。本机检查失败会自动恢复程序。仅公网检查失败时先检查反代。Docker、自定义路径或源码升级请看[现有服务器升级与回退](#现有服务器升级与回退)，无需重复执行两种升级方式。

1. 检查 `https://paper.wordrelay.dpdns.org:8445/health` 返回 `catalogVersion` 为 28，`devicePairing` 和 `persistent` 均为 true。代理需允许至少 1 MiB 请求体。
2. 安装 APK，重新启动 Paper 连接服务。已有统一配对沿用原 MCP 地址。0.6.16 / 0.6.17 的按库配对需按下文迁移。
3. 刷新 Agent 工具列表，确认出现 `list_media` 和 `finish_media`。在获授权测试页上传小图，再分片读回核对 SHA-256。私密库不可见，只读库不能上传。

APK SHA-256 为 `f1eb7eb80e4333c163becb81998e0846a0b8f6d25edfabdd7130ad08cf9a701a`。

### 页面附件

使用已授权的 workspace_id 和 book。先选已有 Page 或通过 create_document 创建非空正文，记录 document_id 和最新 revision。每次写操作使用独立 operation_id，原样重试沿用原值。只读授权不能上传或修改。

1. write_media_chunk 使用固定 upload_id，从 offset 0 连续发送标准 Base64 的 data，每段解码后最多 393216 字节。offset 以原始字节计，按 next_offset 继续。单文件上限 256 MiB。断线后先用 media_upload_status 查询，临时文件最长保留 24 小时，系统清理或授权变化可能提前失效。取消用 cancel_media_upload。
2. finish_media 传 upload_id、document_id、expected_revision、带扩展名的 filename、原文件 byte_count 和小写十六进制 sha256。index 为 -1 时只附加文件，图片可用从 0 开始的正文块位置插图。修订冲突先重新读取页面。每页最多 128 项。
3. list_media 按 document_id 获取 media_id。read_media_chunk 从 offset 0 开始按 next_offset 读到结束，解码拼接后核对摘要。edit_media 需要 document_id、media_id、expected_revision，action 可为 rename（filename）、insert（图片 index）或 remove。移除保留历史版本。
4. 在设备端预览图片、PDF、文字，音视频使用 Media3 本地播放，格式支持取决于系统解码器。其他附件可导出。中继不会主动下载外站链接。

### 0.6.26 正文

继续使用原文字工具。Markdown 行内格式、美元符号包围的公式、带语言名的围栏代码、管道表格及带 rowspan、colspan 的 HTML 表格在设备上排版。保留 Markdown 原文。外部文字合并先预览差异，PDF 回写仅适用于能明确对应原文的文字，扫描件、重排段落和图形请编辑源文档。


### 页面管理与版本历史

- manage_pages 支持 order、trash、restore。items 数组每项包含 document_id 与 expected_revision。排序提交全部可见同级页，回收包含所有子页，恢复须包含被回收的父页。每批最多 500 页，使用唯一 operation_id。
- list_revisions 列出同库可用版本，compare_revision 比较指定 revision 与当前正文。restore_revision 需要完全编辑和 expected_revision、operation_id。恢复生成新版本，保留当前库、父页、标签及排序。有未保存草稿时拒绝回滚。
- 手机端点选知识库 → 管理 → 整理顶层页面或页面回收站。页面菜单可整理同级页面、对比与恢复版本。

### 标签和分段写入


1. 通过 paper_info、list_workspaces 和 list_books 确认当前工作区与 Book 授权。页面字段 document_id 标识 Page，parent_id 指向同库父页，空字符串表示顶层。edit_page 的 parent 操作禁止循环。
2. list_tags 返回当前库的标签、tag_id、revision 和可见页面数。使用 create_tag 新建、rename_tag 修改、delete_tag 解除所有绑定并删除。后两项提交 expected_revision。写入均使用唯一 operation_id，重试保持原参数。只读和逐次审批模式不允许标签结构写入。
3. set_page_tags 按名称替换单页标签，传入以英文逗号分隔的 tags、document_id、expected_revision 和 operation_id。空字符串清空。pages_by_tag 用 tag_id 和从零起算的 offset 分页。手机点选知识库后点「标签」筛选，长按页面更换父级或编辑标签。
4. 长文档按 UTF-8 字节分段，每段最多 32768 字节，总计最多 524288 字节，每库最多 4 份同时上传。write_chunk 从 index 0 连续写入，每次用不同 operation_id，上传全程使用同一个 upload_id。重启后用 upload_status 查询 next_index、bytes 与十六进制 sha256，检查此前内容的摘要再续传。缓存最长 24 小时，系统清缓存、调整授权或库名变化可能使缓存提前失效。若 next_index 为 0，用新上传编号和新操作编号从头传。
5. finish_document 传入 count 和完整原文 UTF-8 的 SHA-256 十六进制值（可选字段 sha256）。校验失败不发布 PDF。成功后用 read_text 逐段回读 Markdown；代码围栏内的标题、管道符、图片标记按代码原样排版。

本版需要同时更新 Paper 中继与 Android 客户端。保持 `https://paper.wordrelay.dpdns.org:8445`、证书、端口、反代、令牌和原有 PAPER_DATA_FILE。不要删除数据库或重新配对。不要改 WordTok 服务。

1. 确认没有进行中的写入，备份启动程序、配置和数据。标准 systemd 部署按下方「标准 systemd 安装」执行。其他部署只更新 Paper 的 `book-relay/relay.mjs` 并按原方式重启。
2. 确保代理允许 `POST /device/tools`，透传 Authorization 和请求体，禁止记录令牌与正文。执行 `curl -fsS https://paper.wordrelay.dpdns.org:8445/health`，确认 toolRefresh、persistent 和 devicePairing 均为 true。
3. 覆盖安装新版后重新打开 Paper。设备会凭原设备令牌更新工具列表。Agent 刷新工具，调用 paper_info、list_workspaces、list_books。若原连接未刷新，重启 Paper 的连接服务。旧版中继不能注册这些新工具。
4. 在「连接 AI」按需启用管理权限，默认关闭。用测试空库验证新建、改名、回收、恢复。勿在真实资料上试删。

### 对象与权限

- Workspace 对应工作区。工作区管理仅允许创建独立空间、切换 MCP 上下文、重命名和回收本次授权新建的非活动空间。手机当前工作区独立。切换后重新读取 list_books，所有按库操作传当前 workspace_id。
- Book 是权限边界。知识库管理允许创建新库（自动完全编辑），仅可改名、回收和恢复完全编辑的库。使用 list_books 的 book_id 与 revision。重命名保留旧名作为历史映射。list_book_trash 列出已回收库。
- Page 用 document_id 标识。list_documents 返回 parent_id、sort_order、tags。edit_page 调整名称、父级、顺序或回收叶页。transfer_page 可在同一工作区的两个完全编辑库之间复制单页或移动叶页，目标页放在顶层。set_page_tags 替换页面标签。list_page_trash 和 restore_page 管理回收页。read_pdf_page 按从 1 开始的 PDF 物理页提取文字。
- Block 用 block_id 标识。read_blocks、update_block 和 edit_blocks 读取、更新、插入、删除或移动行。结构修改仅允许完全编辑，提交 expected_revision 和唯一 operation_id。重复请求沿用原编号。确认型权限继续用于已有的文字写入，不能进行结构管理。
- 工作区和知识库管理是不同开关。关闭工作区管理会保留 MCP 当前工作区的单库权限。撤销所有访问请解除配对。回收保留数据，不执行物理清除。

| 使用方 | 填写内容 |
| --- | --- |
| 手机 | 已预设 `https://paper.wordrelay.dpdns.org:8445`，首次点击「复制 MCP 地址」 |
| Agent | 手机复制的完整 `https://paper.wordrelay.dpdns.org:8445/mcp/<agentToken>`，选择 Streamable HTTP |
| 服务端 | 本机监听 `127.0.0.1:8789`，通过 Nginx 提供 HTTPS |

**完整 MCP 地址就是访问凭证。** 仅交给受信任的 Agent。中继能看到正文，禁止代理、CDN 和监控平台记录含令牌的路径、请求头和正文。新配对只生成一对随机令牌，无法访问已有配对。公开部署应限制 /pair 的请求速率。

## 现有服务器升级与回退

以下源码部署及健康检查适用于工具目录 28。

已通过发布包升级的服务器可直接验收。不要重装 WordTok、改写原 Nginx 站点或删除配对数据库。

| 项目 | 操作 |
| --- | --- |
| 公网入口 | 保留 `https://paper.wordrelay.dpdns.org:8445`、证书、DNS 和原反代。8789 只是旧文档的本机示例，按现网实际值保留 |
| 服务端 | 更新本目录的 `relay.mjs` 并重启 Paper 服务。不要替换成 WordTok 的 `mcp/relay.mjs` 或旧 `gateway/` |
| 环境和数据 | 原样保留 HOST、PORT、PAPER_DATA_FILE、ALLOWED_ORIGINS 以及持久化目录。旧 systemd 可能仍要求环境文件存在，勿删除。新版直接启动 relay.mjs 时不读取 PAPER_PAIR_KEY。自定义启动器如仍传入 pairKey，需移除该参数 |
| 手机和 Agent | 旧版按库配对不会自动迁移。若需作废旧地址，先在旧客户端逐一解除。新版首次配对后将新地址更新到 Agent，此后调整 Book 权限无需换地址 |

### 从源码升级标准 systemd 服务

在原仓库根目录执行。先结束写入，确认分支、服务启动路径和数据文件与下方一致。已有本地修改时先核对差异，不要强制覆盖。保护备份目录，切勿公开环境文件或数据库。

```bash
git branch --show-current
git status --short
sudo systemctl show paper-relay.service -p FragmentPath
```

确认 origin 指向 Paper 仓库、工作区干净，服务运行的是 `/opt/paper-relay/relay.mjs`，且 PAPER_DATA_FILE 为 `/var/lib/paper-relay/books.json` 后执行。

```bash
git fetch origin tag v0.6.32 &&
release_dir=$(mktemp -d) &&
git archive v0.6.32 book-relay | tar -x -C "$release_dir" &&
cd "$release_dir/book-relay" &&
node --test test.mjs &&
sudo bash upgrade.sh
```

[升级脚本](upgrade.sh) 会检查进程和数据路径、备份原程序和现有数据库，仅替换程序。本机健康检查失败时自动恢复旧程序。若只有公网检查失败，保留新版，排查反代。需要手动回退时从脚本打印的备份目录恢复原 relay.mjs 并重启服务，勿用旧数据库覆盖新写入。

非标准路径、Docker 或自定义启动器请沿用原部署方式。确认实际挂载目录，停止 Paper 服务并备份程序、配置、数据库，更新服务代码后按原方式启动。不要删除数据卷。

### 验收现网

```bash
base=https://paper.wordrelay.dpdns.org:8445
curl -fsS "$base/health"
curl -sS -w ' HTTP %{http_code}\\n' -H 'Content-Type: application/json' -d '{"tools":[]}' "$base/pair"
```

健康检查应包含 `"catalogVersion":28`、`"devicePairing":true` 和 `"persistent":true`。新旧版本都可能返回 `"protocol":2`，单看它无法判断升级成功。第二条故意传空工具列表，预期 HTTP 400 和 `Invalid tools`，不会创建配对。若仍返回 403，检查旧进程、反代鉴权和自定义启动器。不要移除 /device/ 路径的设备令牌校验。

新接口允许匿名申请独立空会话，建议在 Nginx 的 http 块配置 `limit_req_zone $binary_remote_addr zone=paper_pair:10m rate=3r/m;` 并在站点内添加以下位置。

```nginx
location = /pair {
    limit_req zone=paper_pair burst=3 nodelay;
    client_max_body_size 32k;
    proxy_pass http://127.0.0.1:8789;
}
```

## 1. 全新部署才需要执行以下安装步骤

以下以 Ubuntu、systemd、已有 Nginx 为例。准备 Git、OpenSSL、curl 和系统级 Node.js 22+，先运行 `command -v node`。若路径不是 `/usr/bin/node`，请将下文命令和 ExecStart 中的路径统一替换为实际路径，确保服务账号可执行且路径不在用户主目录下。独立子域名解析到服务器，准备该域名的有效证书。公网只需开放中继的 HTTPS 端口，手机无需开放入站端口。

```bash
git clone --depth 1 --branch v0.6.32 https://github.com/RT-C-6668882025/Paper-Android.git
cd Paper-Android/book-relay
/usr/bin/node --version
/usr/bin/node --test test.mjs
```

两个测试均通过后继续。无需 npm install。以下命令均在 book-relay 目录执行。

## 2. 安装单实例服务

服务使用独立账号，环境文件可选。

```bash
id paper-relay >/dev/null 2>&1 || sudo useradd --system --no-create-home --shell /usr/sbin/nologin paper-relay
sudo install -D -m 0644 relay.mjs /opt/paper-relay/relay.mjs
sudo tee /etc/systemd/system/paper-relay.service >/dev/null <<'UNIT'
[Unit]
Description=Paper Book MCP relay
After=network.target

[Service]
User=paper-relay
StateDirectory=paper-relay
StateDirectoryMode=0700
WorkingDirectory=/var/lib/paper-relay
EnvironmentFile=-/etc/paper-relay.env
Environment=HOST=127.0.0.1 PORT=8789 PAPER_DATA_FILE=/var/lib/paper-relay/books.json
ExecStart=/usr/bin/node /opt/paper-relay/relay.mjs
Restart=on-failure
RestartSec=5
UMask=0077
NoNewPrivileges=true
PrivateTmp=true
ProtectSystem=strict
ProtectHome=true

[Install]
WantedBy=multi-user.target
UNIT
sudo systemctl daemon-reload
sudo systemctl enable --now paper-relay
curl -fsS http://127.0.0.1:8789/health
```

预期返回 `{"ok":true,"protocol":2,"catalogVersion":28,"toolRefresh":true,"devicePairing":true,"persistent":true}`。这只验证进程和持久化配置。首次配对成功后，用 `sudo test -s /var/lib/paper-relay/books.json` 确认数据已落盘。

## 3. 添加 HTTPS 站点

现有 8445 端口站点只需保留原反代，升级 Node 服务，不要覆盖现有站点。以下为新站点示例，使用预设地址时将监听端口改为 8445。将下面内容保存为 `/etc/nginx/conf.d/paper-relay.conf`，替换域名及两处证书路径。确认 Nginx 加载该目录。已有站点继续使用原配置。

```nginx
server {
    listen 8445 ssl;
    server_name paper.wordrelay.dpdns.org;
    ssl_certificate /etc/letsencrypt/live/paper.wordrelay.dpdns.org/fullchain.pem;
    ssl_certificate_key /etc/letsencrypt/live/paper.wordrelay.dpdns.org/privkey.pem;
    access_log off;
    error_log /dev/null;
    client_max_body_size 1m;

    location / {
        proxy_pass http://127.0.0.1:8789;
        proxy_http_version 1.1;
        proxy_set_header Host $host;
        proxy_set_header Authorization $http_authorization;
        proxy_read_timeout 60s;
        proxy_cache off;
        proxy_buffering off;
    }
}
```

```bash
sudo nginx -t && sudo systemctl reload nginx
curl -fsS https://paper.wordrelay.dpdns.org:8445/health
```

从外网再检查一次，返回值应与本机一致。此站点关闭错误日志以免记录令牌，排错时先查服务状态和本机健康检查。

## 4. 手机配对和验收

1. 首页更多 → 连接 AI → 复制 MCP 地址。配对后再次打开应用会自动恢复，设备重启后仍需打开应用，划掉应用停止后台服务。
2. 打开 Book 权限，选择或新建一个 Book。默认私密，可设只读、每次编辑前询问、完全编辑。逐次审批时请保持 Paper 在前台。按工具参数表传入 book，启用工作区管理时同时传入当前 workspace_id。
3. 点「复制 MCP 地址」，粘贴到 Agent。保持手机连接，让 Agent 调用 `list_books`，确认只返回授权库。草稿、回收站和其他库不可见。
4. 在逐次确认模式下，让 Agent 创建题为「连接测试」、正文为「第一行」和「第二行」两行的讲义。第一次拒绝并确认没有新增文档，第二次用新操作编号允许写入。检查 PDF 和 Markdown，再用 `read_text` 读回核对换行。
5. 改为私密后重新调用 list_books，确认目标 Book 消失。授权其他 Book 时原 MCP 地址仍有效。解除配对后旧地址应返回 404。

## 5. 排错与维护

| 现象 | 检查或处理 |
| --- | --- |
| 本机健康检查失败 | 运行 `sudo systemctl status paper-relay` 和 `sudo journalctl -u paper-relay -n 50`，检查 Node 路径、端口占用、数据目录权限 |
| 外网 502 或证书错误 | 核对 DNS、证书链、8445 放行和反代端口。手机已预设上述 HTTPS 地址，客户端不跟随重定向 |
| 403 | 配对失败先核对中继是否已升级。浏览器发送 Origin 时，在环境文件中设置 `ALLOWED_ORIGINS=https://agent.example.com`，多个可信来源用逗号分隔，重启服务 |
| MCP 地址在浏览器显示 405 | MCP 使用 POST。请用支持 Streamable HTTP 的客户端连接，浏览器检查用 /health |
| offline 或操作超时 | 恢复手机连接。中继约 25 秒返回等待结果，手机确认限时 90 秒。先用 get_operation_result 查询 request_id，结果未知时先读回文档 |
| revision conflict | 重新读取文档和版本，核对内容后再修改 |

恢复旧数据库可能重新启用已撤销的配对。升级流程见上方“现有服务器升级与回退”。

## 6. Agent 写入约定

list_books 后用 create_document 写入 book、title、content 和唯一 operation_id。每段最多 32768 UTF-8 字节。长文用 write_chunk 从 index 0 连续发送，再用 finish_document 指定 count。最多 256 段、512 KiB、10000 行，先达到的限制生效。断开后先用 upload_status 核对进度。read_text 分页读回，append_text 和 update_block 要求 expected_revision。每次写入使用独立 UUID，原样重试沿用相同 UUID。超时用 get_operation_result 查询 request_id。手机确认限时 90 秒。
