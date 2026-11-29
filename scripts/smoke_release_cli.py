"""Verify the exact shipped fat JAR after copying it outside the build tree."""
from pathlib import Path
import shutil
import subprocess
import sys
import tempfile
import zipfile


def run(jar, *args):
    subprocess.run(["java", "-jar", str(jar), *map(str, args)], check=True, timeout=120)


def main():
    artifact = Path(sys.argv[1])
    with tempfile.TemporaryDirectory(prefix="smartappupdates-release-") as scratch:
        directory = Path(scratch)
        jar = Path(shutil.copy2(artifact, directory))
        old, new, patch, rebuilt = (directory / filename for filename in
                                    ("old.apk", "new.apk", "update.patch", "rebuilt.apk"))
        for path, payload in [(old, b"baseline"), (new, b"updated")]:
            with zipfile.ZipFile(path, "w") as apk:
                apk.writestr("assets/version.txt", payload)
        run(jar, "diff", old, new, patch)
        run(jar, "patch", old, rebuilt, patch)
        if rebuilt.read_bytes() != new.read_bytes():
            raise SystemExit("Release JAR did not reproduce the target bytes")
        print("Exact release JAR round trip passed.")


if __name__ == "__main__":
    main()
