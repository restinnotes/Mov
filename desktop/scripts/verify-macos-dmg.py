"""Verify the actual app inside a locally built ad-hoc DMG. Does not launch it."""
import argparse
import json
import plistlib
import re
import subprocess
import sys
import tempfile
from pathlib import Path

DESKTOP = Path(__file__).resolve().parents[1]


def require(condition, message):
    if not condition:
        raise ValueError(message)


def output(*args):
    return subprocess.check_output(args, stderr=subprocess.STDOUT, text=True).strip()


def version_tuple(version):
    return tuple((list(map(int, version.split("."))) + [0, 0])[:3])


def verify_app(app, arch):
    config = json.loads((DESKTOP / "src-tauri/tauri.conf.json").read_text())
    mac = json.loads((DESKTOP / "src-tauri/tauri.macos.conf.json").read_text())["bundle"]
    minimum = mac["macOS"]["minimumSystemVersion"]
    with (app / "Contents/Info.plist").open("rb") as f:
        info = plistlib.load(f)
    require(info.get("CFBundleIdentifier") == config["identifier"], "Unexpected bundle ID")
    require(info.get("CFBundlePackageType") == "APPL", "Not an application bundle")
    require(info.get("LSMinimumSystemVersion") == minimum, "Wrong Info.plist deployment target")
    require(info.get("NSLocalNetworkUsageDescription"), "Missing local-network purpose string")
    associations = info.get("CFBundleDocumentTypes", [])
    expected = mac["fileAssociations"][0]
    require(any(doc.get("CFBundleTypeRole") == "Viewer" and doc.get("LSHandlerRank") == "Alternate"
                and set(doc.get("CFBundleTypeExtensions", ())) == set(expected["ext"])
                for doc in associations), "Missing secondary audio-file handler")

    exe = app / "Contents/MacOS" / info["CFBundleExecutable"]
    require(output("xcrun", "lipo", "-archs", exe) == arch, f"Expected only {arch}")
    load_info = output("xcrun", "vtool", "-show-build", exe)
    observed = re.findall(r"^\s*minos\s+([\d.]+)\s*$", load_info, re.M)
    require(len(observed) == 1 and version_tuple(observed[0]) == version_tuple(minimum),
            f"Mach-O deployment target: expected {minimum}, got {observed}")

    subprocess.run(["codesign", "--verify", "--deep", "--strict", "--verbose=2", app], check=True)
    signature = output("codesign", "--display", "--verbose=4", app)
    require("Signature=adhoc" in signature.splitlines(), "Expected an ad-hoc signature")
    print(f"{app.name}: {arch}, Info.plist and Mach-O minimum {minimum}, ad-hoc signature verified")


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("dmg", type=Path)
    parser.add_argument("arch", choices=("arm64", "x86_64"))
    args = parser.parse_args()
    if sys.platform != "darwin":
        parser.error("Requires macOS with Xcode Command Line Tools")
    dmg = args.dmg.resolve(strict=True)
    subprocess.run(["hdiutil", "verify", dmg], check=True)
    mount = Path(tempfile.mkdtemp(prefix="mov-dmg-"))
    try:
        subprocess.run(["hdiutil", "attach", dmg, "-mountpoint", mount, "-readonly", "-nobrowse",
                        "-quiet"], check=True)
        try:
            apps = list(mount.glob("*.app"))
            require(len(apps) == 1 and not apps[0].is_symlink(), f"Expected one app inside {dmg.name}")
            verify_app(apps[0], args.arch)
        finally:
            subprocess.run(["hdiutil", "detach", mount, "-quiet"], check=True)
    finally:
        # Never recursively remove a mount point.
        mount.rmdir()


if __name__ == "__main__":
    main()
