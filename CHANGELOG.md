# Changelog

All notable changes to FocusGuard. Each version has a [GitHub release](https://github.com/nandhu-44/FocusGuard/releases) with a signed APK.

## v1.0.0: First release

_Released 2026-12-11_

#### New
- **Block lists:** 50 services (every version of each app, plus its websites) or any installed app, always, on a schedule, or with daily limits on time, opens and hours.
- **Websites in every browser and app:** an on-device DNS filter that runs as a local VPN for DNS lookups only, with a strict mode and an optional family filter (Cloudflare, CleanBrowsing or AdGuard).
- **Focus sessions:** block your lists, or allow only chosen apps, for a set time.
- **Locks with a guardian:** keep lists from being loosened until a set time. A friend or parent holds a 6-digit code in any authenticator app, and the emergency exit always works without them.
- **Exam mode:** lock distractions until a date, optionally uninstall apps, and reinstall them from the Exam Vault afterwards.
- **Tamper guard:** during a protected lock, FocusGuard's own uninstall, App info and Accessibility pages are covered. Nothing else is touched.
- **Held notifications (optional):** notifications from blocked apps wait until the block ends. They are never deleted.
- **Red Panda theme:** dark and light, with optional wallpaper colors.
- **Insights and diagnostics:** screen time, opens and blocks counted on the phone, and a report to share that holds no secrets or personal data.

#### Notes
- Needs Android 8.0 or later. The package name is `com.focusguard.app`, so it installs alongside the older FocusGuard app (`com.focusguard`) if you still have it.
- Licensed under the [PolyForm Noncommercial License 1.0.0](LICENSE).
