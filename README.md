# 纸页 Paper Android 0.2

Android 10+ 单 APK 试验版。通过系统文件选择器使用本机或支持目录授权的第三方工作区，也可单独打开 PDF。没有外部编辑器依赖，不申请网络权限。

## 使用

打开 PDF → 编辑 → 修改原文、添加文字、手写圈画或插入图片。新增图文可在应用修改前定位和缩放。完成后选择另存，重新打开新文件检查结果。原文件保留。点击页码可跳页。

## 当前边界

- 原文改写限定于可解码并可用原字体回写的页面文本片段。不支持扫描图片、转曲、复杂嵌套或缺失字形。替换后不自动重排。
- 新增笔迹、文字和图片作为透明位图叠加，应用后可撤销，保存后无法单独编辑。请勿用于涂黑敏感信息。
- 文档可能占用较多缓存，修改后及时另存。尚无后台同步、OCR 和 Muse MCP。未经真机验证，使用副本测试。
- 同包名和同签名可从 0.1 更新。独立构建时请使用自己的密钥。

## 构建

Linux、JDK 21、zip、unzip、curl。工作目录根部放置 Android API 33 的 android.jar、Eclipse ECJ 3.33.0 的 ecj.jar。B 指向 Android Build Tools 34.0.0。准备自己的 local.p12 和仅当前用户可读的密码文件 pw。签名密钥与密码不可提交。

~~~sh
B="$ANDROID_HOME/build-tools/34.0.0" bash src/build.sh
~~~

依赖 [PDFBox-Android](https://github.com/TomRoush/PdfBox-Android) 2.0.27.0，Apache License 2.0。构建时校验 Maven AAR 摘要。src/LICENSE-Apache.txt 随 APK 分发。
