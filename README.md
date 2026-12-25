# YouTube 手势

这是一个 LSPosed 模块，作用域为官方 YouTube（`com.google.android.youtube`）。在横屏普通视频的画面中部操作，避开进度条、按钮和系统手势边缘。

| 操作 | 效果 |
| --- | --- |
| 左侧上下滑动 | 调节当前窗口亮度 |
| 右侧上下滑动 | 调节媒体音量 |
| 水平滑动 | 预览播放位置，松手跳转 |
| 长按 500 毫秒 | 临时以 2 倍速播放，松手恢复原速 |
| 全屏双击 | 暂停或继续播放 |
| 全屏隐藏推荐 | 隐藏推荐面板，退出全屏后恢复 |
| 离开视频停止播放 | 拦截应用内小窗和画中画，离开应用后暂停本地播放 |

## 安装和设置

1. 安装已签名的模块 APK。如果 Android 提示签名冲突，请优先使用与已安装模块相同的签名。卸载旧模块再安装会清除本地设置。
2. 在支持现代 libxposed 和远程偏好设置的 LSPosed 中启用 **YouTube 手势**，作用域只勾选官方 YouTube。
3. 打开 **YouTube 手势**，等待顶部显示“已连接 LSPosed · 设置已保存”，按需调整七个开关。若保存失败，点提示重试。
4. 强行停止 YouTube，再重新打开。每次更改设置后都需要这一步。

首次连接会导入已有的本地开关。全新安装默认开启七项功能。YouTube 进程启动时读取一次设置，读取失败时保留原有播放行为。涉及播放器内部控件的功能请安装后实际测试。

## 构建和测试

使用 JDK 17，配置好 `ANDROID_HOME`。项目自带 Gradle Wrapper。可在 Android Studio 的 SDK 管理器安装所需平台和构建工具，或运行以下命令。

```bash
sdkmanager "platforms;android-37.1" "build-tools;36.0.0"
./gradlew :app:assembleDebug
./gradlew :app:testDebugUnitTest :app:testReleaseUnitTest :app:lintDebug :app:lintRelease
```

本地测试包位于 `app/build/outputs/apk/debug/app-debug.apk`。单元测试使用 Robolectric 和模拟媒体会话，首次运行需要下载测试依赖。

## 发布签名

通过本机环境变量或 CI 密钥管理配置以下四项。请将密钥库保存在仓库外。

| 环境变量 | 用途 |
| --- | --- |
| `YTGESTURES_KEYSTORE` | 密钥库绝对路径 |
| `YTGESTURES_KEY_ALIAS` | 发布密钥别名 |
| `YTGESTURES_KEYSTORE_PASSWORD` | 密钥库密码 |
| `YTGESTURES_KEY_PASSWORD` | 密钥密码 |

```bash
./gradlew :app:assembleRelease
apksigner verify --verbose --print-certs app/build/outputs/apk/release/app-release.apk
```

发布前核对证书 SHA-256 指纹。未配置签名时，只生成 `app-release-unsigned.apk`，签名后才可安装。Release 不会自动使用调试密钥。
