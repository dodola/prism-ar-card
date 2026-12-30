# 棱镜 AR · Prism AR Card

用安卓手机对准一张卡片，在取景画面里展开半透明屏幕。5.0 支持 ARCore 与 OpenCV 协同定位，能录入普通卡片的正反面，也兼容原来的 80 毫米双码卡。应用只申请相机权限。

**[下载棱镜 AR 5.0 APK](https://github.com/dodola/prism-ar-card/releases/download/v5.0/Prism-5.0.apk)**　·　[版本说明与校验文件](https://github.com/dodola/prism-ar-card/releases/tag/v5.0)　·　[安卓源码](work/android/app/src/main)　·　[构建方法](#从源码构建)　·　[离线插件示例](plugins/README.md)

适用于 Android 8.0 及以上版本。安装包内置两张 M5Stack 演示卡面，源码仓库不包含这两张参考图。下方的双码演示截图来自 2.0。

[下载完整项目 ZIP](https://github.com/dodola/prism-ar-card/archive/refs/heads/main.zip)　·　[下载 Android 2.0 APK](https://github.com/dodola/prism-ar-card/raw/refs/heads/main/outputs/Prism-2.0.apk)　·　[卡片 STL](outputs/Prism-Card-80mm.stl)　·　[打印稿 PDF](outputs/Prism-Card-Labels-40x30.pdf)　·　[打印稿 PNG](outputs/Prism-Card-Labels-40x30.png)

![安卓模拟器中的时钟模式](outputs/Card-Clock.png)

## 5.0 双引擎取景

点左上角的引擎按钮选择跟踪方式。照片录入和静态预览不需要 AR 服务。

- **自动融合** 会检查手机上的 [Google Play AR 服务](https://play.google.com/store/apps/details?id=com.google.ar.core)。首次在兼容设备上使用时，选择「自动融合」启用两个引擎。没有服务、设备不支持、没有合格的 AR 图像或会话启动失败时，应用使用 OpenCV。支持安装或更新时，可在引擎设置中主动操作。
- **仅 OpenCV** 直接使用 Camera2。可用同一张卡在相同距离、角度和光线下对比两种方式。没有 Google Play 的手机也能使用此模式。
- 打开相机后先让整张卡清晰入镜。点引擎按钮可查看 ARCore 已载入的卡面数。ARCore 跳过的图案仍会交给 OpenCV 尝试识别。双码由 OpenCV 处理。

| 左上角显示 | 当前状态 |
| --- | --- |
| 双引擎 | 两个引擎已就绪，正在寻找卡面 |
| 视觉 | 双引擎运行中，当前采用 OpenCV 的结果 |
| 融合 | 两路定位同一卡面，投影一致，合并计算位置 |
| ARCore | 当前采用 ARCore 的实时定位 |
| OpenCV | 单独使用 OpenCV 取景 |

两个引擎共享一条相机流。同一帧的灰度图和空间投影同时送入分析队列。ARCore 使用相机内参和当前可见卡面的姿态，将四个角和延伸屏投回原始图像。只有 [FULL_TRACKING](https://developers.google.com/ar/develop/java/augmented-images/guide) 的卡面参与融合。首次只由 ARCore 识别时要连续两帧确认。两路冲突时优先使用视觉测量，已确认的稳定空间定位可以过滤一次明显跳变。切换定位来源时重置运动预测。相机报出重复或异常的时间戳时，按收帧时间推进，避免丢失后残留投影。

卡面和绑定保存在设备本地。融合模式使用 Google 提供的 Google Play AR 服务，该服务的数据收集和处理受 [Google 隐私政策](https://policies.google.com/privacy) 约束。应用未使用云锚点或地理空间定位。详见 [Google 的 ARCore 说明](https://developers.google.com/ar/develop/privacy-requirements)。

## 自定义卡片

1. 在「卡片库」中拍照或导入图片。已裁好的原图默认整张使用。照片带桌面背景时，可选「使用检测到的边框」或拖动四角贴合卡边。给每一面选择时钟、秒表、扫描、倒计时、计数器、便签或已安装的插件。
2. 预览或锁定卡面后点「调节」。拖动、双指缩放或拉动角点调整显示区域，切换屏幕材质和闪卡效果。设置按卡面保存。
3. 轻点虚拟按钮，或开启「隔空」，让食指对准按钮并停留。长按「隔空」可设置 0.30、0.45、0.65 或 0.90 秒。
4. 在「插件」中点「导入 / 更新」，选择一个本地 JSON 文件。同一编号的更高版本可更新功能并保留同名变量的值。示例和格式见[插件说明](plugins/README.md)。

### 给 ARCore 提供实物尺寸

在「卡片库」中选中已保存的卡面，点「图宽 · 自动」，填入录入图案从左到右的实际宽度，单位为毫米。正反面可分开填写。只录入了一个标志时量标志本身。尺寸准确时可以[缩短初次定位所需时间](https://developers.google.com/ar/reference/java/com/google/ar/core/AugmentedImageDatabase)。不确定就留空或点「自动估算」。这个参数不改变虚拟屏幕尺寸。

### 透明包装怎么录入

把盒子正对镜头，只框住同一平面上的印刷图案，尽量让标志和文字铺满选区。避开透明盒盖、内部物件、反光和桌面。闪卡覆盖录入的四角范围，时钟默认从选区右边展开。「调节」只会改变虚拟屏幕的位置。

OpenCV 会按区域核对亮度变化与边缘方向，避免把局部相似的背景当成完整卡面。定位有多个近似解时会参考前一帧的倾角。图案暂时无法确认时投影会淡出，这时无法触发按钮。

### 取景性能

预览和 OpenCV 识别分开运行。识别忙时只保留最新的待处理图像。跟踪优先匹配原始卡面，遇到倾斜、反光和运动模糊时，再尝试局部对比度校正、位置搜索和模糊补偿。图案过于单一、长时间被遮挡或严重失焦时仍可能丢失。

长按右上角的 ⓘ 可开启或关闭实时取景性能数据。数值以毫秒为单位，左边是中位数，右边是第 95 百分位数。

| 指标 | 含义 |
| --- | --- |
| 预览 | 应用收到相机帧到绘制画面的时间，不含曝光、相机内部处理和屏幕刷新 |
| 跟踪 | OpenCV 识别、跟踪和融合耗时，不含 ARCore 内部处理 |
| 位置帧差 | 锁定时，画面和定位结果对应的拍摄时间相差多少，预测补偿前计算 |

## 试用 2.0 双码版

1. 在 Android 8.0 及以上的手机安装 APK。打开「棱镜 AR」即可查看内置样机。
2. 下载并解压完整项目，在电脑浏览器打开 [outputs/Scan-Card.html](outputs/Scan-Card.html)。页面能切换全屏和调整图案大小。
3. 手机横屏，点「开启相机」，让两枚方码同时入镜。把卡片放在画面左侧，给右侧的虚拟屏留出空间。
4. 左右滑动切换模式，点一下隐藏或恢复按钮，长按查看原图。

| 秒表 | 轮廓扫描 |
| --- | --- |
| ![秒表模式](outputs/Card-Timer.png) | ![齿轮的轮廓扫描](outputs/Card-Scan.png) |
| 锁定双码后进入秒表即可计时。先暂停再归零可停在零点。 | 把物体放在卡片右侧，查看亮度变化和图像边缘。点阵不提供深度测量。 |

## 制作卡片

解压后打开 [outputs/Card-Guide.html](outputs/Card-Guide.html) 可离线查看图文步骤。保留同目录中的图片和打印文件。

| 卡片装配渲染图 | 40 × 30 mm 标签纸排版 |
| --- | --- |
| ![箭头朝上，右侧两个方槽贴码](outputs/Card-Assembly.png) | ![同一张纸上的 02 和 03 裁切稿](outputs/Prism-Card-Labels-40x30.png) |

- **打印卡片**　按毫米导入 STL，原尺寸为 80 × 39.42 × 2 mm。背面朝下、浅槽朝上。建议用深色哑光 PLA，层高 0.2 mm，无需支撑。
- **打印标签**　用 40 × 30 mm 白色哑光标签纸按 100% 打印 PDF，关闭页面适配和镜像。标签软件只收图片时，将整张 PNG 设为 40 × 30 mm。
- **裁切与贴码**　沿虚线裁下两张 17.39 mm 方贴，四周各保留约 1.74 mm 白边。卡片箭头朝上，左边的 02 贴右上槽，右边的 03 贴右下槽。保持印刷方向，两码中心距 60.29 mm。
- **取景**　拿住左侧空白区，先从约 25 cm 处尝试。识别不稳时，检查对焦、反光、白边和贴码方向。

## 从源码构建

### 安卓应用

Windows 构建环境使用 Python 3.10+、JDK 21、Android SDK Platform 35、Build Tools 35.0.0、NDK 27.2.12479018 和 SDK 中的 CMake 3.22.1。配置 `JAVA_HOME` 与 `ANDROID_HOME`，在仓库根目录运行以下命令。

```powershell
python work/android/build.py
```

首次构建会下载并校验 OpenCV 4.13.0、ARCore Android SDK 1.58.0、AndroidX Annotation 1.3.0 和两个手势识别模型。项目采用 [AR Optional](https://developers.google.com/ar/develop/java/enable-arcore)，更新 ARCore SDK 时须同步构建脚本和清单中的服务版本。仓库不含本地 M5Stack 卡面照片，缺少这些图片时预览会回到经典双码。可在「卡片库」自行录入图案，或在本地构建前将有权使用的正反面图片放到 `work/android/app/src/main/assets/`，分别命名为 `m5-front.webp` 和 `m5-back.webp`。

APK 输出到 `work/android/build/Prism.apk`。首次构建会在本地 build 目录生成测试签名。自行生成的签名无法直接覆盖本仓库提供的 APK。可通过环境变量 `PRISM_KEYSTORE` 和 `PRISM_SIGN_PASS` 指定自己的密钥库与密码。请保管好签名文件和密码。

[安卓源码](work/android/app/src/main) 包含 ARCore 和 Camera2 两种取景路径、定位融合、双码姿态估计和屏幕绘制。跟踪器使用 24 和 104 作为黑框边长与中心距的相对单位。新卡的两项尺寸按相同比例缩放，因此原来 138 mm 的双码版也能使用。锁定双码后，逐帧在上次测量的两块区域内验证 ID。局部搜索失败后回到整帧搜索。

### 生成卡片和标签

在独立 Python 环境中安装依赖，并将 Poppler 的 `pdftoppm` 加入 PATH。以下命令会更新 `outputs/` 中的模型、标签和试扫页。

```powershell
python -m pip install numpy opencv-contrib-python pillow reportlab pypdf trimesh manifold3d scipy
python work/card.py
python work/card_labels.py
python work/card_target.py
```

两张演示场景已经随安卓项目提供。修改卡片后，可在生成上述材料后用 Blender 4.5 重新渲染，再构建 APK。

```powershell
blender -b --factory-startup -P work/render_card.py
blender -b --factory-startup -P work/render_gear.py
```

### 验证

用 JDK 验证隔空停留、位置预测、双引擎交接、空间投影、卡面切换和超时失效。

```powershell
$javaDir = "work/android/app/src/main/java/studio/luma/prism"
javac -encoding UTF-8 -d work/android/build/tests "$javaDir/Dwell.java" "$javaDir/PoseTimeline.java" "$javaDir/HybridTracker.java" "$javaDir/ArProjection.java" "$javaDir/FrameClock.java" tests/TestFrameClock.java tests/TestDwell4.java tests/TestPoseTimeline.java tests/TestHybridTracker.java tests/TestArProjection.java
java -cp work/android/build/tests studio.luma.prism.TestDwell4
java -cp work/android/build/tests studio.luma.prism.TestPoseTimeline
java -cp work/android/build/tests studio.luma.prism.TestHybridTracker
java -cp work/android/build/tests studio.luma.prism.TestArProjection
java -cp work/android/build/tests studio.luma.prism.TestFrameClock
```

要验证经典双码，先生成打印材料，再用 Visual Studio 2022 C++ 工具和 CMake 构建桌面版跟踪库。网页测试另需安装 Chrome 和 Playwright。

```powershell
cmake -S work/android/app/src/main/cpp -B work/native -G "Visual Studio 17 2022" -A x64
cmake --build work/native --config Release
python work/card_verify_pose.py
python work/card_motion.py
python -m pip install playwright
python work/card_webtest.py
```

测试覆盖 90 组静态姿态、210 帧合成运动、贴码方向和四种试扫窗口尺寸。界面截图来自安卓模拟器。实物识别效果还受标签打印、光线、镜头和对焦影响。

## 第三方素材

项目包含 AprilTag 3.4.5、Rajdhani、Share Tech Mono 和 Natural Earth 陆地图形数据。来源和许可见 [Card-Notices.txt](outputs/Card-Notices.txt)。

普通卡片识别使用 OpenCV。隔空操作另外使用 OpenCV Zoo 的手部模型。参见[组件来源](work/android/app/src/main/assets/OpenCV-Models.txt)和[许可文本](work/android/app/src/main/assets/OpenCV-License.txt)。
