# Contributing to FocusGuard

Thanks for helping! Bug reports, phone test results, ideas, docs fixes and code are all welcome. This guide covers how the project is put together and what a good change looks like.

## Ways to help

- **Ask a question or share an idea** in [Discussions](https://github.com/nandhu-44/FocusGuard/discussions).
- **Report a bug** with the [bug report form](https://github.com/nandhu-44/FocusGuard/issues/new?template=bug_report.yml). Include your FocusGuard version, phone, Android version and, if you can, a log.
- **Suggest a feature** with the [feature request form](https://github.com/nandhu-44/FocusGuard/issues/new?template=feature_request.yml). Describe the problem you are trying to solve, not only the solution.
- **Test on your phone.** Try blocking, locks and website blocking on your own phone and report what you find. Results from different brands (Samsung, Xiaomi, OnePlus, Oppo, Vivo and others) are especially useful, because they change Settings and battery behaviour.
- **Pick up an issue.** Look for the `good first issue` and `help wanted` labels. Comment on the issue before starting something large, so nobody does the same work twice.

## Getting started

You need JDK 21 and an Android SDK with `platforms;android-36`, found through `sdk.dir` in `local.properties` or `ANDROID_HOME`.

```bash
git clone https://github.com/<you>/FocusGuard.git
cd FocusGuard
./gradlew :app:assembleDebug
```

Install it with `adb install -r app/build/outputs/apk/debug/app-debug.apk`. Apps installed by adb skip Android's "Restricted settings" step for Accessibility, Usage access and "Display over other apps".

## Project layout

```
core/      pure Kotlin, no Android: schedules, policy, limits, service catalog, DNS codecs and engine, locks, exams
app/       Android: Compose UI, storage, both app blockers (Accessibility and Usage access), block and guard screens, DNS VPN with encrypted DNS, notification listener, Quick Settings tile
docs/      brand art and README screenshots
scripts/   release build checks
```

Every decision (is this app blocked, is this domain blocked, when does the next rule change) is made in `core/` and tested on the JVM. The Android classes in `app/` only pass events in and carry decisions out.

## Principles

These keep FocusGuard trustworthy and light. Changes that break them are unlikely to be merged, so please open an issue first if you think one should change.

- **Never softlock the phone.** With no lock running, FocusGuard never acts on Settings, installers or other apps' system screens, and it uninstalls like any app. Phone, messages, camera, keyboards and Settings are never blocked. Every lock ends on time and has an emergency exit.
- **Lightweight.** The Accessibility blocker listens to window changes only. The Usage access blocker checks the app in front once a second, and only while the screen is on and unlocked. Nothing else polls, there are no periodic jobs and no wakelocks: one timer at the next rule change. The DNS filter carries DNS only and sleeps in `poll()` between lookups, and an encrypted DNS connection closes once lookups stop.
- **Nothing leaves the phone.** No servers, no analytics, no accounts. The only network use is forwarding allowed DNS lookups to the network's DNS server, or to the Custom DNS server you set, plain or encrypted with DNS-over-TLS.
- **No Device Owner, drawn overlays or lock-screen windows.** "Display over other apps" is only used so the Usage access blocker can open FocusGuard's own block screen; nothing is ever drawn over another app. The optional uninstall shield is a device admin with no policies, so it can't lock, wipe or change anything, and it switches itself off when a protected lock ends.
- **Ask before adding a permission or a dependency.**

## Code style

- Kotlin official style, four-space indentation. Match the code around you.
- **No comments in code.** Name things so they explain themselves. A test enforces this.
- Prefer small, readable functions over clever ones.

## Tests

```bash
./gradlew :core:test :core:koverVerify :app:testDebugUnitTest :app:lintDebug
```

- `core` tests are pure JVM and must keep line coverage at 85 % or above.
- `app` tests use Robolectric, including architecture rules (a device admin with no policies, no polling, window-state events only).
- Lint treats warnings as errors.
- For interface changes, render the screenshots with `./gradlew :app:recordRoborazziDebug`, check them in dark and light, and add them to your pull request.

- The release build is shrunk with R8. `./gradlew :app:assembleRelease && bash scripts/check-release.sh` checks it isn't debuggable and that R8 kept what the app needs.

Add a test for every bug fix. For anything touching blocking, also try it on a real phone.

## Pull requests

1. Fork the repository and create a branch.
2. Keep each pull request to one change. Small pull requests get reviewed faster.
3. Run the tests above and try your change on a phone.
4. Update the README or `CHANGELOG.md` if you change behaviour.
5. Write a clear commit message: a short summary line in the imperative ("Add a weekend schedule preset"), then the reason for the change if it isn't obvious.
6. Open the pull request and fill in the template.

## Releasing

For maintainers:

1. Bump `versionCode` and `versionName` in `app/build.gradle.kts`, and add a `## vX.Y.Z: Title` section to `CHANGELOG.md`.
2. Merge to `main` and wait for CI.
3. Push a tag such as `v1.0.1`. The [release workflow](.github/workflows/release.yml) checks the tag against `versionName`, runs the tests, builds and signs the APK, and publishes `FocusGuard-vX.Y.Z.apk` and `SHA256SUMS.txt` with that changelog section as the notes.

The signing key comes from four repository secrets: `RELEASE_KEYSTORE_BASE64` (the output of `base64 -w0 release.jks`), `RELEASE_KEYSTORE_PASSWORD`, `RELEASE_KEY_ALIAS` and `RELEASE_KEY_PASSWORD`. A release is never signed with `keystore/debug.keystore`; the release check refuses it.

## Security issues

Please don't open a public issue for a security problem. Use [GitHub's private vulnerability reporting](https://github.com/nandhu-44/FocusGuard/security/advisories/new) instead; see the [security policy](SECURITY.md).

## Code of conduct

Please be kind and respectful. Everyone taking part is expected to follow the [code of conduct](CODE_OF_CONDUCT.md).

## License

FocusGuard is licensed under the [PolyForm Noncommercial License 1.0.0](LICENSE). By contributing, you agree that:

- your contributions are licensed under the [PolyForm Noncommercial License 1.0.0](LICENSE); and
- you grant the project author, Nandhu Krishnan A, a perpetual, worldwide, royalty-free license to use, modify, distribute, and relicense your contributions under any license, including commercial terms.
