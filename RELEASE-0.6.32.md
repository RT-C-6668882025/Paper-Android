## Paper 0.6.32 · PDF 自动保存与继续阅读

适用于 Android 10 及以上 ARM64 手机和平板。应用版本号 42。

- 阅读时点「编辑 PDF」。修改文字、图片或画笔内容后点「完成」，原版替换点「确认」。看到「已存本机」即可退出。重新打开同一工作区、同一来源和版本的文件会恢复编辑稿与页码。
- 「查看原件」可对照原图或识别文字。「导出 PDF」生成独立副本，原件不变。未确认的操作和撤销历史不跨进程保存。**本机编辑稿不随工作区备份迁移，卸载、清除数据或换机前请先导出。**
- AI 识别可仅共享一次选区或整页，无须授予知识库权限。预览后复制识别指令，发送给支持 MCP 图片的可信客户端。收到结果后可直接复制或校对。
- 修复同名知识库重建、重复建库入口、附件操作中断、PDF 导出后意外跳回阅读页和 AI 重连工具刷新问题。

## 安装与部署

0.6.28 起使用相同正式证书，可覆盖安装。0.6.27 及更早版本请先[备份并迁移](https://github.com/RT-C-6668882025/Paper-Android/blob/v0.6.28/RELEASE-0.6.28.md)。已安装同一 0.6.32 候选包且摘要相同的用户无需重装。

手机安装 APK。服务器管理员按 [MCP 部署说明](https://github.com/RT-C-6668882025/Paper-Android/blob/v0.6.32/book-relay/README.md) 升级中继至工具目录 28。分别下载对应的 .sha256 文件并运行 `sha256sum -c 文件名.sha256`。

APK SHA-256 为 `f1eb7eb80e4333c163becb81998e0846a0b8f6d25edfabdd7130ad08cf9a701a`。

[Android 10、13、16 回归](https://github.com/RT-C-6668882025/Paper-Android/actions/runs/53142024732) · [手机和平板恢复测试](https://github.com/RT-C-6668882025/Paper-Android/actions/runs/53138815519) · [ARM64 构建](https://github.com/RT-C-6668882025/Paper-Android/actions/runs/53142024715)
