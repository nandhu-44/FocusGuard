<p align="center">
  <img src="docs/brand/icon.png" width="128" height="128" alt="FocusGuard's red panda icon">
</p>

<h1 align="center">FocusGuard</h1>

<p align="center">A lightweight Android app that keeps you focused: block distracting apps and websites system-wide, lock in for focus sessions or exams, and pair with a friend or parent for accountability.</p>

<p align="center"><b>Android-only · Native Kotlin · 100% on-device · Source-available</b></p>

<p align="center"><a href="https://nandhu-44.github.io/FocusGuard/">Website</a> · <a href="https://nandhu-44.github.io/FocusGuard/start.html">Get started</a> · <a href="https://github.com/nandhu-44/FocusGuard/releases/latest">Download</a></p>

## Features

- **Block lists:** 50 curated services (every app variant plus its websites) or any installed app, active always, on a weekly schedule, or with daily limits on time, opens, and allowed hours.
- **System-wide website blocking:** an on-device DNS filter that blocks distracting domains across every browser and app, with optional strict mode and family filters (Cloudflare, CleanBrowsing, or AdGuard).
- **Focus sessions & Exam mode:** start a focus session (block lists or allow-only mode) or lock in until an exam date, with guided app uninstalls and one-tap reinstalls from the Exam Vault afterward.
- **Guardian locks:** keep strict rules locked until your timer ends. Pair a trusted friend or parent using any authenticator app (plus an optional PIN) for timed breaks or early unlocks, alongside a built-in timed emergency exit.
- **Lock protection:** during a protected lock, a separate FocusGuard Protection switch shields FocusGuard's uninstall prompts (including the one on your home screen), App info, and Accessibility screens, then turns itself off when the lock ends. An optional uninstall shield makes Android refuse to uninstall FocusGuard from anywhere until then.
- **Held notifications & Insights:** optionally hold notifications from blocked apps until your block ends, and track daily screen time, opens, and blocks right on your device.

Everything runs locally on your phone with no account, no tracking, and no servers.

| Today | Blocks | Block screen | Focus | Websites | Guard |
|---|---|---|---|---|---|
| ![](docs/screenshots/readme/today.png) | ![](docs/screenshots/readme/blocks.png) | ![](docs/screenshots/readme/block-screen.png) | ![](docs/screenshots/readme/focus.png) | ![](docs/screenshots/readme/websites.png) | ![](docs/screenshots/readme/guard.png) |

## Built for Android

FocusGuard is made for Android alone, natively in Kotlin. Working directly with Android's accessibility and VPN services lets it enforce blocks at the system level, across every app and browser. It also keeps the app small and quick: about a 2 MB download, with no cross-platform layer, no web views and nothing running on a server. It wakes only when something happens, like switching apps, a website lookup or a rule changing, and otherwise stays out of your way.

If there's enough interest, FocusGuard may become fully open source and come to Windows, macOS and iOS too.

## Install

Download `FocusGuard-v*.apk` from [GitHub Releases](https://github.com/nandhu-44/FocusGuard/releases) and open it on your phone. FocusGuard requires Android 8.0 or later.

**Known issue with UPI and payment apps:** some payment and banking apps (such as Google Pay and super.money) block access or refuse payments while any third-party Accessibility service is enabled, even though FocusGuard's app blocker only sees which app opens and never reads your screen. Until a non-Accessibility option is ready, use another UPI app or turn FocusGuard's Accessibility switches off (Google Pay also requires a phone restart afterward).

On Android 13 and later, sideloaded apps need one extra tap to enable Accessibility: open FocusGuard's App info, tap ⋮, then **Allow restricted settings**. FocusGuard guides you through it during setup.

The [Get started guide](https://nandhu-44.github.io/FocusGuard/start.html) covers each setup step, keeping FocusGuard running on Samsung, Xiaomi, OnePlus and other phones, and verifying your download.

## Build

You need JDK 21 and an Android SDK with `platforms;android-36`.

```bash
./gradlew :core:test :app:testDebugUnitTest :app:assembleDebug
```

The APK is written to `app/build/outputs/apk/debug/`. `core/` holds the pure Kotlin logic and `app/` the Android UI and services. [CONTRIBUTING.md](CONTRIBUTING.md) has the rest.

## Docs

[Website](https://nandhu-44.github.io/FocusGuard/) · [Guide](https://nandhu-44.github.io/FocusGuard/guide.html) · [FAQ](https://nandhu-44.github.io/FocusGuard/faq.html) · [Changelog](CHANGELOG.md) · [Contributing](CONTRIBUTING.md) · [Security](SECURITY.md)

## License

[PolyForm Noncommercial License 1.0.0](LICENSE). FocusGuard is source-available: free to use, inspect, fork, and modify for personal and noncommercial use.

FocusGuard exists to keep focus tools free, local, and private, with no subscriptions, ads, or tracking. The code is public so anyone can audit or customize it, while the noncommercial license prevents third parties from repackaging and selling it. Commercial use requires written permission from the author. See [NOTICE](NOTICE).
