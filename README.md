# smartpen2gun

把安卓设备变成一把枪的横屏枪械模拟器，玩法仿 *Gun Simulator*（com.weapon.guns）：3D 枪模、枪声、振动、抛壳、枪口焰、换弹；
**拖动画面让枪绕 Y 轴旋转（改变枪口朝向）**；开枪时**手机闪光灯跟着闪**。

- 纯 Kotlin + OpenGL ES 2.0，不依赖 AndroidX，不含任何原生库 → **Android 7.0+（含 8.1）32 位 armeabi-v7a 可装**
- 所有枪模、贴图、音效都是程序生成的，没有美术资源

## 操作

| 操作 | 效果 |
|---|---|
| 点一下画面 | 开一枪 |
| 横向拖动画面 | 枪绕竖直 Y 轴旋转，枪口朝向跟着变（底部显示实时角度） |
| 按住「开火」 | 按该枪射速连发 |
| 「换弹」/ 打空自动换弹 | 换弹动画：拔弹匣→插新弹匣→上膛（左轮甩弹巢、霰弹枪逐发装填、栓动枪开栓） |
| ◀ ▶ | 切换武器（6 把：M1911、Python .357、MP5、AK-47、M870、AWM），各自的弹药数独立保留 |
| 「闪光灯」开关 | 开枪时 LED 闪一下（需要相机权限） |
| 「甩动开火」开关 | 原版玩法：甩一下手机就开火（默认关） |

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

## 这台测试机（G6PRO / Android 8.1）上踩过的坑

- 相机是 HAL 1.0，`getCameraCharacteristics()` 会直接抛 `IllegalArgumentException`（连系统手电筒开关都因此不可用）。
  所以闪光灯是否可用以 `onTorchModeChanged`/`onTorchModeUnavailable` 回调为准，不要依赖相机特性查询。
- 音频 HAL 原生 48kHz：音效按 48kHz 生成，枪声不做变速播放（变速会丢掉低延迟通道）。
- 设备设了 `wm size 268x800`，横屏时画面上下有黑边，App 实际可用区域是 800×268。
