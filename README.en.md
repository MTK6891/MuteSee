<div align="center">

<img src="docs/media/banner.svg" alt="MuteSee — turn screenshots into playlists. Liquid-glass music recognition and downloads." width="100%">

# MuteSee

**Turn screenshots into playlists — an Android music recognition and download app**

[![License: Apache 2.0](https://img.shields.io/badge/License-Apache_2.0-2F6F6B?style=flat-square)](LICENSE)
[![Kotlin](https://img.shields.io/badge/Kotlin-2.5-7F52FF?style=flat-square&logo=kotlin&logoColor=white)](gradle/libs.versions.toml)
[![Compose](https://img.shields.io/badge/Jetpack%20Compose-BOM%202026.12-3DDC84?style=flat-square&logo=android&logoColor=white)](gradle/libs.versions.toml)
[![Android](https://img.shields.io/badge/Android-7.0%2B-34A853?style=flat-square&logo=android&logoColor=white)](app/build.gradle.kts)
![Version](https://img.shields.io/badge/Version-0.1.0-4B7BEC?style=flat-square)

[Download latest](https://github.com/MTK6891/MuteSee/releases/latest) · [Custom source guide](#importing-a-custom-source) · [Report an issue](https://github.com/MTK6891/MuteSee/issues) · [中文说明](README.md)

</div>

## About

MuteSee is a local-first Android music tool: it recognizes songs from playlist screenshots, searches across multiple music platforms, compares audio quality tiers and downloads tracks to your phone. The UI is built with Jetpack Compose and uses Liquid Glass / HyperOS 4-style glass materials.

It does not require signing in to any music account. Recognition, matching, downloads and configuration all happen on the device.

> [!IMPORTANT]
> The public source carries no usable third-party signing secrets or endpoint addresses. A build produced directly from this repository has **no working gateway-backed built-in sources by default**: import an encrypted gateway config, import a custom source, or use the built-in Bilibili source before searching and downloading online. See [Sources and configuration](#sources-and-configuration).

## Screenshots

Android · Recognize / Search / Downloads / Settings — taken on a real device with the current interface (Chinese UI, rose theme).

<p align="center">
  <img src="docs/media/screenshots/recognize.jpg" width="23%" alt="Recognize page: pick an image, capture, paste, plus My playlists and Import">
  <img src="docs/media/screenshots/search.jpg" width="23%" alt="Search page: results grouped by platform with quality badges">
  <img src="docs/media/screenshots/downloads.jpg" width="23%" alt="Downloads page: active, queued and completed downloads with filters">
  <img src="docs/media/screenshots/settings.jpg" width="23%" alt="Settings page: appearance, playback and cache, playback, download groups">
</p>
<p align="center"><sub>Recognize · Search · Downloads · Settings</sub></p>

## Features

| Feature | What you can do with it |
| --- | --- |
| **Song recognition** | Pick a playlist screenshot, capture the screen or paste an image; on-device OCR extracts titles and artists and matches them to downloadable tracks. Includes scan-light and match-badge animations. |
| **Multi-platform search** | One query aggregates results from several platforms; filter by platform, compare quality tiers, play or download. |
| **Downloads & quality** | Choose a quality tier and download locally, with batch download, cross-source de-duplication, pre-checks and automatic fallback when a tier is unavailable. Edit tags, open or copy the link after downloading. |
| **Playlists** | Import a playlist or single track from a share link, or read TXT / M3U text playlists. "My playlists" has a detail page with multi-select and batch download. |
| **Liquid-glass look** | Liquid Glass and HyperOS 4-style glass materials with adjustable glass strength, blur strength, tint transparency and card transparency; theme color extraction and custom home backgrounds. |
| **Motion details** | List fade in/out, animated counters, download-card size transitions and press feedback, all respecting the system reduce-motion setting. |
| **Local first** | History, download queue, settings and source configuration stay on the device. |

## Download and install

Grab a prebuilt package from [Releases](https://github.com/MTK6891/MuteSee/releases/latest). Current version: **0.1.0** (versionCode 1).

| Architecture | Package | Size | Best for |
| --- | --- | ---: | --- |
| **arm64-v8a** (recommended) | `MuteSee-0.1.0-arm64-v8a-profile.apk` | ~49 MB | Most recent 64-bit phones |
| **armeabi-v7a** | `MuteSee-0.1.0-armeabi-v7a-profile.apk` | ~40 MB | Older 32-bit phones |

- Requires Android 7.0+ (API 24); targets API 37.
- The `profile` build is compiled like a release (R8 shrinking, no debug overhead) and signed with the Android debug certificate, so it installs directly and can be updated over a debug build with the same signature.
- If an older build signed with a different key is installed, **do not uninstall it** (you would lose data); check the signature first.
- SHA-256 checksums for each package are in `SHA256SUMS.txt` on the release page.

## Importing a custom source

MuteSee lets you add your own music sources through a **declarative JSON config**: you describe where the search endpoint is, how to map its fields and where the playable direct link lives. The app then includes the source in search, matching and downloads. It only sends HTTP requests and never executes code.

> [!NOTE]
> The public build ships no working gateway-backed source by default. To search and download online, import a source JSON that you are entitled to use, or import an [encrypted gateway config](#built-in-source-gateway-encrypted-config) in the app to enable the built-in platforms (see [Sources and configuration](#sources-and-configuration)). A custom source needs search and direct-link endpoints that you provide yourself; this repository does not ship or point to any third-party endpoint or key.

### Step 1: Prepare the source JSON

A source config is a JSON document (up to 256 KB, UTF-8) whose root is an object. A complete example:

```json
{
  "schema": 1,
  "id": "demo",
  "name": "Demo Music",
  "description": "Example source",
  "enabled": true,
  "levels": ["standard", { "id": "lossless", "name": "Lossless" }],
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

Replace the endpoint addresses and field names with those of your own API.

### Step 2: Import it in the app

1. Open the **Settings** tab in the bottom bar and find **自定义音源** (Custom sources) under the source group. When nothing is imported yet, its subtitle reads "导入 JSON 音源，参与搜索、匹配与下载" (Import a JSON source to take part in search, matching and downloads).
2. If no custom source has been imported yet, the dialog opens straight into the **导入自定义音源** (Import custom source) form. Once sources exist, you first see the management list; tap **导入新音源** (Import new source) at the bottom to open the form.
3. Provide the config in either way:
   - **Paste**: paste the full JSON from Step 1 into the source JSON field.
   - **Pick a file**: tap **选择 JSON 文件** (Choose JSON file) and pick a `.json` file from storage; it is filled into the field automatically.
4. Tap **校验并导入** (Validate and import). On success a toast says the source was imported; if something is wrong, the dialog lists each problem with its field path — fix and import again.
5. The source appears in the list with an enable switch. Importing another JSON with the same `id` replaces the old config; **删除** (Delete) removes only the config, never downloaded files.

### Step 3: Use it

Enabled custom sources show up in the platform filter on the Search page and take part in recognition matching, pre-checks and downloads. Select the source, or "All", to see its results.

### Field reference

**Top-level fields**

| Field | Required | Notes |
| --- | --- | --- |
| `schema` | No | Config version; only `1` is supported. |
| `id` | Yes | Unique source id: 2–24 lowercase letters, digits or underscores, starting with a letter; must not collide with built-in ids (`kw`, `kg`, `wy`, `tx`, `qs`, `mg`, `bili`, …). |
| `name` | Yes | Display name, at most 32 characters, no line breaks. |
| `enabled` | No | Whether the source is active; defaults to `true`. |
| `levels` | Yes | Quality tiers, 1–8 entries (see below). |
| `headers` | No | Static headers sent with every request, e.g. `User-Agent`. |
| `search` | Yes | Search endpoint. |
| `resolve` | Yes | Endpoint that returns a playable direct link. |

**`levels`** — each entry is either a string (e.g. `"standard"`, which uses the built-in label) or `{ "id": "lossless", "name": "Lossless" }` to set a display name. Tier ids use lowercase letters, digits and underscores and must be unique.

**`search`**

| Field | Required | Notes |
| --- | --- | --- |
| `url` | Yes | Search endpoint (`http://` or `https://`); must contain `{keyword}`. |
| `method` | No | `GET` (default) or `POST`. |
| `headers` | No | Headers for the search request only. |
| `body` | No | Request body for POST; supports `{keyword}`, `{page}`, `{limit}`. GET requests must not set a body. |
| `listPath` | No | Path to the array of songs in the response; defaults to `$` (the response itself is an array). |
| `fields` | Yes | Maps response fields to the song data the app needs. |

Inside `fields`, `rid` (unique song id at this source) and `name` (song title) are required; `artist`, `album`, `cover` and `duration` are optional.

**`resolve`**

| Field | Required | Notes |
| --- | --- | --- |
| `url` | Yes | Resolve endpoint; must contain `{rid}`, may also use `{level}`. |
| `method` | No | `GET` (default) or `POST`. |
| `headers`, `body` | No | Same as `search`; may use `{rid}` and `{level}`. |
| `urlPath` | Yes | Path to the direct link in the response; the value must be an `http(s)://` URL. |
| `formatPath` | No | Path to the audio format (e.g. `flac`, `mp3`); inferred from the URL suffix when omitted. |
| `headersPath` | No | Path to an object of headers (e.g. `Referer`, `Cookie`) to send when playing or downloading. |
| `backupUrlsPath` | No | Path to an array of backup links. |

**Path syntax** — dot-separated keys such as `data.list`; array indexes such as `artists[0].name`; `|` picks the first non-empty value, e.g. `artists[0].name | singer`. A wrong key or path is reported during import validation.

**Placeholders** — search supports `{keyword}` (URL-encoded automatically), `{page}` and `{limit}`; resolve supports `{rid}` and `{level}`. Any other placeholder fails validation.

### Troubleshooting

- **"Unknown field"** — the JSON contains a field name that is not supported; usually a typo. Remove or fix it using the reported path.
- **"JSON syntax error"** — usually a missing or extra comma or an unbalanced quote; check it with any JSON formatter.
- **"Missing required field" or "must contain {keyword}/{rid}"** — add the reported field or placeholder.
- **Import succeeds but no results** — make sure the source is switched on and the phone can reach the endpoint, then check that `listPath` and `fields` match the real response shape.
- **Search works but downloads fail** — `urlPath` probably does not resolve to a valid direct link, or the endpoint needs extra headers (use `headers` / `headersPath`).

## Sources and configuration

So the repository can be public, the source code no longer carries **any usable third-party signing secret, gateway address or device identifier**. Every parameter the built-in gateway-backed sources need is injected at runtime and can only come from importing an encrypted config through the [built-in source gateway](#built-in-source-gateway-encrypted-config):

| Parameter | Purpose | When not configured |
| --- | --- | --- |
| `gateway.baseUrls` | Gateway mirror list | Gateway-backed sources (Kuwo, Kugou, NetEase, QQ, Migu, …) cannot resolve |
| `gateway.signSecret` | Gateway signing secret | Same as above |
| `proxies.tx` | QQ Music fallback search proxy | QQ search only uses the official endpoint, with no proxy fallback |
| `proxies.qs` | Qishui Music search proxy | Qishui search is unavailable |
| `migu.signSalt`, `migu.deviceId` | Migu signing salt and device id | Migu search is unavailable |

- To add sources beyond the built-in ones, prefer [custom sources](#importing-a-custom-source); no code change needed.
- If you own working endpoints and credentials, write them as a plain config, generate an encrypted bundle with the local script and import it in the app — **no rebuild required**. **Never commit real values to the public repository.**
- Without a config, the Bilibili source (public algorithm), playlist link import, OCR recognition, lyrics, local download management and the UI keep working.

### Built-in source gateway (encrypted config)

MuteSee can import an **encrypted gateway config file** at runtime to restore the built-in Kuwo / Kugou / NetEase / QQ / Qishui / Migu platforms. When the upstream gateway address or secret changes, users only import a new [config JSON](https://github.com/MTK6891/MuteSee-config/blob/main/mutesee-gateway-config.json) — **no new APK is required**.

- Entry: **Settings → Sources → Built-in source gateway → Import config** (paste JSON or pick a `.json` file).
- The file is an encrypted envelope (AES-256-GCM) and plaintext never touches disk: `{"schema":1,"kind":"mutesee_gateway_enc","kid":"v1","iv":"...","data":"..."}`.
- Importing takes effect immediately and clears search/resolve caches; importing again replaces the whole previous config; a decryption or validation failure keeps the old config untouched.
- It carries the gateway mirror URLs, signing secret, app identity, QQ/Qishui search proxies and Migu salt/device id. Use **Clear config** in the dialog to remove it.
- **Config file**: the encrypted gateway config JSON is published at [MTK6891/MuteSee-config](https://github.com/MTK6891/MuteSee-config) (`mutesee-gateway-config.json`). Download it and import in the app; when the config changes, simply import the new JSON.

## Building from source

Requirements: JDK 21 (Gradle and Android modules), JDK 17 (`core:source` toolchain), Android SDK (compileSdk / targetSdk 37.2, build-tools 37.0.0) and the bundled Gradle Wrapper 9.9.3. On Windows the project path must not contain non-ASCII characters; use a plain English directory.

```sh
# Unit tests (379 in total)
./gradlew :kit:testDebugUnitTest :core:source:test :core:ocr:testDebugUnitTest :app:testDebugUnitTest

# Build an installable profile APK (release compilation + debug signing) and a debug APK
./gradlew :app:assembleProfile
./gradlew :app:assembleDebug
```

Outputs are written to `app/build/outputs/apk/<profile|debug>/` as `app-arm64-v8a-*.apk` and `app-armeabi-v7a-*.apk`. Release builds are unsigned and need your own signing configuration. This repository was not migrated from a git history; earlier weekly reports and design archives are not included.

## License

Licensed under the [Apache License 2.0](LICENSE). Third-party components, models and licenses are listed in [THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md). This project is for learning and technical exchange only — do not use it to infringe copyright. Platform names and content belong to their respective owners.
