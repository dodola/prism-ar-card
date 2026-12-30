# 棱镜 AR · Prism AR Card

用安卓手机对准一张卡片，在取景画面里展开半透明屏幕。4.0 支持录入普通卡片的正反面，也兼容原来的 80 毫米双码卡。应用只申请相机权限，图像在手机上处理。

**4.0 提供[安卓源码](work/android/app/src/main)、[构建方法](#从源码构建)和[离线插件示例](plugins/README.md)。** 下方 APK 和双码演示截图对应 2.0。

[下载完整项目 ZIP](https://github.com/dodola/prism-ar-card/archive/refs/heads/main.zip)　·　[下载 Android 2.0 APK](https://github.com/dodola/prism-ar-card/raw/refs/heads/main/outputs/Prism-2.0.apk)　·　[卡片 STL](outputs/Prism-Card-80mm.stl)　·　[打印稿 PDF](outputs/Prism-Card-Labels-40x30.pdf)　·　[打印稿 PNG](outputs/Prism-Card-Labels-40x30.png)

![安卓模拟器中的时钟模式](outputs/Card-Clock.png)

## 4.0 自定义卡片

1. 在「卡片库」中拍照或导入图片，拖动四个角点贴合边缘。给每一面选择时钟、秒表、扫描、倒计时、计数器、便签或已安装的插件。
2. 预览或锁定卡面后点「调节」。拖动、双指缩放或拉动角点调整显示区域，切换屏幕材质和闪卡效果。设置按卡面保存。
3. 轻点虚拟按钮，或开启「隔空」，让食指对准按钮并停留。长按「隔空」可设置 0.30、0.45、0.65 或 0.90 秒。
4. 在「插件」中点「导入 / 更新」，选择一个本地 JSON 文件。同一编号的更高版本可更新功能并保留同名变量的值。示例和格式见[插件说明](plugins/README.md)。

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

首次构建会下载并校验 OpenCV 4.13.0 和两个手势识别模型。仓库不含本地 M5Stack 卡面照片，缺少这些图片时预览会回到经典双码。可在「卡片库」自行录入图案，或在本地构建前将有权使用的正反面图片放到 `work/android/app/src/main/assets/`，分别命名为 `m5-front.webp` 和 `m5-back.webp`。

APK 输出到 `work/android/build/Prism.apk`。首次构建会在本地 build 目录生成测试签名。自行生成的签名无法直接覆盖本仓库提供的 APK。可通过环境变量 `PRISM_KEYSTORE` 和 `PRISM_SIGN_PASS` 指定自己的密钥库与密码。请保管好签名文件和密码。

[安卓源码](work/android/app/src/main) 包含 Camera2 取景、双码姿态估计和屏幕绘制。跟踪器使用 24 和 104 作为黑框边长与中心距的相对单位。新卡的两项尺寸按相同比例缩放，因此原来 138 mm 的双码版也能使用。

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

用 JDK 验证四档隔空停留时长、持续按住、切换目标和移开后再次触发。

```powershell
javac -encoding UTF-8 -d work/android/build/tests work/android/app/src/main/java/studio/luma/prism/Dwell.java tests/TestDwell4.java
java -cp work/android/build/tests studio.luma.prism.TestDwell4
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

4.0 的普通卡片和手势跟踪使用 OpenCV 与 OpenCV Zoo 的模型。参见[组件来源](work/android/app/src/main/assets/OpenCV-Models.txt)和[许可文本](work/android/app/src/main/assets/OpenCV-License.txt)。
