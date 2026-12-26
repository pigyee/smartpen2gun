# smartpen2gun

![screenshot-202612261340.png](http://pics.nqh.qzz.io/images/2026/12/4813ac94dc002da5691cd50342514841.png)

**smartpen2gun** 是一个把**词典笔(SmartPen)变成 3D 枪械模拟器**的安卓应用。整个项目用 Kotlin + OpenGL ES 2.0 从零实现,不依赖 AndroidX、不引入任何原生库(.so),所有 3D 模型、贴图与音效均由**程序化生成(Procedural Generation)**产出,APK 体积极小,老旧设备也能流畅运行。

### ✨ 功能特性
- 🔫 **六种武器**:M1911、蟒蛇 .357(Python .357)、MP5、AK-47、M870、AWM,每种武器拥有独立弹量与专属换弹动画
- 💥 **拟真射击反馈**:枪声、后坐力震动、抛壳、枪口火光、换弹动画一应俱全
- 🖐 **拖拽旋转**:手指拖动即可绕 Y 轴旋转枪械模型,并实时显示当前角度
- 🔦 **手电联动**:手电筒随射击同步明灭(需相机权限)
- 📳 **摇一摇开火**:可选的体感触发方式
- 🧩 **零外部资源**:模型、贴图、音效全部程序化生成,无需任何美术素材

### 🛠 技术亮点
- 纯 **Kotlin**(约 85.7%)+ **Python**(资源生成脚本,约 14.3%)
- **OpenGL ES 2.0** 渲染:无 AndroidX、无 Native Library、零第三方依赖
- 最低支持 **Android 7.0**(32 位 armeabi-v7a)
- 构建环境:JDK 17+ 与 Android SDK 34,`./gradlew :app:assembleRelease` 一键打包

## 操作

| 操作 | 效果 |
|---|---|
| 点一下画面 | 开一枪 |
| 横向拖动画面 | 枪绕竖直 Y 轴旋转，枪口朝向跟着变（底部显示实时角度） |
| 按住「开火」 | 按该枪射速连发 |
| 「换弹」/ 打空自动换弹 | 换弹动画：拔弹匣→插新弹匣→上膛（左轮甩弹巢、霰弹枪逐发装填、栓动枪开栓） |
| ◀ ▶ | 切换武器（6 把：M1911、Python .357、MP5、AK-47、M870、AWM），各自的弹药数独立保留 |
| 「闪光灯」开关 | 开枪时 LED 闪一下（需要相机权限） |
| 「甩动开火」开关 | 甩一下就开火（默认关） |

## 构建

```bash
./gradlew :app:assembleDebug          # app/build/outputs/apk/debug/app-debug.apk
./gradlew :app:assembleRelease        # 用 debug 签名，可直接安装；要上商店请换成自己的签名
```

需要 JDK 17+ 和 Android SDK 34。SDK 路径写在本目录的 `local.properties`（`sdk.dir=...`，这个文件不入库）；
如果系统的 `java` 没有 javac，给命令加上 `JAVA_HOME`，例如
`JAVA_HOME=~/.jdks/jbr-21.0.13.1 ./gradlew :app:assembleRelease`。

构建出的 APK 同时复制一份到 `dist/`（安装包不入库，克隆后请自行构建）。

## 安装 / 调试

```bash
adb install -r dist/smartpen2gun-v1.0-release.apk
adb logcat -s smartpen2gun-torch smartpen2gun-renderer smartpen2gun-main smartpen2gun-crash   # 闪光灯 / 渲染 / 崩溃日志
adb shell am start -n com.pig810.smartpen2gun/.MainActivity --ei weapon 3  # 直接进入第 n 把枪（0..5）
```

没连 adb 时：未捕获的崩溃和渲染错误会写到
`/sdcard/Android/data/com.pig810.smartpen2gun/files/crash-*.txt`，渲染出错也会直接弹窗显示原因。

## 验证手段（不需要模拟器）

```bash
./gradlew :app:testDebugUnitTest     # 状态机测试 + 用软光栅把 6 把枪画成 PNG（app/build/reports/models/）
python3 tools/check_shaders.py       # 在电脑上用 EGL/GLES2 真实编译、链接并执行 4 个着色器程序
python3 tools/gen_audio.py           # 重新合成音效（需要 numpy）
```
