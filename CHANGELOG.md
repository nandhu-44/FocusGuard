# Changelog

All notable changes to FocusGuard. Each version has a [GitHub release](https://github.com/nandhu-44/FocusGuard/releases) with a signed APK.

## v1.5.1: Encrypted Custom DNS

_Released 2026-12-17_

#### Changes
- **Encrypted DNS:** Custom DNS can now use DNS-over-TLS. Choose Encrypted, enter the server's name, and FocusGuard sends every lookup you haven't blocked over an encrypted connection on port 853, after checking the server's certificate. You can add its IP addresses too, so the name never has to be looked up. Blocking still happens on your phone first, and Wi-Fi sign-in pages still use the network's DNS until you're signed in.
- **Official build check:** Settings, About and the Diagnostics report say whether this copy of FocusGuard is an official build, signed with the same certificate as every GitHub release.

#### Fixes
- **Payment-app friendly blocking keeps working after you unlock:** on some phones, including Samsung, app blocking could stop after the screen turned off and on, so a blocked app opened freely. It now starts again on every unlock, checks again shortly after the screen comes on, and also starts again when you open FocusGuard.
- **Blocked apps stay blocked:** if your phone doesn't let the block screen open, or you come back to a blocked app another way, FocusGuard notices the app is still in front and blocks it again. The block screen also closes itself when you leave it, so it never lingers in the background.
- **Notifications for Payment-app friendly blocking:** setting it up now asks for notifications, so Android can show that blocking is on and FocusGuard can tell you if your phone held back the block screen. Diagnostics shows whether blocking is running, checking, and allowed to notify.
- **Encrypted DNS is steadier:** a dead connection is replaced instead of kept open, a stale one is retried once, oversized or broken replies can't stall it, and switching servers or joining a Wi-Fi sign-in page no longer shows the wrong warning.
- **Clearer uninstall shield wording:** with no lock running, Lock protection now says you can still turn the shield off and uninstall FocusGuard any time.

#### Improvements
- **Clear warnings:** if the encrypted DNS server can't be reached from your network, Website blocking says so and shows how to get back online. During a lock, it says how to change it or suggests another network.
- **Docs:** the contributing guide describes both ways of blocking apps and Custom DNS, and the license notice carries PolyForm's required notice line.

## v1.5.0: Works with payment apps

_Released 2026-12-16_

#### Changes
- **Payment-app friendly app blocking:** a new way to close blocked apps that doesn't use Accessibility at all. It uses Usage access to see which app is open, and Display over other apps only so the block screen can open on top. FocusGuard never draws over other apps. Choose it in onboarding or in Settings under App blocker. Google Pay, super.money and other UPI apps that refuse to work while any Accessibility service is on should work with it. Accessibility stays available and is still the only way to protect FocusGuard's own settings during a lock.
- **Custom DNS:** website blocking can send lookups for sites you haven't blocked to a DNS server you choose, by IP address. If you used a family filter before, FocusGuard moves it over to the same servers and tells you once. On a Wi-Fi sign-in page, FocusGuard uses the network's own DNS until you're signed in.
- **No more fallback DNS:** if a network has no DNS servers yet, FocusGuard waits for them instead of sending lookups elsewhere.

#### Improvements
- **Status chips on Today:** what's on shows as small chips under the main card, and "What's on" opens the full list. Focus and Exam mode sit higher, so they fit on small phones.
- **Limit bars:** each list with a time limit shows how much of today's limit is used, and says when it's used up.
- **Templates:** start a new list from Night wind-down, Study hours or Social limit, filled in with the apps you have installed.
- **Reminder notes:** add a short note to a list, and the block screen shows it, along with how many times you've been stopped today.
- **Focus presets:** save up to four focus setups and start them with one tap. The session shows a countdown ring, and holding to start or stop gives a small buzz.
- **Focus tile:** a Quick Settings tile starts your first preset or opens the running session.

## v1.4.0: Payment apps and FocusGuard Protection

_Released 2026-12-14_

#### Fixes
- **Payment apps:** FocusGuard's app blocker no longer asks Android for permission to read the screen. It only sees which app opens. Payment apps like Google Pay, which refuse payments while an app that can read the screen is on, should work again. Google Pay may need one phone restart.

#### Changes
- **FocusGuard Protection:** lock protection now runs as its own Accessibility switch. After you start a protected lock, FocusGuard takes you to switch it on, and it turns itself off when the lock ends. Today reminds you while a protected lock is waiting for it.
- **Uninstall shield:** trying to turn the shield off during a protected lock brings up the lock screen, even before FocusGuard Protection is on.
- **Locked focus sessions** keep Strict mode on, and no longer ask for lock protection.

## v1.3.0: Clearer controls

_Released 2026-12-14_

#### Improvements
- **Everything that's on, in one place:** Today lists what you've switched on, like block lists, website blocking, hidden notifications, the uninstall shield, Always-on VPN and your guardian. Tap one to change it or turn it off.
- **The way out is where you locked:** a running lock shows on Blocks with its lock options, and Blocks links to website blocking settings.
- **Locks say what they keep on:** before a lock starts, it lists what stays on until it ends, such as Strict mode and FocusGuard's protection, and how to end it early. Locking a focus session says the same.
- **Tidier Settings:** grouped into Blocking and Locks and protection, with a Lock protection status that matches what's actually on, and steps to turn Always-on VPN off.
- **Less clutter:** Today drops the goal label and the duplicate Block apps tile, and gains a Websites tile.

#### Fixes
- **Paused lists stay paused:** starting a lock or a "Block my lists" focus session no longer switches on, or blocks, lists you paused. A paused list is only included if you tick it, and both screens say what that will do.

## v1.2.0: Uninstall shield

_Released 2026-12-14_

#### New
- **Uninstall shield:** an optional switch in Settings → Lock protection, also offered when you start a protected lock. While the lock runs, Android won't uninstall FocusGuard from anywhere, including app stores and app managers. It uses Device Admin with no extra powers, and it turns itself off when the lock ends.
- **Home screen protection:** during a protected lock, the uninstall prompt from your home screen is covered too, not just the ones in Settings.

## v1.1.0: Bottom bar fixes

_Released 2026-12-14_

#### Fixes
- **Bottom bar icons:** every tab keeps the same outlined icon when it's selected, so no icon swells, or stays unchanged, as you switch tabs. The highlight and colour still show where you are.
- **Bottom bar labels:** labels stay on one line and on one baseline, even with a large system font on a narrow phone.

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
- Requires Android 8.0 or later.
- Licensed under the [PolyForm Noncommercial License 1.0.0](LICENSE).
