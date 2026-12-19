# 从源码构建与发布 Mov.

普通用户请到 [Mov. Releases](https://github.com/restinnotes/Mov/releases) 获取已发布的 APK。以下供需要开发分支的贡献者和发布维护者使用。

## 源码与工具链

```sh
git clone --branch classical-clean --recurse-submodules https://github.com/restinnotes/Mov.git
cd Mov
```

已克隆但缺子模块时，在仓库根目录运行 `git submodule update --init --recursive`。当前登记的顶层子模块见 [.gitmodules](../../.gitmodules)，不要用历史审计里的子模块列表重建依赖。

- JDK 17；使用仓库的 [Gradle wrapper](../../gradle/wrapper/gradle-wrapper.properties)。
- Android SDK Platform 37；应用最低 API 28（Android 9），target API 36；NDK `27.0.12077973`。见 [Version.kt](../../build-logic/convention/src/main/kotlin/Version.kt)。
- 应用模块明确选择 CMake `3.22.1`，不要仅根据历史贡献文档选版本。用 Android Studio SDK Manager 设置本机 SDK/NDK/CMake，不要提交本机 SDK 路径。

## 日常构建

| 用途 | Windows PowerShell | Linux / macOS |
| --- | --- | --- |
| 构建调试 APK | `.\gradlew.bat :app:assembleDebug` | `./gradlew :app:assembleDebug` |
| 单元测试、Lint | `.\gradlew.bat :app:testDebugUnitTest :app:lintDebug` | `./gradlew :app:testDebugUnitTest :app:lintDebug` |
| 签名已配置后打发布 APK | `.\gradlew.bat :app:assembleRelease` | `./gradlew :app:assembleRelease` |

调试 APK 在 `app/build/outputs/apk/debug/`；发布 APK 在 `app/build/outputs/apk/release/`。常规发布构建默认面向 `arm64-v8a`，文件名为 `Mov-<version>.apk`；维护者显式启用多 ABI 拆分时，文件名另含 ABI。这是当前源码的打包规则，不是对旧版附件的命名承诺。命令来源为[应用模块配置](../../app/build.gradle.kts)及 [Android CI](../../.github/workflows/android_ci.yml)。

当前没有 `classical` 或 `official` flavor，也无需选择两种版本。调试包使用不同签名时，不要以它覆盖用户正在使用的正式版。若需验证升级，请使用可丢弃的测试设备和与测试基线相符的签名；不要以卸载用户旧版作为排错步骤。

## 发布之前

1. [手动发布工作流](../../.github/workflows/manual_release.yml)的 `target_ref` 当前默认 `master`；维护者要明确选择 `classical-clean` 或核对过的具体提交。此步骤会发布可见的 Release，不是普通本机构建命令。
2. 用维护者控制的发布签名，核对 APK 的包名、签名、ABI 和版本。不要共享签名材料、token、本机绝对路径或未经脱敏的日志。
3. 以发布标签对应的提交写说明，而不是当前分支或仍在评审的 PR。验证实际上传的附件、名称及可用性，再更新两份首页的版本提示。
4. 注明实测条件与未测范围。设备与地区、账号、来源、曲目不同，不能用一次试听推断普遍可用性。用[截图清单](../screenshots/README.md)记录画面所属的构建。

### 发布说明写哪些事

- **本版变化：** 先写哪一个操作变了，入口在何处，适用于哪些音源。不要只列内部模块名或提交标题。
- **安装与升级：** 写明实际发布标签、源码提交、附件名和适用架构；只有在签名和旧版覆盖路径核对后，才宣布可以覆盖升级。
- **验证与限制：** 说明具体设备、Android 版本、来源和可复现的结果；把未验证的环境与已知问题另列。

不要把计划、PR 标题、Actions 生成的普通工件或“已合并”当作“已经发布给用户”。
