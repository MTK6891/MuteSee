# MuteSee

MuteSee 是一个 Android 音乐识歌与下载应用：听歌识曲、在线搜索、歌单导入、多平台音源解析、离线下载、歌词与播放管理，界面使用 Jetpack Compose 与液态玻璃（Liquid Glass）视觉风格。

> 本项目仅供学习与技术交流使用，请勿用于任何侵犯版权的用途。

## 功能概览

- **识歌**：截屏识别歌单/曲目文字，也支持 OCR 离线识别（PP-OCRv5 ONNX 模型）与 ML Kit 识别。
- **搜索与音源**：聚合多个音乐平台的搜索与播放地址解析，支持自定义音源。
- **下载**：选择音质档位下载到本地，支持批量下载、跨源判重与音质兜底。
- **歌单**：链接导入、歌单二级页、批量选择。
- **外观**：液态玻璃与 HyperOS 4 风格玻璃材质、卡片透明度、模糊强度、主题取色、自定义背景。
- **其他**：历史记录、歌词、标签信息、运行时日志。

## 目录结构

```
MuteSee/
├── app/                  Android 应用主模块（界面、下载、播放、设置）
├── kit/                  界面组件库（液态玻璃、卡片、偏好项等）
├── core/source/          各平台音源搜索与解析（纯 Kotlin/JVM 模块）
├── core/ocr/             离线 OCR 识别（PP-OCRv5 ONNX 模型）
├── performance-qa/       性能与 OCR 回放验证脚本及样本
├── gradle/               Gradle Wrapper 与版本目录
├── gradlew / gradlew.bat 构建入口
├── LICENSE               Apache License 2.0
└── THIRD_PARTY_NOTICES.md 第三方组件与许可证声明
```

## 构建环境

- JDK 21（Gradle 与 Android 模块）、JDK 17（`core:source` 工具链）
- Android SDK：compileSdk / targetSdk 37（android-37.2），build-tools 37
- Gradle Wrapper：9.9.3（随仓库提供）
- 应用标识：`applicationId = com.mutesee`，`versionCode = 1`，`versionName = 0.1.0`

常用命令（Windows 使用 `gradlew.bat`）：

```sh
./gradlew :kit:testDebugUnitTest :core:source:test :core:ocr:testDebugUnitTest :app:testDebugUnitTest
./gradlew :app:assembleDebug
./gradlew :app:assembleRelease
```

产物位于 `app/build/outputs/apk/`。Debug 包使用调试签名；Release 包未签名，需要自行配置签名后才能安装。

## 敏感配置说明

仓库中**不包含**任何真实签名密钥、第三方接口地址或凭据。相关常量已留空：

| 位置 | 常量 | 说明 |
| --- | --- | --- |
| `core/source/.../config/SourceConfig.kt` | `GATEWAY_SIGN_SECRET` | 第三方网关签名密钥，留空 |
| `core/source/.../config/SourceConfig.kt` | `GATEWAY_BASE_URLS` | 网关镜像地址，默认为空 |
| `core/source/.../sources/MgSource.kt` | `MG_SIGN_SALT`、`MG_DEVICE_ID` | 咪咕请求签名盐与设备 ID，留空 |
| `core/source/.../sources/QsSource.kt`、`TxSource.kt` | `proxyBaseUrl` | 备用搜索代理地址，默认留空 |

留空时，依赖这些凭据的音源解析会不可用或返回明确的“未配置”错误；其余功能与单元测试不受影响。如需在本地启用，请自行填写自己的配置，并注意**不要提交到仓库**。

## 许可证

本项目基于 [Apache License 2.0](LICENSE) 开源。使用的第三方组件、模型与许可证见 [THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md)。
