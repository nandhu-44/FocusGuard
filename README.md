# FocusGuard

A strict self-control app for Android. It is meant to be installed on your own phone, with your agreement.

## What it does
- **Blocklist**: blocked apps are sent home when opened. If one gets installed, it is uninstalled automatically.
  Play Store pages and search results for a blocked app are bounced too.
- **Focus sessions**: set a timer and pick the allowed apps. The launcher, phone and keyboard are always allowed.
  **Strict** sessions can't be ended early without the partner PIN.
- **Daily check-in**: a notification and screen open at your chosen time. It logs focus rating, goal done, a note and
  real screen time, and tracks your streak. An optional gate blocks other apps until you've checked in.
- **Daily app limits** (Apps tab): e.g. 30 min of Instagram a day, then it is sent home until tomorrow. A warning appears
  with 5 minutes left. Tightening a limit is instant; raising or removing one needs the partner PIN (or a 24 hour wait).
- **Tasks** (Today tab): a to-do list with up to 3 starred priorities a day, unfinished tasks carried over with a counter,
  and a **daily routine** of recurring items that reappear every morning. A "plan your day" reminder fires at a set time,
  and a Focus button starts a session for a task.
- **Progress dashboard**: screen time, focus minutes, streaks, tasks done and limits reached.
- **Self-protection**: opening Settings screens that show FocusGuard (uninstall, force stop, accessibility, device admin)
  sends you home, unless you've unlocked them with the partner PIN. A device admin also blocks normal uninstall.
- **Partner PIN**: have a friend type it so you never know it.

## Install
`FocusGuard-debug.apk` is a debug build. Copy it to the phone and open it (allow "install unknown apps"),
or run `adb install FocusGuard-debug.apk`. Then open the **Setup** tab and enable everything shown.

## Maximum strength (optional)
On a phone with no accounts, run `adb shell dpm set-device-owner com.focusguard/.AdminReceiver`, then add your accounts back.
This also suspends blocked apps, disables safe mode, factory reset and force-stop, and removes blocked installs silently.
To undo it, use **Remove FocusGuard** in the Setup tab (it gives up Device Owner itself).

## Honest limits
- Changing the phone's clock can reset a daily app limit, unless Device Owner mode is on (it blocks clock changes).
- Limit timing comes from Accessibility events (cross-checked with Android's usage stats), so it can be off by a few seconds.
- Without Device Owner, someone who really wants out can use safe mode, adb, or a factory reset.
- Preinstalled system apps (e.g. YouTube on many phones) can't be uninstalled. They are blocked on launch instead.
- Some manufacturers kill background services. Exempt FocusGuard from battery optimisation if blocking stops.
- Screen text matching is in English. Other languages should still work for the app name, but the
  uninstall-confirm buttons ("OK", "Uninstall", "Delete") are matched by English text.

## Build
```
export ANDROID_HOME=/path/to/android-sdk
./gradlew testDebugUnitTest lintDebug assembleDebug
```
Core rules (`Policy`, `ScreenRules`, `Pin`, `Schedule`, `Streaks`) are plain Kotlin and unit-tested in `app/src/test`.

## How to remove FocusGuard
- **In the app:** Setup tab, then **Remove FocusGuard**. It needs the partner PIN, or a 30 minute wait if no PIN is set.
  It switches off blocking, device admin and Device Owner, then opens the uninstall screen. It is refused during a focus session.
- **From a computer** (not for Device Owner mode): `adb shell dpm remove-active-admin com.focusguard/.AdminReceiver`, then uninstall as normal.
- Protection of the Settings pages only starts once device admin is active, so setting FocusGuard up is never blocked.
