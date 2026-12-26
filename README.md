<div align="center">

<img src="docs/media/banner.svg" alt="MuteSee — 把截图变成歌单 · 液态玻璃音乐识歌与下载" width="100%">

# MuteSee

**把截图变成歌单的 Android 音乐识歌与下载应用**

[![License: Apache 2.0](https://img.shields.io/badge/License-Apache_2.0-2F6F6B?style=flat-square)](LICENSE)
[![Kotlin](https://img.shields.io/badge/Kotlin-2.5-7F52FF?style=flat-square&logo=kotlin&logoColor=white)](gradle/libs.versions.toml)
[![Compose](https://img.shields.io/badge/Jetpack%20Compose-BOM%202026.12-3DDC84?style=flat-square&logo=android&logoColor=white)](gradle/libs.versions.toml)
[![Android](https://img.shields.io/badge/Android-7.0%2B-34A853?style=flat-square&logo=android&logoColor=white)](app/build.gradle.kts)
![Version](https://img.shields.io/badge/Version-0.1.0-4B7BEC?style=flat-square)

[下载最新版](https://github.com/MTK6891/MuteSee/releases/latest) · [导入音源教程](#导入自定义音源) · [反馈问题](https://github.com/MTK6891/MuteSee/issues) · [English](README.en.md)

</div>

## 关于

MuteSee 是一个面向 Android 的本地音乐工具：把歌单截图识别成可下载的歌曲列表，在多个音乐平台之间搜索、比价音质并下载到本地。界面使用 Jetpack Compose 编写，视觉上采用液态玻璃（Liquid Glass）与 HyperOS 4 风格玻璃材质。

它不要求登录任何音乐账号，所有识别、匹配、下载与配置都在手机本地完成。

> [!IMPORTANT]
> 公开源码中不包含任何可用的第三方签名密钥与接口地址，直接编译出的安装包**内置网关音源默认不可用**，需要导入加密网关配置、导入自定义音源或使用内置的 B 站音源才能在线搜索与下载。详见[音源与配置](#音源与配置)。

## 界面预览

Android · 识歌 / 搜索 / 下载 / 设置（实机截图，当前版本界面，玫瑰主题）

<p align="center">
  <img src="docs/media/screenshots/recognize.jpg" width="23%" alt="识歌页：选择图片、截屏、粘贴，以及我的歌单与导入入口">
  <img src="docs/media/screenshots/search.jpg" width="23%" alt="搜索页：按平台筛选的歌曲结果列表">
  <img src="docs/media/screenshots/downloads.jpg" width="23%" alt="下载页：进行中、排队中与已完成的下载任务">
  <img src="docs/media/screenshots/settings.jpg" width="23%" alt="设置页：外观、播放与缓存、播放、下载分组">
</p>
<p align="center"><sub>识歌 · 搜索 · 下载 · 设置</sub></p>

## 特色功能

| 功能 | 你可以用它做什么 |
| --- | --- |
| **识歌** | 选一张歌单截图、截屏或粘贴图片，离线 OCR 识别出歌名与歌手，再自动匹配到可下载的歌曲。支持识别中扫描光、匹配徽章等动效。 |
| **多平台搜索** | 一次搜索聚合多个平台的结果，按平台筛选、查看音质档位，支持播放与下载。 |
| **下载与音质** | 选择音质档位下载到本地，支持批量下载、跨源判重、预检与降档兜底；下载完成后可编辑标签、打开或复制链接。 |
| **歌单** | 粘贴分享链接导入歌单或单曲，也可读取 TXT / M3U 文本歌单；「我的歌单」支持二级页浏览、批量选择与下载。 |
| **液态玻璃外观** | 液态玻璃与 HyperOS 4 风格玻璃材质，可调玻璃强度、模糊强度、透明度、卡片透明度，支持主题取色与自定义主页背景。 |
| **动画细节** | 列表淡入淡出、计数切换、下载卡片尺寸过渡、按压反馈等，受系统「减少动态效果」约束。 |
| **本地优先** | 历史记录、下载队列、设置与音源配置都保存在本机。 |

## 下载安装

从本仓库 [Releases](https://github.com/MTK6891/MuteSee/releases/latest) 下载已编译好的发行版。当前版本 **0.1.0**（versionCode 1）。

| 架构 | 安装包 | 大小 | 适用设备 |
| --- | --- | ---: | --- |
| **arm64-v8a**（推荐） | `MuteSee-0.1.0-arm64-v8a-profile.apk` | 约 49 MB | 绝大多数近几年的 64 位手机 |
| **armeabi-v7a** | `MuteSee-0.1.0-armeabi-v7a-profile.apk` | 约 40 MB | 较老的 32 位手机 |

- 最低支持 Android 7.0（API 24），目标 API 37。
- `profile` 版按正式版编译（R8 压缩、无调试开销），使用 Android 调试证书签名，可以直接安装；与同签名的调试包可以互相覆盖。
- 若手机上已装有其他签名的旧版本，**请勿卸载**（会丢数据），先确认签名是否一致。
- 每个安装包的 SHA-256 见对应 Release 页面的 `SHA256SUMS.txt`。

## 导入自定义音源

MuteSee 支持通过 **声明式 JSON 配置** 添加自己的音源：告诉应用「搜索接口在哪、怎么取字段、播放直链在哪」，应用就会把它加入搜索、匹配与下载。整个过程只发 HTTP 请求，不执行任何代码。

> [!NOTE]
> 公开构建默认没有可用的内置网关音源。想联网搜索与下载，可以导入你自己有权使用的音源 JSON，或在 App 里导入[加密的网关配置](#内置音源网关加密配置)启用内置平台（见[音源与配置](#音源与配置)）。自定义音源需要你自己提供可用的搜索与直链解析接口；本仓库不提供、也不附带任何第三方接口或密钥。

### 第 1 步：准备音源 JSON

音源配置是一段 JSON（上限 256 KB，UTF-8 编码），最外层是一个对象。一个完整示例：

```json
{
  "schema": 1,
  "id": "demo",
  "name": "Demo Music",
  "description": "示例音源",
  "enabled": true,
  "levels": ["standard", { "id": "lossless", "name": "无损" }],
  "headers": { "User-Agent": "MuteSee" },
  "search": {
    "url": "https://api.demo.example/search?q={keyword}&page={page}&limit={limit}",
    "method": "GET",
    "listPath": "data.list",
    "fields": {
      "rid": "id",
      "name": "name",
      "artist": "artists[0].name | singer",
      "album": "album.name",
      "cover": "pic",
      "duration": "duration"
    }
  },
  "resolve": {
    "url": "https://api.demo.example/play?rid={rid}&quality={level}",
    "method": "GET",
    "urlPath": "data.url",
    "formatPath": "data.format",
    "headersPath": "data.headers",
    "backupUrlsPath": "data.backups"
  }
}
```

（把示例里的接口地址和字段名换成你自己的真实接口即可。）

### 第 2 步：在应用里导入

1. 打开底部导航的 **设置** 标签，向下找到「音源」分组里的 **自定义音源**（未导入时副标题是「导入 JSON 音源，参与搜索、匹配与下载」）。
2. 如果还没有导入过任何自定义音源，弹窗会直接打开**导入自定义音源**表单；已有音源时先看到管理列表，点底部的 **导入新音源** 进入表单。
3. 任选一种方式提供配置：
   - **粘贴**：把第 1 步的 JSON 全文粘贴到「音源 JSON」输入框；
   - **选文件**：点 **选择 JSON 文件**，从手机存储里挑一个 `.json` 文件（选好后会自动填入输入框）。
4. 点 **校验并导入**。校验通过会提示「已导入音源「名称」」；如果配置有问题，会列出具体错在第几个字段，按提示修正后重新导入即可。
5. 导入成功后，音源会出现在列表里，右侧开关控制启用/停用；需要更新时重新导入同一个 `id` 的 JSON 会覆盖旧配置，点「删除」只删除配置，不影响已下载的文件。

### 第 3 步：开始使用

启用后的自定义音源会出现在搜索页的平台筛选中，也会参与识歌匹配、预检与下载。在搜索页选中它或「全部」即可看到它返回的结果。

### 配置字段说明

**顶层字段**

| 字段 | 必填 | 说明 |
| --- | --- | --- |
| `schema` | 否 | 配置版本，目前只支持 `1`。 |
| `id` | 是 | 音源唯一标识：2–24 位小写字母、数字或下划线，以字母开头；不能与内置平台同名（`kw`、`kg`、`wy`、`tx`、`qs`、`mg`、`bili` 等）。 |
| `name` | 是 | 显示名称，不超过 32 个字符，不能含换行。 |
| `enabled` | 否 | 是否启用，默认 `true`。 |
| `levels` | 是 | 音质档位列表，1–8 个，见下。 |
| `headers` | 否 | 所有请求都会带上的固定请求头，如 `User-Agent`。 |
| `search` | 是 | 搜索接口配置。 |
| `resolve` | 是 | 获取播放直链的接口配置。 |

**`levels` 音质档位**：可以写字符串（如 `"standard"`，自动使用内置中文名），也可以写 `{ "id": "lossless", "name": "无损" }` 自定义显示名。档位 `id` 由小写字母、数字、下划线组成，不能重复。

**`search` 搜索**

| 字段 | 必填 | 说明 |
| --- | --- | --- |
| `url` | 是 | 搜索接口地址，`http://` 或 `https://` 开头；必须包含 `{keyword}`。 |
| `method` | 否 | `GET`（默认）或 `POST`。 |
| `headers` | 否 | 仅搜索请求使用的请求头。 |
| `body` | 否 | POST 请求体，可使用 `{keyword}`、`{page}`、`{limit}`。GET 不能设置 body。 |
| `listPath` | 否 | 从响应中定位「歌曲数组」的路径，默认 `$`（响应本身就是数组）。 |
| `fields` | 是 | 把响应里的字段映射到应用需要的歌曲信息，见下表。 |

`fields` 里：`rid`（歌曲在该音源的唯一 ID）和 `name`（歌名）必填；`artist`、`album`、`cover`、`duration` 可选。

**`resolve` 获取直链**

| 字段 | 必填 | 说明 |
| --- | --- | --- |
| `url` | 是 | 解析接口地址，必须包含 `{rid}`，也可使用 `{level}`。 |
| `method` | 否 | `GET`（默认）或 `POST`。 |
| `headers`、`body` | 否 | 同 `search`，可使用 `{rid}`、`{level}`。 |
| `urlPath` | 是 | 从响应中取播放直链的路径，取到的值必须是 `http(s)://` 地址。 |
| `formatPath` | 否 | 取音频格式（如 `flac`、`mp3`）；不填则从直链后缀推断。 |
| `headersPath` | 否 | 取一个对象作为下载/播放时附带的请求头（如 `Referer`、`Cookie`）。 |
| `backupUrlsPath` | 否 | 取备用直链数组。 |

**路径写法**：用点号逐层取值，如 `data.list`；数组用下标，如 `artists[0].name`；用 `|` 表示「取第一个有值的」，如 `artists[0].name | singer`。写错字段名或路径会在导入校验时直接指出。

**占位符**：搜索接口支持 `{keyword}`（关键词，自动 URL 编码）、`{page}`（页码）、`{limit}`（每页条数）；解析接口支持 `{rid}`、`{level}`。除此之外的占位符会校验失败。

### 常见问题

- **提示「未知字段」**：JSON 里出现了不支持的字段名，多半是拼写错误，按提示的路径删掉或改正。
- **提示「JSON 语法错误」**：常见原因是多了/少了逗号、引号不配对，可先用任意 JSON 格式化工具检查。
- **提示「缺少必填字段」或「必须包含 {keyword}/{rid}」**：按提示补上对应字段或占位符。
- **导入成功但搜不到歌**：先确认音源开关是启用状态、手机能访问该接口；再检查 `listPath` 与 `fields` 是否和接口真实返回结构一致。
- **能搜到但下载失败**：多半是 `urlPath` 取到的不是有效直链，或目标接口需要额外的请求头（用 `headers` / `headersPath` 补上）。

## 音源与配置

为了让仓库可以公开，源码中**不再包含任何可用的第三方签名密钥、网关地址或设备标识**。内置网关音源需要的全部参数改为运行期注入，只能通过[内置音源网关](#内置音源网关加密配置)导入加密配置获得：

| 参数 | 作用 | 未配置时 |
| --- | --- | --- |
| `gateway.baseUrls` | 网关镜像地址列表 | 依赖网关的音源（酷我、酷狗、网易云、QQ、咪咕等）解析不可用 |
| `gateway.signSecret` | 网关签名密钥 | 同上 |
| `proxies.tx` | QQ 音乐备用搜索代理 | QQ 搜索只走官方接口，失败时不再回退 |
| `proxies.qs` | 汽水音乐搜索代理 | 汽水搜索不可用 |
| `migu.signSalt`、`migu.deviceId` | 咪咕签名盐与设备 ID | 咪咕搜索不可用 |

- 需要在内置音源之外扩展时，优先用[自定义音源](#导入自定义音源)，不用改代码。
- 如果你自己拥有可用的接口与凭据，把它们写成明文配置、用本地加密脚本生成加密包后在 App 里导入即可，**不需要重新编译 APK**；**请不要把真实值提交到公开仓库**。
- 未配置状态下，B 站音源（公开算法）、歌单链接导入、OCR 识别、歌词、本地下载管理与界面功能不受影响。

### 内置音源网关（加密配置）

MuteSee 支持在运行时导入**加密的网关配置文件**，让内置的酷我 / 酷狗 / 网易云 / QQ / 汽水 / 咪咕恢复原来的搜索与解析能力；以后网关地址或密钥变化时，只需重新导入新的[配置 JSON](https://github.com/MTK6891/MuteSee-config/blob/main/mutesee-gateway-config.json)，**无需重新安装 APK**。

- 入口：**设置 → 音源 → 内置音源网关 → 导入配置**（可粘贴 JSON 或选择 `.json` 文件）。
- 文件格式是加密信封（AES-256-GCM），明文不落盘：`{"schema":1,"kind":"mutesee_gateway_enc","kid":"v1","iv":"...","data":"..."}`。
- 导入成功后立即生效并清空搜索/解析缓存；重新导入会整份覆盖旧配置；解密或校验失败时保留旧配置不变。
- 配置内容包含网关镜像地址、签名密钥、应用标识、QQ/汽水搜索代理以及咪咕签名盐与设备 ID；可随时在弹窗里「清除配置」。
- **配置文件**：加密的网关配置 JSON 公开存放在 [MTK6891/MuteSee-config](https://github.com/MTK6891/MuteSee-config)（文件：`mutesee-gateway-config.json`），下载后在 App 里导入即可；以后配置更新只需重新导入新 JSON。

## 自行构建

环境要求：JDK 21（Gradle 与 Android 模块）、JDK 17（`core:source` 工具链）、Android SDK（compileSdk / targetSdk 37.2，build-tools 37.0.0），项目自带 Gradle Wrapper 9.9.3。Windows 下工程路径不能包含中文，建议放在纯英文目录。

```sh
# 单元测试（379 项）
./gradlew :kit:testDebugUnitTest :core:source:test :core:ocr:testDebugUnitTest :app:testDebugUnitTest

# 构建可安装的 profile 版（正式编译 + 调试签名）与调试版
./gradlew :app:assembleProfile
./gradlew :app:assembleDebug
```

产物位于 `app/build/outputs/apk/<profile|debug>/`，按架构分为 `app-arm64-v8a-*.apk` 与 `app-armeabi-v7a-*.apk`。Release 包未签名，需要自行配置签名。项目不是 git 历史迁移而来的，历史周报与早期设计资料不在本仓库中。

## 许可证

本项目基于 [Apache License 2.0](LICENSE) 开源。第三方组件、模型与许可证见 [THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md)。本项目仅供学习与技术交流，请勿用于侵犯版权的用途；各音乐平台名称与内容归其权利人所有。
