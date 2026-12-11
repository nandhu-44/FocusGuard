# Security policy

## Supported versions

Security fixes go into the latest release from [GitHub Releases](https://github.com/nandhu-44/FocusGuard/releases). Please update before reporting.

| Version | Supported |
| --- | --- |
| 1.x (latest) | Yes |
| The older FocusGuard app (`com.focusguard`) | No |

## Reporting a vulnerability

Please **don't open a public issue**. Report it privately through [GitHub's private vulnerability reporting](https://github.com/nandhu-44/FocusGuard/security/advisories/new) instead.

Include what you found, how to reproduce it, the FocusGuard version, and your phone model and Android version. You should get a reply within a few days. Once a fix is released, the advisory is published and you are credited unless you prefer otherwise.

## What counts

FocusGuard runs an accessibility service, an optional notification listener and an on-device DNS filter: a local VPN that carries DNS lookups only. Nothing is meant to leave the phone. Things we especially want to hear about:

- Any data leaving the phone: block lists, usage, DNS lookups or anything else
- Another app being able to start, stop or reconfigure FocusGuard's services, read its data, or make it block or unblock something
- The DNS filter carrying anything other than DNS, or a crafted packet crashing it or the phone's networking
- Anything that can softlock a phone. With no lock running, FocusGuard must never stop you from opening Settings or uninstalling it
- Ending or loosening a lock without the guardian's code, the recovery code or the emergency wait, or trying codes faster than the rate limits allow

Getting around a block in ways FocusGuard documents as out of reach (safe mode, adb, a factory reset, another VPN, strict Private DNS) is not a vulnerability. Other ways around a block are welcome as normal issues.
