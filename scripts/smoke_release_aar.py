"""Run the standalone, minified consumer with the exact release AAR on an emulator."""
import hashlib
from pathlib import Path
import subprocess

ROOT = Path(__file__).resolve().parents[1]
APKS = ROOT / "examples/aar-consumer/build/outputs/apk/release"
FIXTURE = ROOT / "ApkPatchLibrarySample/fixture/build/outputs/apk/updated/debug"
APP = "com.cundong.smartappupdates.consumer"


def adb(*args):
    return subprocess.check_output(["adb", *args], text=True, timeout=90)


def main():
    if adb("shell", "getprop", "ro.kernel.qemu").strip() != "1":
        raise SystemExit("Select a disposable emulator with ANDROID_SERIAL.")
    target, = FIXTURE.glob("*.apk")
    expected = hashlib.sha256(target.read_bytes()).hexdigest()
    apk, = APKS.glob("*.apk")
    adb("install", "-r", str(apk))
    output = adb("shell", "am", "instrument", "-w", "-r", "-e", "expectedSha256",
                 expected, APP + "/.PatchSmoke")
    print(output)
    if (f"SMARTAPPUPDATES RELEASE AAR SHA256 OK {expected}" not in output
            or "INSTRUMENTATION_CODE: -1" not in output):
        raise SystemExit("Minified AAR consumer failed")


if __name__ == "__main__":
    main()
