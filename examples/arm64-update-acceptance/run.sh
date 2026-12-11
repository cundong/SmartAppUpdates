#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")"
SDK=${ANDROID_SDK_ROOT:-${ANDROID_HOME:-$HOME/Library/Android/sdk}}
ADB="$SDK/platform-tools/adb"
PKG=org.smartappupdates.acceptance
ART=${SAU_ARTIFACTS:-build/artifacts}
mode=${1:-}; serial=${2:-}
[[ -n "$serial" && "$serial" != emulator-* && "$mode" =~ ^(check|stage|verify)$ ]] || { echo "Usage: bash run.sh check|stage|verify PHYSICAL_ADB_SERIAL" >&2; exit 2; }
adb(){ "$ADB" -s "$serial" "$@"; }
prop(){ adb shell getprop "$1"|tr -d '\r'; }
sha(){ shasum -a 256 "$1"|awk '{print $1}'; }
page=$(adb shell getconf PAGE_SIZE|tr -d '\r')
abi=$(prop ro.product.cpu.abi)
api=$(prop ro.build.version.sdk)
qemu=$(prop ro.kernel.qemu)
qemuboot=$(prop ro.boot.qemu)
echo "Model=$(prop ro.product.model) Android=$(prop ro.build.version.release) API=$api PAGE_SIZE=$page ABI=$abi qemu=${qemu:-unset} qemu_boot=${qemuboot:-unset}"
[[ "$qemu" != 1 && "$qemuboot" != 1 && "$page" == 16384 && "$abi" == arm64-v8a && "$api" =~ ^[0-9]+$ && "$api" -ge 33 ]] || { echo "Requires physical ARM64 Android 13+ at 16 KB; no device changes made." >&2; exit 2; }
if [[ "$mode" == check ]]; then exit 0; fi
tmp=$(mktemp -d)
trap 'rm -rf "$tmp"' EXIT
apk(){
 raw=$(adb shell pm path "$PKG"|tr -d '\r')
 [[ "$raw" = package:*/base.apk && "$raw" != *$'\n'* ]]
 adb pull "${raw#package:}" "$tmp/installed.apk" >/dev/null
}
marker(){ adb exec-out run-as "$PKG" cat no_backup/state.marker; }
start(){ adb shell am start -W -n "$PKG/.MainActivity"; }
if [[ "$mode" == stage ]]; then
 [[ ! -e "$ART/pre-upgrade.marker" ]] || { echo "Prior state evidence exists; use a fresh artifact directory" >&2; exit 2; }
 [[ -z "$(adb shell pm path "$PKG"|tr -d '\r')" ]] || { echo "Fixture already installed; refusing to remove or overwrite app data" >&2; exit 2; }
 [[ -f "$ART/v1.apk" && -f "$ART/v2.apk" ]] || { echo "Run bash build.sh first" >&2; exit 2; }
 [[ "$(sha "$ART/v1.apk")" = "$(cat "$ART/old.sha")" && "$(sha "$ART/v2.apk")" = "$(cat "$ART/new.sha")" ]]
 source ./native-java.sh
 CLI=build/downloads/smartappupdates-2.0.0-cli-macos-arm64.jar
 [[ -f "$CLI" ]] || { echo "Run bash build.sh first" >&2; exit 2; }
 [[ "$(sha "$CLI")" = 40ee1aa3980b7b51bb5b1212cd36f48207e1159974ee6f33e12810414f74d654 ]]
 adb install --no-incremental "$ART/v1.apk"
 start
 apk
 [[ "$(sha "$tmp/installed.apk")" = "$(cat "$ART/old.sha")" ]]
 java -jar "$CLI" diff "$tmp/installed.apk" "$ART/v2.apk" "$tmp/actual.patch"
 adb shell run-as "$PKG" mkdir -p files
 for f in old.sha new.sha; do adb shell -T "run-as $PKG sh -c 'cat > files/$f'" < "$ART/$f"; done
 adb shell -T "run-as $PKG sh -c 'cat > files/update.patch'" < "$tmp/actual.patch"
 before=''
 for ((i=0;i<15;i++)); do
  if before=$(marker 2>/dev/null) && [[ "$before" =~ ^[0-9a-f-]{36}$ ]]; then break; fi
  sleep 1
 done
 [[ "$before" =~ ^[0-9a-f-]{36}$ ]]
 printf '%s\n' "$before" > "$ART/pre-upgrade.marker"
 echo "On device: press Reconstruct and update, only allow this fixture as a source if asked, go back then press again; confirm Update in the Android system installer."
else
 before=$(cat "$ART/pre-upgrade.marker")
 [[ "$before" =~ ^[0-9a-f-]{36}$ ]]
 [[ "$(adb shell dumpsys package "$PKG"|awk '/versionCode=/&&!seen{print $1;seen=1}'|tr -d '\r')" = versionCode=2 ]]
 apk
 new=$(sha "$tmp/installed.apk")
 [[ "$new" = "$(cat "$ART/new.sha")" ]]
 adb shell am force-stop "$PKG"
 start
 [[ "$(marker)" = "$before" ]]
 echo "PASS: installed v2 SHA-256=$new; v1 private no-backup marker survives cold launch."
fi
