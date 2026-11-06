# FocusGuard

A strict self-control app for Android. It helps you spend less time on your phone and more on what matters.
It is meant to be installed on your **own** phone, with your agreement.

| Home | Tasks | Focus | Time windows | Websites | Focus Home | Themes |
|---|---|---|---|---|---|---|
| ![Home](docs/screenshots/home.png) | ![Tasks](docs/screenshots/tasks.png) | ![Focus](docs/screenshots/focus.png) | ![Time windows](docs/screenshots/time-windows.png) | ![Websites](docs/screenshots/websites.png) | ![Focus Home](docs/screenshots/focus-home.png) | ![Themes](docs/screenshots/themes.png) |

*Screenshots are rendered from the real screens on the JVM (see "Screenshots" below), with sample data.*

## What it does
- **Home**: a task calendar (tasks as rows, the last 7 days as columns) above today's score, check-in streak, tasks done and screen time.
- **Tasks**: a to-do list with up to 3 starred priorities a day and a **Repeat every day** switch for habits. Unfinished tasks carry over. A morning plan reminder and an evening check-in.
- **Focus**: set a timer and choose the apps you need. Everything else is closed. **Phone, Camera and your home screen are never blocked.**
  The **Focus Home** screen shows only your allowed apps, Phone and Camera while the session runs. Strict mode can't be ended without the partner PIN.
- **Apps**: **Apps** are closed on launch and uninstalled when installed. **Limits** cap minutes per app. **Windows** let an app run only at set hours (for example 18:00 to 19:00) and close it afterwards. **Websites** blocks sites in browsers: pick a popular group (social media, video, feeds and memes) or type any site. Subdomains are covered.
- **More**: progress charts, nine themes (dark and light), a how-to guide, and Protection and setup.
- **Protection**: the partner PIN (a friend types it so you never know it), device-admin self-protection, and an in-app **Remove FocusGuard** button.

## Install
Build with `./gradlew assembleDebug`, copy `app/build/outputs/apk/debug/app-debug.apk` to the phone and open it (allow "install unknown apps").
Send the file by Drive, USB or a zip, not by WhatsApp, which can corrupt APKs.
Then open **More > Protection and setup** and turn on Accessibility, Device admin, Usage access and Notifications.

## Maximum strength (optional)
On a phone with no accounts, run `adb shell dpm set-device-owner com.focusguard/.AdminReceiver`, then add your accounts back.
This also suspends blocked apps, disables safe mode, factory reset, force-stop and clock changes, and removes blocked installs silently.
To undo it, use **Remove FocusGuard** in the app.

## How to remove FocusGuard
- **In the app:** More > Protection and setup > Remove FocusGuard. It needs the partner PIN, or a 30 minute wait if no PIN is set,
  and is refused during a focus session.
- **From a computer** (not for Device Owner mode): `adb shell dpm remove-active-admin com.focusguard/.AdminReceiver`, then uninstall as normal.
- Protection of the Settings pages only starts once device admin is active, so setting FocusGuard up is never blocked.

## Honest limits
- Website blocking reads the browser's address bar (Chrome, Firefox, Edge, Brave, Samsung Internet, Opera, DuckDuckGo and others). A site opened inside another app's built-in page view, or in a browser whose address bar can't be read, is not covered. Use app blocking for those apps.
- Without Device Owner, safe mode, adb or a factory reset can still get around FocusGuard.
- Changing the phone's clock can reset a daily limit, unless Device Owner mode is on.
- Preinstalled system apps (e.g. YouTube on many phones) can't be uninstalled. They are blocked on launch instead.
- Limit timing comes from Accessibility events (cross-checked with Android's usage stats), so it can be off by a few seconds.
- Some manufacturers kill background services. Exempt FocusGuard from battery optimisation if blocking stops.
- The uninstall auto-confirm matches English button text ("OK", "Uninstall", "Delete").

## Development
```
export ANDROID_HOME=/path/to/android-sdk
./gradlew testDebugUnitTest lintDebug assembleDebug
```
Core rules (`Policy`, `ScreenRules`, `Windows`, `CalendarGrid`, `Tasks`, `Limits`, `Essentials`, `Themes`, `Pin`, `Schedule`, `Streaks`) are plain Kotlin and unit-tested in `app/src/test`.

### Screenshots
`./gradlew recordRoborazziDebug` renders the real screens with Robolectric and Roborazzi into `app/build/screenshots`.
These tests are skipped in a normal `test` run. The first run downloads the Robolectric Android 14 jar.
