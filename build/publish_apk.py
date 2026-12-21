"""Puts a signed release of the application in deploy/apk, with its version.json.

    python build/publish_apk.py path/to/app-release.apk --fr "Nouveautés" --en "What's new"

build-apk.ps1 runs it after building and checking the APK. The version is read from
application/android/app/build.gradle.kts, so build the APK from the same commit. Check its signature with
apksigner first (application/android/README.md, "Release").
"""

import argparse
import hashlib
import json
import re
import shutil
from pathlib import Path

ROOT = Path(__file__).parent.parent
HERE = ROOT / "deploy" / "apk"  # where deploy.ps1 takes it from
GRADLE = ROOT / "application" / "android" / "app" / "build.gradle.kts"
LIMIT = 50 * 1024 * 1024  # GitHub refuses files over 100 MB, and Git keeps every release


def main() -> None:
    keep_layout = argparse.RawDescriptionHelpFormatter
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=keep_layout)
    parser.add_argument("apk", type=Path)
    parser.add_argument("--fr", required=True, help="what is new, in French")
    parser.add_argument("--en", required=True, help="what is new, in English")
    args = parser.parse_args()

    data = args.apk.read_bytes()
    if not data.startswith(b"PK"):
        raise SystemExit("this is not an APK")
    if len(data) > LIMIT:
        raise SystemExit("the APK is too big for the repository")
    gradle = GRADLE.read_text(encoding="utf-8")
    code = int(re.search(r"versionCode = (\d+)", gradle)[1])
    name = re.search(r'versionName = "([^"]+)"', gradle)[1]
    old = HERE / "version.json"
    if old.exists() and json.loads(old.read_text(encoding="utf-8"))["version_code"] >= code:
        raise SystemExit("increase versionCode first: phones only install a higher version")

    shutil.copyfile(args.apk, HERE / "savefordidine.apk")
    described = {
        "version_code": code,
        "version_name": name,
        "sha256": hashlib.sha256(data).hexdigest(),
        "notes": {"fr": args.fr, "en": args.en},
    }
    old.write_text(json.dumps(described, ensure_ascii=False, indent=2) + "\n", encoding="utf-8")
    print(f"version {name} ({code}) published in {HERE}; commit both files")


if __name__ == "__main__":
    main()
