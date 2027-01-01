# 纸页 Paper Android

Paper 是面向 Android 的资料阅读与编辑客户端。你可以阅读 PDF、批注和校对内容，通过 MCP 授权外部 AI 访问指定资料。

开发重点是改善资料操作与 MCP 连接体验，逐步让云盘等第三方平台承载知识库。当前版本仍保留本地知识库和已有数据结构。

## 0.6.29 正式版 · 连接 AI 修复

**[下载 ARM64 安装包](https://github.com/RT-C-6668882025/Paper-Android/releases/download/v0.6.29/Paper-0.6.29-arm64.apk)** · [发布说明与校验文件](https://github.com/RT-C-6668882025/Paper-Android/releases/tag/v0.6.29) · [全部版本](https://github.com/RT-C-6668882025/Paper-Android/releases)

适用于 Android 10 及以上的 ARM64 手机和平板。

| 当前安装版本 | 升级方式 |
| --- | --- |
| 0.6.28 正式版 | 直接覆盖安装，保留应用数据和已有配对。 |
| 0.6.27 及更早版本 | 签名已变更。先把各工作区备份到应用外部并验证恢复。卸载会删除本地数据，请先阅读[迁移说明](https://github.com/RT-C-6668882025/Paper-Android/blob/v0.6.28/RELEASE-0.6.28.md)。 |

## 连接 AI

1. 在首页选择「更多 → 连接 AI → 复制 MCP 地址」。首次点击会联网获取并复制专属地址。
2. 将地址粘贴到可信的 AI 客户端。地址中包含访问令牌，请勿公开。
3. 在 Paper 的「知识库权限」里选择允许访问的知识库和权限。默认所有知识库私密。

工具目录 27 的中继可以继续提供基础功能。外部 AI 图片识别需要目录 28 和支持 MCP 图片的客户端。详见[中继部署与故障排查](https://github.com/RT-C-6668882025/Paper-Android/blob/v0.6.29/book-relay/README.md)。

## 开发与文档

[正式版源码](https://github.com/RT-C-6668882025/Paper-Android/tree/v0.6.29) · [开发分支](https://github.com/RT-C-6668882025/Paper-Android/tree/paper/fullscreen-063) · [开发原则与验收](DEVELOPMENT.md#产品与交互开发原则) · [设计规范](https://github.com/RT-C-6668882025/Paper-Android/blob/paper/fullscreen-063/DESIGN.md) · [实施进度](https://github.com/RT-C-6668882025/Paper-Android/blob/paper/fullscreen-063/PROGRESS.md) · [自动构建](https://github.com/RT-C-6668882025/Paper-Android/actions)

下一轮计划优化首页建库、删除后同名重建、页面保存和添加附件。这些调整尚未包含在 0.6.29 中。

构建正式版对应源码时，请检出 `v0.6.29`，使用 JDK 21 和 Android SDK 35，运行 `bash ci/gradle-build.sh` 生成验证包。正式安装请使用上方已签名的 APK。

[历史使用说明与开发规划](https://github.com/RT-C-6668882025/Paper-Android/blob/4eca65c02d18a39ae3730bc6949e44e04fc1924a/README.md) · [早期预览版记录](https://github.com/RT-C-6668882025/Paper-Android/blob/ba57f6e3cb83376e1d4013d619be4c59d637795f/README.md)
