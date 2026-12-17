# 轻拾 0.1.0 · 个人试用版
[下载签名 APK](https://github.com/shen114514/Qingshi/releases/tag/v0.1.0) · [模拟器测试记录](TEST.md)

轻拾在手机上查找分散在多个相册的作业、试卷和课堂照片。支持离线中文识别、相似图片筛选、重复文件校验和 PDF 归档。照片由用户审核，再交给系统回收站处理。

![文件整理、学习分类和试卷预览](docs/Preview.png)

适用 Android 11 及以上，包名 cn.qingshi.local，目标 API 34。安装前可核对 SHA-256
`6CCE3CD1C704144C15B9D6D8BBF34491D3A3B4AA7369C8D6DDDACB62595EC58E`

## 第一次使用
1. 将 APK 传到手机，在系统文件管理器中点开安装。若系统询问安装来源，请只授权可信来源，完成后可关闭该权限。
2. 首页打开中文文字识别，选择开始扫描。Android 14 可先仅授权一批学习照片和普通照片进行对照。想覆盖多个相册时再扩大授权。视频可单独打开。首次扫描请保持前台，取消后重新扫描可复用已完成的记录。
3. 进入「学习」，先看文字命中，再看仅图像线索。点学期选择起止日期，按拍摄日期筛选，缺失时回退到修改时间。筛选也可输入课程、路径、文件名、年月（如 2026.06）。使用普通筛选会重置学期区间。
4. 点图预览、修改分类或保护。长按缩略图多选，跨页面保留选择。未识别到的照片可从「文件 → 全部照片」手动归类。相似、模糊与聊天来源均属初筛，多张照片可能只有笔记或答案不同，务必核对。
5. 归档按勾选顺序导出，最多 60 张。原图 ZIP 保留原文件及其元数据，压缩 ZIP 与 PDF 会缩小大图。请在本地目录保存，打开成品核对可读性。导出不会删除原图，也不会清空选择。系统文件选择器若选云盘，文件由该提供商处理。
6. 「审核已选」先集中查看全部已选项目，最多 200 项。再次点击并确认后才会调用系统回收站。移入后仍占空间，保留期限和恢复入口由手机系统决定。勿依赖回收站作为备份。系统收藏、识别出的敏感内容和手动保护项会拦截选择。保护与文件版本关联，编辑或迁移文件后需重新核对。
7. 「文件 → 分析文件夹」使用系统目录授权，仅统计和比对，进入系统文件管理器后自行处理。此入口不做学习照片识别。聊天来源依据公开路径推测，无法读取微信、QQ 私有数据。清空扫描索引不影响原图。

## 方案和边界
原生 Java 界面、MediaStore、SQLite、图像特征和离线中文 OCR。初筛用亮度、色彩、笔画边缘等，候选和截图再提取文字，按关键词分类。学习类别没有经过专用训练。手写、倾斜、低照度及纯公式可能漏检，不能识别所有人物、二维码和敏感材料。关闭 OCR 会关闭敏感文字识别。完全重复须同大小且完整 SHA-256 相同。相似项用差值哈希，可能错分。
没有广告、联网权限、账号系统、后台定时清理或直接永久删除入口。没有应用内恢复、自动裁边、透视校正、跨应用缓存清理、按课表结课提醒或滑卡。受限授权、系统厂商差异和大图库性能需实机验证。

## 构建
Windows，JDK 17、Android SDK Platform 34、Build Tools 34.0.0、Python 3.10+。设置 ANDROID_HOME 或使用用户目录下的 Android。解压后在含 build_local.py 的目录运行 `python build_local.py`。此路径已实测，输出 build-local/Qingshi.apk。首次运行会在上一级 private-signing 生成独立私钥和密码文件，可用 QS_KEYS 指定专用私密目录。请妥善保管，勿分享。自行新签的 APK 无法覆盖不同签名的已安装版本。
也可用 Android Studio 打开工程，Gradle 8.4、AGP 8.3.2，Windows 执行 `gradlew.bat :app:assembleDebug`，首次需要下载依赖。此次未单独验证 Gradle 同步。
## 依赖
- [Tesseract4Android 4.8.0](https://github.com/adaptech-cz/Tesseract4Android/tree/4.8.0) 通过 JitPack 获取，app/libs/tess.aar，Apache-2.0。SHA-256 5BCFF63C12BAF46BFAD9776292C93DF62421CEC3FE52EB62F03202F49BDA8C34。原生依赖含 Leptonica、JPEG、PNG 等，公开分发前需复核各自许可和通知。
- [tessdata_fast 简体中文](https://github.com/tesseract-ocr/tessdata_fast/blob/main/chi_sim.traineddata) 通过 jsDelivr 获取，Apache-2.0。SHA-256 A5FCB6F0DB1E1D6D8522F39DB4E848F05984669172E584E8D76B6B3141E1F730。许可正文在 app/src/main/assets/LICENSE.txt。

