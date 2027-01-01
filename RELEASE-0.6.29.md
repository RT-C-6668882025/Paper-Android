# Paper 0.6.29 · 连接 AI 修复

**从 0.6.28 正式版直接覆盖安装，无需卸载、清空数据或解除配对。** 0.6.27 及更早版本使用不同证书，请先按[迁移说明](https://github.com/RT-C-6668882025/Paper-Android/blob/v0.6.28/RELEASE-0.6.28.md)备份和验证恢复。

## 获取地址

1. 首页 → 更多 → 连接 AI → 复制 MCP 地址。首次获取需要联网。若获取时切换了应用，请回到 Paper 再点一次复制。
2. 把地址粘贴到可信的 AI 客户端，在 Paper 内按需授权知识库。已配对设备沿用原地址。

## 中继兼容

- 首次配对和工具刷新遇到 HTTP 400，自动去掉三个临时识别工具重试一次。工具目录 27 可以继续提供基础功能。外部 AI 图片识别需要目录 28。
- 连接错误会提示重试，区分超时、权限、服务容量和工具兼容问题。请勿公开包含令牌的 MCP 地址。
- [部署与排查](https://github.com/RT-C-6668882025/Paper-Android/blob/v0.6.29/book-relay/README.md)

Android 10 及以上 ARM64，版本代码 39。APK SHA-256 为 `1629fd57b128df9ec0012dd1d34fa9b99b7c2ef328809b43d5d3e2c4a9a4a9e7`。

[Android #116](https://github.com/RT-C-6668882025/Paper-Android/actions/runs/53081829633) · [ARM64 #37](https://github.com/RT-C-6668882025/Paper-Android/actions/runs/53081829581)

新旧中继兼容性使用本地服务验证，线上中继和真机剪贴板仍需实测。
