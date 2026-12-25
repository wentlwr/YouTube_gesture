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

1. 从 [GitHub Releases](https://github.com/wentlwr/YouTube_gesture/releases/latest) 下载并安装 `YTGestures-*.apk`。从旧调试签名迁移时，请先记下开关设置，卸载旧模块后再安装。之后使用相同发布签名的新包即可覆盖升级。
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

## GitHub 自动发布

每次推送到 GitHub 的 `main` 分支（包括合并 PR），[Android Release](https://github.com/wentlwr/YouTube_gesture/actions/workflows/release.yml) 都会为这次推送的最后一个提交运行 Release 单元测试、Lint 和编译。通过后，独立的签名任务会检查包名、签名证书和 APK 对齐，再发布 APK 与对应的 `.sha256` 校验文件。无需手动打标签。

本地有多个远端时，使用 `git push origin main` 推送到 GitHub。仅推送到 Gitee、其他分支或标签不会触发发布。

- 模块编号由工作流运行序号自动递增。例如，第 2 次运行对应 `V0.2.4`（`versionCode 6`）。失败的运行可能使编号跳号。每个标签都指向触发构建的提交。
- 失败后可在 Actions 里选择 **Re-run all jobs**。重跑沿用原编号，已发布的同一提交不会被覆盖。
- 仓库的 Actions Secrets 保存 `YTGESTURES_KEYSTORE_BASE64`（PKCS12 密钥库的 Base64 内容）和 `YTGESTURES_KEYSTORE_PASSWORD`（密钥库与私钥共用的密码）。别名为 `ytgestures`。工作流固定校验发布证书的 SHA-256 指纹。请妥善备份密钥库和密码，避免更换签名导致用户无法覆盖升级。

## 本地发布签名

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
