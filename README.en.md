<p align="center">
  <img src="docs/logo.png" width="120" height="120" alt="Han1meAndroid Logo">
</p>

<h1 align="center">Han1meAndroid</h1>

<p align="center">
  An unofficial Android client for Han1me, built with Jetpack Compose, MVVM + Repository and a multi-module architecture.
</p>

<p align="center">
  <a href="../../releases/latest"><img alt="Release" src="https://img.shields.io/github/v/release/Amisles/Han1meAndroid"></a>
  <a href="../../actions/workflows/android-ci.yml"><img alt="CI" src="https://github.com/Amisles/Han1meAndroid/actions/workflows/android-ci.yml/badge.svg"></a>
  <a href="LICENSE"><img alt="License" src="https://img.shields.io/github/license/Amisles/Han1meAndroid"></a>
  <img alt="Android 11+" src="https://img.shields.io/badge/Android-11%2B-3DDC84?logo=android&amp;logoColor=white">
</p>

<p align="center">
  <a href="README.md">简体中文</a> · <b>English</b>
</p>

## Download

**Latest: v1.8.2** · Android 11 (API 30) or newer · targets Android 17 (API 37)

| Item | Detail |
| --- | --- |
| Download | [GitHub Releases](https://github.com/Amisles/Han1meAndroid/releases/latest) |
| Package | `Han1meAndroid-v<version>.apk`, about 7 MB |
| Distribution | GitHub Releases only; not published on any app store |
| Upgrading | Install over the existing app with the same signature; favorites, history and downloads are kept |

> The app needs network access to the corresponding site. If the default site is unreachable, configure a working mirror under Settings → Site URL.

## Screenshots

<p align="center">
  <img src="docs/screenshots/01-home.jpg" width="24%" alt="Home">
  <img src="docs/screenshots/02-detail.jpg" width="24%" alt="Detail and playback">
  <img src="docs/screenshots/03-search.jpg" width="24%" alt="Search and filters">
  <img src="docs/screenshots/04-download.jpg" width="24%" alt="Download manager">
</p>

<p align="center">
  <img src="docs/screenshots/05-customize.jpg" width="24%" alt="UI customization">
  <img src="docs/screenshots/06-settings.jpg" width="24%" alt="Settings">
  <img src="docs/screenshots/07-dark.jpg" width="24%" alt="Dark theme">
</p>

## Features

- **Home and discovery**: multi-section home feed, pull-to-refresh, error retry
- **Search and filters**: keyword / category / sort, freely combinable, plus tag, date and duration filters; search history kept locally (up to 20 entries)
- **Streaming**: multi-quality HLS playback, full screen, speed control, long-press boost (swipe up or down while holding to adjust the rate, release to restore), picture-in-picture, background playback, double-tap seek, pinch to zoom; fullscreen-on-rotate can be turned off in settings
- **Offline downloads**: background downloads via a foreground service, resumable chunked multi-connection engine, concurrency control, batch selection and multi-task downloads
- **Favorites and history**: stored locally with Room, automatic de-duplication
- **Account**: login with encrypted cookie storage (EncryptedSharedPreferences), profile editing (nickname, email)
- **Community**: video comments with threaded replies and like counts, author pages (stats, videos, playlists), one-tap subscribe
- **Playlists**: browse public playlists, add a whole playlist to the download queue
- **Comics**: comic home feed, tag / artist directories with sorting, comic detail and reader (paged or continuous mode, pinch to zoom, reading history)
- **Personalization**: four languages (简体中文 / 繁體中文 / English / 日本語) with instant switching, light / dark / system theme, Material 3 dynamic color
- **UI customization**: global font scale, thumbnail aspect ratio and corner radius, list thumbnail width, grid columns and target column width, image decode quality, items per home section; per-section layout (list / grid / horizontal) and ordering; four presets; configuration import and export as text
- **Network diagnostics**: DNS, connectivity, certificate, mirror and login state checks
- **Tablet support**: responsive navigation rail, grid and typography
- **"My" drawer**: account, subscriptions and settings gathered into a side drawer from the home top bar
- **Architecture**: Hilt dependency injection, constructor-injected ViewModels

## Tech stack

| Area | Technology | Version |
| --- | --- | --- |
| Build | Android Gradle Plugin | 9.4.1 |
| Language | Kotlin | 2.4.21 |
| UI | Jetpack Compose BOM | 2026.09.00 |
| Design | Material 3 (Compose) | via BOM |
| Architecture | MVVM + Repository + unidirectional data flow | - |
| DI | Hilt (Dagger) | 2.60.1 |
| Navigation | Navigation Compose | 2.10.2 |
| Hilt navigation | Hilt Navigation Compose | 1.4.0 |
| Lifecycle | Lifecycle + ViewModel Compose | 2.11.0 |
| Coroutines | Kotlin Coroutines / Flow / StateFlow | via Kotlin |
| Networking | OkHttp | 5.5.1 |
| HTML parsing | Jsoup | 1.23.2 |
| Images | Coil 3 (OkHttp network stack) | 3.6.3 |
| Video | Media3 ExoPlayer (with HLS) | 1.11.1 |
| Persistence | Room + KSP | 2.8.5 |
| Key-value storage | EncryptedSharedPreferences + DataStore-style Flow wrapper | - |
| Secure storage | AndroidX Security (EncryptedSharedPreferences) | 1.1.0 |
| Symbol processing | KSP | 2.3.12 |
| Activity | Activity Compose | 1.13.0 |
| Core | AndroidX Core KTX | 1.19.1 |
| minSdk | Android 11 (API 30) | - |
| targetSdk | Android 17 (API 37) | - |

## Project structure

```
hanime/
|-- app/                        # Application module
|   |-- HanimeApplication.kt    # @HiltAndroidApp entry, LocaleHelper wrapping
|   |-- MainActivity.kt         # @AndroidEntryPoint, NavHost, edge-to-edge
|   |-- ImageHttpClient.kt      # Dedicated OkHttpClient for images (UA, hotlink referer)
|   |-- ShareReceiverActivity.kt # Share-text and hanime:// deep link entry
|   |-- navigation/             # Route constants, NavHost, system bar visibility
|   |-- service/                # DownloadService (foreground), PrivacyTileService (QS tile)
|   |-- ui/
|   |   |-- theme/              # HanimeTheme (MD3 color scheme, typography, press feedback)
|   |   |-- components/         # BottomNav / NavRail / quick-actions host
|   |   |-- onboarding/         # First-run onboarding
|   |   `-- viewmodel/          # Shared ViewModels
|   `-- res/                    # App resources (icons, notification channel, FileProvider)
|
|-- core/                       # Foundation layer (pure Android library, no business logic)
|   |-- common/                 # AppLogger, LocaleHelper, extensions
|   `-- ui/                     # Shared UI: MD3 palette, strings in 4 languages, design tokens
|                               #   (UiConfig / UiConfigStore / UiPreset / HomeSectionConfig),
|                               #   window info, shared components (cards, thumbnails, settings groups)
|
|-- data/                       # Data layer (network, parsing, persistence)
|   |-- backup/                 # BackupManager (zip export/import, conflict policy, snapshots, checksums)
|   |-- cache/                  # In-memory and on-disk caches for home, detail and comic data
|   |-- cookie/                 # HCookieJar (thread-safe, expiry cleanup)
|   |-- di/                     # Hilt modules: database / preferences / cache / repository bindings
|   |-- download/               # DownloadManager (chunked parallel, gating, bitmap resume, rate limit)
|   |-- local/                  # Room: FavoriteDatabase (v10, 9 migrations), 11 DAOs, entities
|   |-- parser/                 # HTML parsers (home / search / detail / comic / download / playlist / author / subscription / comment / account)
|   |-- playlist/               # Site playlist sync with offline outbox
|   |-- preferences/            # Preferences (SharedPreferences + StateFlow)
|   |-- remote/                 # NetworkService (OkHttp + Hilt singleton + HCookieJar), Cloudflare challenge
|   |-- repository/             # *RepositoryImpl classes implementing the domain contracts
|   `-- update/                 # GitHub Releases version check with APK signature verification
|
|-- domain/
|   `-- model/                  # Pure Kotlin: domain models + repository contracts, no Android dependencies
|
|-- feature-*                   # Feature modules, each with its own screen and ViewModel
|   |-- home/                   # Home feed
|   |-- search/                 # Search and filters
|   |-- detail/                 # Video detail + ExoPlayer
|   |-- download/               # Download manager and batch selection
|   |-- profile/                # Profile, login, favorites, history, subscriptions
|   |-- comic/                  # Comic home, tag / artist directories, detail and reader
|   `-- settings/               # Settings, customization, diagnostics, about, author page
|
`-- baselineprofile/            # Baseline Profile generation and Macrobenchmarks
```

## Architecture

### MVVM with unidirectional data flow

```
View (Compose) --> ViewModel (StateFlow) --> Repository --> NetworkService / Database
```

- **View**: declarative Compose UI, subscribing through `collectAsStateWithLifecycle`
- **ViewModel**: owns `StateFlow` / `MutableStateFlow`, runs business logic, performs network work on `Dispatchers.IO`
- **Repository**: single source of truth across network and local database
- **Model**: plain data classes defined in `:domain:model`

### Modularization

The project is split into 13 Gradle modules with one-way dependencies; `feature-*` modules never depend on each other:

```
feature-* --> core:ui --> core:common
    |             |
    v             v
  data ------> domain:model
```

## Build and run

### Requirements

- JDK 21 (required by AGP 9.x; source compatibility is Java 11)
- Android Studio with AGP 9.x support
- Kotlin 2.4.21

### Commands

The APK ships only `arm64-v8a` and `armeabi-v7a` native libraries; x86 is dropped because the ASR and translation engines carry one `.so` per ABI, which doubles the payload for emulator-only targets. Native libraries and dex are compressed in the archive and extracted at install time, leaving a release APK of about 29 MB.

```bash
# Debug build
./gradlew assembleDebug

# Release build
./gradlew assembleRelease

# Unit tests
./gradlew testDebugUnitTest
```

### Tests

```bash
./gradlew testDebugUnitTest                             # all modules
./gradlew :data:testDebugUnitTest --tests "*Parser*"    # parser layer only
```

Unit tests live in each module's `src/test`. Parser regression tests read real page captures from `data/src/test/resources/fixtures/` (see the `README.md` in that directory) through the classpath, so they need neither network access nor files outside the repository and behave the same on a fresh clone. When the site changes, re-capture the page over the existing file and let the assertions point at the difference.

---

## Contributing and support

Feedback, feature suggestions and pull requests are all welcome.

- Read [CONTRIBUTING.md](CONTRIBUTING.md) before sending code: module dependency direction, four-locale strings, fixture rules and commit conventions are documented there.
- Version history lives in [CHANGELOG.md](CHANGELOG.md); participation is governed by [CODE_OF_CONDUCT.md](CODE_OF_CONDUCT.md).

### Reporting issues

- Search [existing issues](../../issues) first to avoid duplicates
- Pick the matching issue template and include:
  - Steps to reproduce, expected and actual behavior
  - App version, Android version and device model
  - Relevant logs (at `filesDir/hanime_app.log`) or screenshots
- For non-public or security-related reports, use a [Security Advisory](../../security/advisories/new)

### Sending pull requests

1. Fork the repository and create a branch: `git checkout -b feat/your-feature` or `fix/your-bugfix`
2. Follow the existing code style and the MVVM + multi-module conventions
3. If the change touches networking or parsing, add or update unit tests
4. Prefer Conventional Commit titles (`feat:` / `fix:` / `docs:` / `refactor:` …)
5. Link the related issue and describe what changed and how you tested it
6. Wait for review and push follow-up commits to the same branch

### Supporting the project

If this project helps you, a star means a lot.

You can also help by:

- Opening issues with concrete suggestions
- Translating or proofreading the four locales (Simplified Chinese / Traditional Chinese / English / Japanese)
- Sending pull requests for bugs and features

---

## License

Licensed under the [GNU General Public License v3.0](LICENSE).

You are free to use, study, modify and redistribute this software. If you distribute it or a derivative work, you must also release the complete source under GPLv3 and keep the original copyright notice and license text.

## Acknowledgements

Built with these open source projects:

- [Android Gradle Plugin](https://developer.android.com/build/releases/gradle-plugin) - Apache 2.0
- [Kotlin](https://kotlinlang.org) - Apache 2.0
- [Jetpack Compose](https://developer.android.com/jetpack/compose) - Apache 2.0
- [Media3 ExoPlayer](https://developer.android.com/media/media3) - Apache 2.0
- [OkHttp](https://square.github.io/okhttp) - Apache 2.0
- [Jsoup](https://jsoup.org) - MIT
- [Coil 3](https://coil-kt.github.io/coil) - Apache 2.0
- [Room](https://developer.android.com/jetpack/androidx/releases/room) - Apache 2.0
- [Navigation Compose](https://developer.android.com/jetpack/compose/navigation) - Apache 2.0
- [Lifecycle](https://developer.android.com/jetpack/androidx/releases/lifecycle) - Apache 2.0
- [KSP](https://kotlinlang.org/docs/ksp-overview.html) - Apache 2.0

## Disclaimer

This project is for learning and research only. It does not host any video content; all content comes from third-party websites. Use it at your own risk. The author is not liable for any direct or indirect loss caused by using this software. Please comply with local laws and regulations.

The app bundles no third-party analytics, advertising or crash-reporting SDK: favorites, history, settings and watch statistics stay on the device, account cookies are stored through `EncryptedSharedPreferences`, and logs are written to the app-private directory only. The single outbound request outside the site itself is the GitHub Releases update check.
