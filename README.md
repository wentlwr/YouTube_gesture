# YouTube 手势（LSPosed 模块）

面向官方 YouTube Android App 的 LSPosed/Xposed 模块，作用域仅 `com.google.android.youtube`。横屏普通视频播放区域支持：

- 左侧上下滑：调节亮度；右侧上下滑：调节媒体音量
- 水平滑动：预览进度，松手后跳转
- 长按 500 ms：临时 2.0×，松手恢复
- 全屏双击：暂停 / 继续
- 全屏隐藏推荐视频
- 离开视频：停止播放，并拦截小窗、画中画和后台续播

各功能可在模块设置页独立开关，修改后需强行停止并重新打开 YouTube。

## 构建

需要 JDK 17 和 Android SDK，项目自带 Gradle Wrapper：

```bash
./gradlew :app:assembleRelease
```

APK 输出在 `app/build/outputs/apk/release/app-release.apk`，使用本机默认签名，可直接安装；如需更换签名，请配置自己的签名密钥。

## 安装

1. 安装 `app-release.apk`。
2. 在 LSPosed 中启用 **YouTube 手势**，作用域只勾选官方 YouTube。
3. 强行停止 YouTube 后重新打开。
4. 打开一次模块设置页，以建立 YouTube 读取设置的权限。

## 兼容性

仅适配 YouTube **21.35.442** 的原生双击、小窗/离开播放和全屏推荐面板接口；其他版本会跳过这些功能并记录日志，但基于 `MediaSession` 的滑动亮度、音量和进度手势仍可使用。竖屏、Shorts、直播、广告、投屏/PiP 不保证可用。
