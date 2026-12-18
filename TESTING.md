# Testing FocusGuard on a phone

These checks cover what the automated tests can't: real payment apps, real OEM battery managers and real networks. Run them on the release APK, installed from a file the way users install it.

Before you start:
- Note the phone model, Android version and FocusGuard version (shown on Settings, About).
- Keep a second block list handy with one app you can open freely, such as a game.
- Turn on USB debugging if you want logs: `adb logcat -s FocusGuard`.

When something fails, write down the steps, what you expected, what happened, and attach the diagnostics report from Settings, Diagnostics.

## 1. Payment apps with Payment-app friendly blocking

1. Fresh install. In onboarding pick **Payment-app friendly, uses Usage access**.
2. Allow Usage access, then Allow opening the block screen. On Android 13 and later, check the "Restricted setting" help appears if a switch is greyed out, and works.
3. Leave FocusGuard's Accessibility switches off. Restart the phone once.
4. Open Google Pay. It opens with no Accessibility warning. Make a small payment or a balance check.
5. Repeat with super.money and any other UPI or banking app on the phone.
6. Block one of those apps in a list, open it, and check the block screen appears within about a second. Unblock it again.

Pass: every payment app works with FocusGuard installed and blocking.

## 2. App blocking in Usage access mode

1. Add a list with Instagram (or any app) set to Always. Open the app from the home screen, from recents and from a notification. The block screen appears each time, within about a second.
2. Open the app, then turn the screen off and on and unlock. The block screen comes back.
3. Restart the phone and do not open FocusGuard. Open the blocked app. It is still blocked.
4. In Settings, Apps, FocusGuard, revoke Display over other apps. Open the blocked app. An "(app) is blocked" notification appears instead, and Settings, App blocker says the block screen was held back.
5. Revoke Usage access. Today and Settings, App blocker show that app blocking is off, and the Health card offers to fix it.
6. Lock the phone, wait a minute, then unlock with your fingerprint or face. Open the blocked app. It is blocked again. Repeat with a swipe unlock, if your phone allows one.
7. Open the blocked app, then press Home on the block screen and open the app again from Recents. It is blocked every time, not just the first.
8. Battery: leave the phone idle overnight with the screen off. Next morning, check Settings, Battery, FocusGuard is near zero. The "App blocking is on" notification is silent and minimised.

## 3. Switching engines

1. In Settings, App blocker, switch from Accessibility to Usage access. FocusGuard's Accessibility service turns itself off, and Settings says so. Blocking keeps working.
2. Switch back. FocusGuard asks to turn Accessibility on, and blocking keeps working once it is.
3. Start a protected lock while on Accessibility, then try to switch to Usage access. FocusGuard says this loosens the lock and asks for the guardian code or emergency exit.

## 4. Custom DNS

1. Fresh install of 1.4.0 with a family filter on, then install 1.5.0 over it. Websites shows a one-time notice, and Custom DNS shows the same servers.
2. Enter a server name instead of an IP address. FocusGuard explains it needs an IP address.
3. Enter the IP address of a DNS server you trust, such as your router's, save, and browse. Blocked sites stay blocked and other sites load.
4. Tap Use network DNS. Browsing still works.
5. Join a Wi-Fi network with a sign-in page (a cafe or hotel). The sign-in page opens, Websites says FocusGuard is using the Wi-Fi's DNS until you sign in, and after signing in, the custom DNS is used again.
6. Turn on Strict mode with a custom server set. Sites still load, and FocusGuard's own lookups are not blocked.
7. Switch between Wi-Fi and mobile data a few times. The internet never stays broken for more than a few seconds.

### Encrypted DNS (DNS-over-TLS)

1. Choose **Encrypted**, enter a DNS-over-TLS server name you trust, leave the IP field empty, save and browse. Sites load, and blocked sites stay blocked.
2. Enter an IP address in the server name field. FocusGuard says the name goes there and the addresses go in the field below.
3. Add the server's IP addresses too, save, and browse again. Sites still load.
4. Turn on Strict mode. Sites still load, so FocusGuard's own encrypted connection and its lookup of the server name are never blocked.
5. Join a network that blocks port 853, or enter a name with no DNS-over-TLS server behind it. Websites says FocusGuard can't reach the server and that websites won't load until it connects. Switch to Standard or tap Use network DNS, and browsing comes back.
6. Join a Wi-Fi network with a sign-in page. The sign-in page still opens.
7. Leave the phone idle for a minute, then check Settings, Diagnostics. It says encrypted DNS is on, and the server name is not in the report.

## 5. Today, Blocks and Focus

1. Today shows small chips for what's on. Tap one to open its settings. Tap What's on for the full list. Start Focus and Exam mode are visible without scrolling on a small phone.
2. Blocks: create a list from each template. Their apps are the ones installed on the phone.
3. A list with a 30 minute limit shows a bar that fills as you use the app, and says when it's used up.
4. Add a reminder note to a list. The block screen shows the note and how many times you've been stopped today.
5. Focus: save a preset, rename it, delete it. Start one and check the countdown ring and the small buzz when you hold to start and stop.

## 6. Quick Settings tile

1. Add the Focus tile to Quick Settings.
2. With no preset, tapping it starts a session with your last focus setup. With presets, it starts the first one. The tile shows the time left, and tapping it again opens the running session.
3. With a locked preset, tapping it opens FocusGuard instead of starting a lock straight from the tile.

## 7. Accessibility mode still works

Repeat section 2, steps 1 to 3, with **Instant, uses Accessibility**. Then start a protected lock and check FocusGuard Protection guards its uninstall prompt, App info and Accessibility page, and turns itself off when the lock ends.

## 8. Official build

Settings, About shows "Official build" on an APK from GitHub Releases, and "Unofficial build" on one you built yourself or got anywhere else. The Diagnostics report starts with the same words.

## Tested phones

Add a row after each real-phone run of sections 1, 2 and 4. Note anything that needed an extra setting.

| FocusGuard | Phone | Android | Engine | Result | Notes |
|---|---|---|---|---|---|
