<p align="center">
  <img src="docs/brand/icon.png" width="128" height="128" alt="FocusGuard's red panda icon">
</p>

<h1 align="center">FocusGuard</h1>

<p align="center">Blocks distracting apps and websites on Android, uses almost no battery, and never locks you out of your own phone.</p>

## Features

- **Block lists:** 50 services (every version of each app, plus its websites) or any installed app, always or on a schedule.
- **Websites in every browser and app:** an on-device DNS filter that runs as a local VPN for DNS lookups only. An optional family filter (Cloudflare, CleanBrowsing or AdGuard) blocks adult sites too.
- **Focus sessions and daily limits:** block your lists, or allow only chosen apps, for a while. Lists can cap time, opens or allowed hours each day.
- **Locks with a guardian:** keep lists from being loosened until a set time. A friend or parent holds a 6-digit code in any authenticator app, and the emergency exit works without them.
- **Exam mode:** lock distractions until a date, optionally uninstall apps, and reinstall them from the Exam Vault afterwards.
- **Tamper guard:** during a protected lock, FocusGuard's own uninstall, App info and Accessibility pages are covered. Nothing else is touched.
- **Held notifications (optional):** notifications from blocked apps wait until the block ends. They are never deleted.

Everything runs on the phone. There is no account and no server.

| Today | Blocks | Block screen | Focus | Websites | Guard |
|---|---|---|---|---|---|
| ![](docs/screenshots/readme/today.png) | ![](docs/screenshots/readme/blocks.png) | ![](docs/screenshots/readme/block-screen.png) | ![](docs/screenshots/readme/focus.png) | ![](docs/screenshots/readme/websites.png) | ![](docs/screenshots/readme/guard.png) |

## Install

Download `FocusGuard-v*.apk` from [GitHub Releases](https://github.com/nandhu-44/FocusGuard/releases) and open it on your phone. FocusGuard needs Android 8.0 or later. Its package name is `com.focusguard.app`, so it installs alongside the older FocusGuard app (`com.focusguard`) if you still have it.

On Android 13 and later, Android holds back the accessibility service of an app installed from a file: open FocusGuard's App info, tap ⋮, then **Allow restricted settings**. FocusGuard walks you through it.

## Build

You need JDK 21 and an Android SDK with `platforms;android-36`.

```bash
./gradlew :core:test :app:testDebugUnitTest :app:assembleDebug
```

The APK is written to `app/build/outputs/apk/debug/`. `core/` holds the pure Kotlin logic and `app/` the Android UI and services. [CONTRIBUTING.md](CONTRIBUTING.md) has the rest.

## Docs

[Changelog](CHANGELOG.md) · [Contributing](CONTRIBUTING.md) · [Security](SECURITY.md)

## License

[PolyForm Noncommercial License 1.0.0](LICENSE). FocusGuard is source-available: free to use, fork, and modify for personal and noncommercial use. Commercial use needs written permission from the author. See [NOTICE](NOTICE).
