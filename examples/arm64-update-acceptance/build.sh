#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")"
source ./native-java.sh
SDK=${ANDROID_SDK_ROOT:-${ANDROID_HOME:-$HOME/Library/Android/sdk}}
BT="$SDK/build-tools/35.0.0"
ANDROID="$SDK/platforms/android-36/android.jar"
AAR=build/downloads/smartappupdates-2.0.0.aar
CLI=build/downloads/smartappupdates-2.0.0-cli-macos-arm64.jar
release=https://github.com/cundong/SmartAppUpdates/releases/download/v2.0.0
mkdir -p build/downloads
for f in "$AAR" "$CLI"; do
 if [[ ! -f "$f" ]]; then curl --fail --show-error --silent --location --max-time 90 "$release/${f##*/}" -o "$f.partial"; mv "$f.partial" "$f"; fi
done
shasum -a 256 -c <<SUMS
54f3229b8fba73ca5c3797df686c9d1390b6938037a6c3d9e70aa4273c802b9e  $AAR
40ee1aa3980b7b51bb5b1212cd36f48207e1159974ee6f33e12810414f74d654  $CLI
SUMS
mkdir -p build/{classes,dex,v1,v2,artifacts,native/lib/arm64-v8a}
if [[ ! -f build/debug-only.p12 ]]; then
 (umask 077; openssl rand -hex 24 > build/debug-only.pass)
 keytool -genkeypair -keystore build/debug-only.p12 -storetype PKCS12 -storepass:file build/debug-only.pass -alias test -keyalg RSA -keysize 2048 -validity 3650 -dname CN=SmartAppUpdatesAcceptance
fi
unzip -p "$AAR" classes.jar > build/aar-classes.jar
unzip -p "$AAR" jni/arm64-v8a/libApkPatchLibrary.so > build/native/lib/arm64-v8a/libApkPatchLibrary.so
javac --release 11 -cp "$ANDROID:build/aar-classes.jar" -d build/classes MainActivity.java
(cd build/classes && jar cf ../fixture.jar .)
"$BT/d8" --min-api 33 --lib "$ANDROID" --output build/dex build/fixture.jar build/aar-classes.jar
for v in 1 2; do
 cat > "build/v$v/AndroidManifest.xml" <<XML
<manifest xmlns:android="http://schemas.android.com/apk/res/android" package="org.smartappupdates.acceptance" android:versionCode="$v" android:versionName="$v">
 <uses-sdk android:minSdkVersion="33" android:targetSdkVersion="36"/>
 <uses-permission android:name="android.permission.REQUEST_INSTALL_PACKAGES"/>
 <application android:label="SmartAppUpdates Acceptance" android:debuggable="true" android:allowBackup="false" android:extractNativeLibs="false" android:theme="@android:style/Theme.Material.Light.NoActionBar">
  <activity android:name=".MainActivity" android:exported="true"><intent-filter><action android:name="android.intent.action.MAIN"/><category android:name="android.intent.category.LAUNCHER"/></intent-filter></activity>
  <receiver android:name=".MainActivity\$InstallStatus" android:exported="false"/>
 </application>
</manifest>
XML
 out="$PWD/build/v$v/raw.apk"
 "$BT/aapt2" link -I "$ANDROID" --manifest "build/v$v/AndroidManifest.xml" -o "$out"
 (cd build/dex; zip -q -0 "$out" classes.dex)
 (cd build/native; zip -q -0 "$out" lib/arm64-v8a/libApkPatchLibrary.so)
 "$BT/zipalign" -f -P 16 4 "$out" "build/v$v/aligned.apk"
 "$BT/apksigner" sign --ks build/debug-only.p12 --ks-pass file:build/debug-only.pass --ks-key-alias test --out "build/artifacts/v$v.apk" "build/v$v/aligned.apk"
 "$BT/zipalign" -c -P 16 4 "build/artifacts/v$v.apk"
 "$BT/apksigner" verify --print-certs "build/artifacts/v$v.apk"
done
sha(){ shasum -a 256 "$1"|awk '{print $1}'; }
sha build/artifacts/v1.apk > build/artifacts/old.sha
sha build/artifacts/v2.apk > build/artifacts/new.sha
java -jar "$CLI" diff build/artifacts/v1.apk build/artifacts/v2.apk build/artifacts/update.patch
java -jar "$CLI" patch build/artifacts/v1.apk build/v2/check.apk build/artifacts/update.patch
cmp build/v2/check.apk build/artifacts/v2.apk
echo "PASS: released CLI round-trip; both APKs signed and 16 KB-aligned."
