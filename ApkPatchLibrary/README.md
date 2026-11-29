# Android patch library

Build at the repository root: `./gradlew :apkPatchLibrary:check :apkPatchLibrary:assembleRelease`.
AAR output: `ApkPatchLibrary/build/outputs/aar/`.

`src/main/cpp/bspatch.c` is the single shared bounded BSDIFF40 parser used by Android and server.
JNI adapts the stable `com.cundong.utils.PatchUtils` API; see bspatch.h for error codes.
The bzip2 source directory is shared by both builds; preserve its original notices.
Host regressions: `sh ApkPatchLibrary/scripts/run-host-native-tests.sh`.
For a real APK pair, select the matching [local Taobao case](../Apks/README.md) and run `:app:verifyFixtures`.

## Use a release AAR in another app

Download the Android AAR and `SHA256SUMS.txt` from [GitHub Releases](https://github.com/cundong/SmartAppUpdates/releases). Compare the AAR's SHA-256 with its entry in that file (for example, `sha256sum smartappupdates-2.0.0.aar` on Linux or `shasum -a 256 smartappupdates-2.0.0.aar` on macOS). Put the file in your module's `libs/` directory:

```groovy
dependencies {
    implementation files('libs/smartappupdates-2.0.0.aar')
}
```

The AAR contains JNI libraries for `armeabi-v7a`, `arm64-v8a` and `x86_64` and supports Android API 21+. The CLI is a separate download. Match the CLI JAR to the **host OS and JVM architecture**, not the Android device ABI: Java 17+ on Linux x86-64 or macOS ARM64 for this release. Windows and macOS x86-64 CLI binaries are not included.

### Choose the patch and fall back to the complete APK

1. Use authenticated update metadata for the intended package, version and signing identity; it should bind the old APK SHA-256, patch SHA-256 and size, and the target APK SHA-256 and size. Hash the installed single APK from `ApplicationInfo.sourceDir`; select only a patch with an **exact** old APK hash match. Matching version codes alone are insufficient for channel variants or re-signed builds.
2. Choose the full APK if no match exists or the patch does not save enough download bytes to justify reconstruction. Otherwise download the patch, verify its size and SHA-256, and reconstruct on a background thread into a fresh path in app-private storage:

   ```java
   int result = com.cundong.utils.PatchUtils.patch(oldApkPath, outputApkPath, patchPath);
   ```

3. Only pass the output to the system installer if the result is `SUCCESS` **and** the reconstructed APK passes the target SHA-256, package, version and signer checks. If the patch download or verification fails, reconstruction returns an error, or the output fails verification, discard it and try the full APK. Verify the full APK against the same trusted target metadata before offering it for installation. If that verification fails, do not install anything.

The repository's `examples/aar-consumer` is a standalone Gradle build with no project dependency on the library module. The release workflow runs it with R8 enabled, installs it on a disposable emulator, and uses the exact release AAR to reconstruct a public fixture and compare the target SHA-256.
