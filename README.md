# 纸页 Paper Android

Paper 是面向 Android 的资料阅读与编辑客户端。你可以阅读 PDF、批注和校对内容，通过 MCP 授权外部 AI 访问指定资料。

开发重点是改善资料操作与 MCP 连接体验，逐步让云盘等第三方平台承载知识库。当前版本仍保留本地知识库和已有数据结构。

## 0.6.35 稳定版 · 内存修复

**[下载 ARM64 安装包](https://github.com/RT-C-6668882025/Paper-Android/releases/download/v0.6.35/Paper-0.6.35-arm64.apk)** · [发布说明与校验文件](https://github.com/RT-C-6668882025/Paper-Android/releases/tag/v0.6.35) · [全部版本](https://github.com/RT-C-6668882025/Paper-Android/releases)

适用于 Android 10 及以上的 ARM64 手机和平板。

**本版独立安装，不覆盖 0.6.34 或更早版本。**

新版使用独立包名 `studio.paper.workspace.stable` 和新证书，安装后显示为「Paper 稳定版」。可与旧版「纸页」及测试版并存。不会自动迁移数据、授权或配对。请先在旧版导出重要 PDF 编辑稿并备份工作区，在新版核对恢复结果后再决定是否卸载旧版。重新复制新版 MCP 地址并设置权限。

- 限制相邻页缓存，后台或内存紧张时释放缓存。文字识别时暂停预加载，保留原有识别分辨率。
- 中文字体从磁盘加载，编辑图层按设备内存限制尺寸，保存后释放临时位图。
- PDF 翻页时保留当前画面，目标页就绪后再切换。按翻页方向预加载下一页，连续翻页以最后选择为准。加载失败可以重试。
- 「连接 AI」顶部保留「复制 MCP 地址」。授权入口集中显示，修改后可直接查看状态。
- 「一键全局授权」确认后开启工作区管理和知识库管理，并允许 AI 完全编辑当前工作区已有的全部知识库，包括私密库。若授权原属其他工作区，将替换原授权。之后仍可逐项调整，新建库沿用原规则。
- 「AI 操作记录」仅在本机保留最近 100 条记录。点开查看时间、结果和可用的对象信息。有关联页面时，可从页面查看已有版本。回执未确认时请先核对结果再重试。

返回前台时自动恢复连接。点「连接 AI」查看权限、电池优化状态和上次中继响应。开启通知后可从后台返回确认编辑。

## 编辑 PDF

打开文件，点「编辑 PDF」。修改后点「完成」或「确认」，看到「已存本机」即可返回首页。重新打开同一工作区、同一来源和版本的文件会恢复编辑稿和页码。「查看原件」可对照原图，「导出 PDF」生成独立副本。

**编辑稿仅保存在本机，不包含在工作区备份中。** 换机、卸载或清除应用数据前，请先导出重要修改。未确认的编辑和撤销历史不跨进程恢复。

## 连接 AI

1. 在首页选择「更多 → 连接 AI → 复制 MCP 地址」。首次点击会联网获取并复制专属地址。
2. 将地址粘贴到可信的 AI 客户端。地址中包含访问令牌，请勿公开。
3. 仅识别图片时，在原件上框选，点「AI 识别」，核对共享预览后复制指令并发给 AI。无需开放知识库。长期访问资料时再单独设置「知识库权限」。

工具目录 27 的中继可以继续提供基础功能。外部 AI 图片识别需要目录 28 和支持 MCP 图片的客户端。详见[中继部署与故障排查](https://github.com/RT-C-6668882025/Paper-Android/blob/v0.6.35/book-relay/README.md)。

## 开发与文档

[正式版源码](https://github.com/RT-C-6668882025/Paper-Android/tree/v0.6.35) · [开发分支](https://github.com/RT-C-6668882025/Paper-Android/tree/paper/fullscreen-063) · [开发原则与验收](https://github.com/RT-C-6668882025/Paper-Android/blob/v0.6.35/DEVELOPMENT.md#产品与交互开发原则) · [设计规范](https://github.com/RT-C-6668882025/Paper-Android/blob/v0.6.35/DESIGN.md) · [实施进度](https://github.com/RT-C-6668882025/Paper-Android/blob/v0.6.35/PROGRESS.md) · [自动构建](https://github.com/RT-C-6668882025/Paper-Android/actions)

[更新说明](https://github.com/RT-C-6668882025/Paper-Android/releases/tag/v0.6.35) · [中继升级包](https://github.com/RT-C-6668882025/Paper-Android/releases/download/v0.6.32/Paper-0.6.32-relay.zip) · [APK 校验文件](https://github.com/RT-C-6668882025/Paper-Android/releases/download/v0.6.35/Paper-0.6.35-arm64.apk.sha256)

构建正式版对应源码时，请检出 `v0.6.35`，使用 JDK 21 和 Android SDK 35，运行 `bash gradlew assembleRelease` 生成验证包。正式安装请使用上方已签名的 APK。

[历史使用说明与开发规划](https://github.com/RT-C-6668882025/Paper-Android/blob/4eca65c02d18a39ae3730bc6949e44e04fc1924a/README.md) · [早期预览版记录](https://github.com/RT-C-6668882025/Paper-Android/blob/ba57f6e3cb83376e1d4013d619be4c59d637795f/README.md)
