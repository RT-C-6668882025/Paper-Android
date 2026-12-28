# 纸页 Paper Android

[下载单个 APK](https://github.com/RT-C-6668882025/Paper-Android/releases/latest) · [Actions](https://github.com/RT-C-6668882025/Paper-Android/actions)

Android 10+。授权工作区或打开单份 PDF。云盘必须在 Android 文件选择器中公开目录，单文件来源使用「打开 PDF」。不上传整个工作区。切换目录不会移动文件。

## 编辑

参阅[界面设计](DESIGN.md)。点页码跳页。点「选择」查看可修改的原文，单击纸页文字或图片即可调整，拖右下角缩放。点空白收起工具，双击缩放。修改后另存。0.3 新增的文字和图片可在「图层」重开调整，重新编辑的对象移至最上层。笔迹可按次删除。标准 PDF 阅读器按位图显示这些新增内容，清洗 PDF 的第三方软件可能移除私有元数据。原文受字体编码和内容流限制，建议保持相近字数，扫描件无 OCR。不要用遮盖或删除操作脱敏。大文件可能占用较多内存，及时另存。

## MCP

阅读页右上角 MCP → 仅本机 → 复制令牌。同设备客户端选择 Streamable HTTP，地址 http://127.0.0.1:18647/mcp ，授权头 Authorization: Bearer 加空格和临时令牌。只支持使用 JSON POST 和 Content-Length 的本地客户端。远端客户端不能直接连接这个地址。

远程端需要自托管[网关](gateway/README.md)，没有内置公网账号。发起修改须在手机确认。翻页、应用修改、退出文档或 15 分钟后停止共享。切到后台不会立即断开，可点「共享中」主动停止。不要向不受信任的客户端共享。

|工具|用途|
|---|---|
|read_page、preview_page|读取当前页文本片段、图层、版本或 JPEG|
|replace_text|提出修改原始文字片段|
|add_text、add_image|添加可调整的图文层|
|edit_layer、delete_layer|修改文字或图片位置与比例，删除任意纸页层|
|change_status|在授权保持期间查看 pending、rejected 等状态|

先 read_page 再使用返回的 revision。索引从零开始，坐标按页面宽高比例从左上起算。操作被接受后重新授权并读取新版本。单用户模式，一次一项请求。未在 Muse 客户端完成端到端联调。

## 构建和测试

在 Linux 使用 JDK 21、zip、unzip、curl，运行 bash ci/build.sh 生成未签名验证包。正式发布要求同一版本的离线签名 APK、签名证书校验、负载逐项比对、Android 13 启动与读写测试、MCP 和网关测试。版本升级时同步更新制品路径、版本号与校验摘要。开发者可用自己的 local.p12 和密码文件 pw 运行 bash src/build.sh，禁止上传签名材料。

使用 [PDFBox-Android 2.0.27.0](https://github.com/TomRoush/PdfBox-Android)，Apache License 2.0，许可文本随包分发。
