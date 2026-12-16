#!/usr/bin/env bash
set -euo pipefail

signed=false
for arg in "$@"; do
  case "$arg" in
    --signed) signed=true ;;
    *) echo "Unknown option: $arg (use --signed for a signed release APK)"; exit 2 ;;
  esac
done

out=app/build/outputs/apk/release
mapping=app/build/outputs/mapping/release/mapping.txt
sdk=${ANDROID_HOME:-${ANDROID_SDK_ROOT:-}}
if [ -z "$sdk" ] && [ -f local.properties ]; then
  sdk=$(sed -n 's/^sdk\.dir=//p' local.properties)
fi
tools=$(printf '%s\n' "$sdk"/build-tools/*/ | sort -V | tail -1)

if $signed; then
  apk=$out/app-release.apk
  if [ ! -f "$apk" ]; then
    echo "No signed release APK at $apk"
    exit 1
  fi
  if ! certs=$("$tools/apksigner" verify --print-certs "$apk"); then
    echo "The release APK isn't signed, or its signature doesn't verify"
    exit 1
  fi
  release_certs=$(sed -nE 's/^(V[0-9.]+ )?Signer.*certificate SHA-256 digest:[[:space:]]*//p' <<< "$certs" | tr -d ': ' | tr 'A-F' 'a-f' | sort -u)
  debug_cert=$(keytool -list -v -keystore keystore/debug.keystore -storepass android -alias androiddebugkey | sed -n 's/^[[:space:]]*SHA-*256:[[:space:]]*//p' | tr -d ': ' | tr 'A-F' 'a-f' | sort -u)
  if [ -z "$release_certs" ] || [ -z "$debug_cert" ]; then
    echo "Couldn't read the signing certificates (release='${release_certs}', debug='${debug_cert}')"
    printf '%s\n' "$certs"
    exit 1
  fi
  if grep -qx "$debug_cert" <<< "$release_certs"; then
    echo "The release APK is signed with the shared debug key"
    exit 1
  fi
else
  apk=$out/app-release-unsigned.apk
  [ -f "$apk" ] || apk=$out/app-release.apk
  if [ ! -f "$apk" ]; then
    echo "No release APK in $out"
    exit 1
  fi
fi

manifest=$("$tools/aapt2" dump xmltree --file AndroidManifest.xml "$apk")
if grep -qi debuggable <<< "$manifest"; then
  echo "The release APK is debuggable"
  exit 1
fi

for perm in android.permission.PACKAGE_USAGE_STATS android.permission.SYSTEM_ALERT_WINDOW; do
  if ! grep -qF "\"$perm\"" <<< "$manifest"; then
    echo "The release manifest is missing $perm"
    exit 1
  fi
done

if ! awk '/E: service/{s=0} /AppWatchService/{s=1} s&&/foregroundServiceType/{print; exit}' <<< "$manifest" | grep -q '0x40000000'; then
  echo "AppWatchService isn't a specialUse foreground service"
  exit 1
fi

for cls in "com.focusguard.core.model.Config\$\$serializer" "com.focusguard.core.model.RuntimeState\$\$serializer" "com.focusguard.core.lock.Lock\$\$serializer" "com.focusguard.core.exam.Exam\$\$serializer" "com.focusguard.app.ui.nav.EditorRoute\$\$serializer" "com.focusguard.core.model.CustomDns\$\$serializer" "com.focusguard.core.model.FocusPreset\$\$serializer"; do
  if ! grep -qF "$cls -> $cls:" "$mapping"; then
    echo "R8 renamed or removed $cls"
    exit 1
  fi
done

for owner in "com.focusguard.app.ui.nav.LocksRoute" "com.focusguard.core.model.Config\$Companion"; do
  if ! awk -v c="$owner" 'index($0, c" -> ")==1{f=1;next} f&&/^[^ #]/{f=0} f' "$mapping" | grep -qE 'KSerializer serializer\(\).* -> serializer$'; then
    echo "R8 renamed serializer() on $owner"
    exit 1
  fi
done

if ! grep -qE '^com\.google\.zxing\.qrcode\.encoder\.Encoder -> [a-zA-Z]' "$mapping"; then
  echo "R8 removed the QR encoder used for guardian pairing"
  exit 1
fi

size=$(stat -c %s "$apk")
if $signed; then
  echo "Signed release APK checks passed (${size} bytes, certificate SHA-256 ${release_certs//$'\n'/, })"
else
  echo "Release APK checks passed (${size} bytes)"
fi
