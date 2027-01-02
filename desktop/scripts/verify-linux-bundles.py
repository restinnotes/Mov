"""Verify built Linux .deb, .rpm, and .AppImage bundles without launching the GUI."""
import argparse
import json
import os
import shutil
import subprocess
import sys
import tempfile
from pathlib import Path

DESKTOP = Path(__file__).resolve().parents[1]

DEB_ARCH = {"x86_64": "amd64", "arm64": "arm64"}
RPM_ARCH = {"x86_64": "x86_64", "arm64": "aarch64"}
ELF_MACHINE = {"x86_64": "Advanced Micro Devices X86-64", "arm64": "AArch64"}


def require(condition, message):
    if not condition:
        raise ValueError(message)


def output(*args, cwd=None, env=None):
    return subprocess.check_output(
        args, stderr=subprocess.STDOUT, text=True, cwd=cwd, env=env
    ).strip()


def verify_elf(binary: Path, arch: str):
    require(binary.is_file(), f"Missing binary: {binary}")
    header = output("readelf", "-h", str(binary))
    expected = ELF_MACHINE[arch]
    require(
        expected in header,
        f"Unexpected ELF machine for {binary.name}: expected '{expected}' in:\n{header}",
    )


def verify_desktop_file(desktop_file: Path, expected_mimes: list[str], strict_template: bool):
    require(desktop_file.is_file(), f"Missing desktop file: {desktop_file}")
    if shutil.which("desktop-file-validate"):
        subprocess.run(["desktop-file-validate", str(desktop_file)], check=True)
    text = desktop_file.read_text(encoding="utf-8")
    require("[Desktop Entry]" in text, f"Malformed desktop file: {desktop_file}")
    for mime in expected_mimes:
        require(mime in text, f"{desktop_file.name} missing MIME type {mime}")
    if strict_template:
        require("Exec=mov-desktop %U" in text, f"{desktop_file.name} missing Exec=mov-desktop %U")
        require(
            "StartupWMClass=mov-desktop" in text,
            f"{desktop_file.name} missing StartupWMClass=mov-desktop",
        )
        require("Name=Mov." in text, f"{desktop_file.name} missing Name=Mov.")


def verify_deb(deb: Path, arch: str, expected_mimes: list[str]):
    deb_arch = output("dpkg-deb", "-f", str(deb), "Architecture")
    require(deb_arch == DEB_ARCH[arch], f"Expected deb arch {DEB_ARCH[arch]}, got {deb_arch}")
    depends = output("dpkg-deb", "-f", str(deb), "Depends")
    for dep in ("libwebkit2gtk-4.1-0", "libgtk-3-0", "libdbus-1-3", "libasound2", "libssl3"):
        require(dep in depends, f".deb Depends missing {dep}: {depends}")

    with tempfile.TemporaryDirectory(prefix="mov-deb-") as tmp:
        root = Path(tmp)
        subprocess.run(["dpkg-deb", "-x", str(deb), str(root)], check=True)
        verify_elf(root / "usr/bin/mov-desktop", arch)
        desktop_files = list((root / "usr/share/applications").glob("*.desktop"))
        require(len(desktop_files) == 1, f"Expected 1 .desktop file in .deb, found {desktop_files}")
        verify_desktop_file(desktop_files[0], expected_mimes, strict_template=True)
        icons = list((root / "usr/share/icons/hicolor").rglob("*.png"))
        require(len(icons) >= 1, "No PNG icons found inside .deb")
    print(f"{deb.name}: deb arch={deb_arch}, ELF={arch}, desktop entry and icons verified")


def verify_rpm(rpm_file: Path, arch: str):
    rpm_arch = output("rpm", "-qp", "--queryformat", "%{ARCH}", str(rpm_file))
    require(rpm_arch == RPM_ARCH[arch], f"Expected rpm arch {RPM_ARCH[arch]}, got {rpm_arch}")
    files = output("rpm", "-qpl", str(rpm_file)).splitlines()
    require("/usr/bin/mov-desktop" in files, f".rpm missing /usr/bin/mov-desktop: {files}")
    desktop_entries = [f for f in files if f.startswith("/usr/share/applications/") and f.endswith(".desktop")]
    require(len(desktop_entries) == 1, f"Expected 1 .desktop file in .rpm, found {desktop_entries}")
    print(f"{rpm_file.name}: rpm arch={rpm_arch}, binary and desktop entry verified")


def verify_appimage(appimage: Path, arch: str, expected_mimes: list[str]):
    appimage = appimage.resolve(strict=True)
    mode = appimage.stat().st_mode
    if not (mode & 0o111):
        appimage.chmod(mode | 0o755)
    with tempfile.TemporaryDirectory(prefix="mov-appimage-") as tmp:
        env = dict(os.environ, APPIMAGE_EXTRACT_AND_RUN="1")
        subprocess.run(
            [str(appimage), "--appimage-extract"],
            cwd=tmp,
            env=env,
            check=True,
            stdout=subprocess.DEVNULL,
        )
        root = Path(tmp) / "squashfs-root"
        require(root.is_dir(), "AppImage extraction did not produce squashfs-root")
        verify_elf(root / "usr/bin/mov-desktop", arch)
        desktop_files = list(root.glob("*.desktop"))
        require(len(desktop_files) == 1, f"Expected 1 .desktop file in AppImage, found {desktop_files}")
        verify_desktop_file(desktop_files[0], expected_mimes, strict_template=False)
        icons = list(root.glob("*.png")) + list((root / "usr/share/icons/hicolor").rglob("*.png"))
        require(len(icons) >= 1, "No PNG icons found inside AppImage")
    print(f"{appimage.name}: AppImage ELF={arch}, desktop entry and icons verified")


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("bundle_dir", type=Path)
    parser.add_argument("arch", choices=("x86_64", "arm64"))
    args = parser.parse_args()
    if not sys.platform.startswith("linux"):
        parser.error("Requires Linux with dpkg-deb, rpm, and readelf")

    linux_conf = json.loads((DESKTOP / "src-tauri/tauri.linux.conf.json").read_text(encoding="utf-8"))
    expected_mimes = [
        assoc["mimeType"]
        for assoc in linux_conf["bundle"]["fileAssociations"]
        if assoc.get("mimeType")
    ]

    bundle_dir = args.bundle_dir.resolve(strict=True)
    debs = sorted((bundle_dir / "deb").glob("*.deb"))
    rpms = sorted((bundle_dir / "rpm").glob("*.rpm"))
    appimages = sorted((bundle_dir / "appimage").glob("*.AppImage"))
    require(len(debs) == 1, f"Expected 1 .deb, found {debs}")
    require(len(rpms) == 1, f"Expected 1 .rpm, found {rpms}")
    require(len(appimages) == 1, f"Expected 1 .AppImage, found {appimages}")

    verify_deb(debs[0], args.arch, expected_mimes)
    verify_rpm(rpms[0], args.arch)
    verify_appimage(appimages[0], args.arch, expected_mimes)


if __name__ == "__main__":
    main()
