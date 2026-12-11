## What does this change?

<!-- A short description. Link the issue it fixes, e.g. "Fixes #12". -->

## How did you test it?

<!-- Commands you ran and phones you tried it on. For interface changes, add screenshots (dark and light). -->

## Checklist

- [ ] `./gradlew :core:test :core:koverVerify :app:testDebugUnitTest :app:lintDebug` passes
- [ ] Added or updated tests where it makes sense
- [ ] Re-rendered screenshots with `./gradlew :app:recordRoborazziDebug` if the interface changed
- [ ] No new permissions, polling or wakelocks
- [ ] Nothing can softlock the phone: with no lock running, Settings and uninstalling FocusGuard always work
