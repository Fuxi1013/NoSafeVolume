#!/usr/bin/env python3
"""Build the NoSafeVolume LSPosed module APK.

No Gradle / no Android Studio required: only a JDK (17+) and the Android SDK
build-tools + one platform android.jar.  The Xposed API is provided by the
compile-time stubs in ``stubs/`` so the build works fully offline.

Usage:
    python scripts/build.py

Environment (optional):
    JAVA_HOME        JDK directory (falls back to ``javac`` on PATH)
    ANDROID_HOME     Android SDK directory (falls back to common locations)
    NOSV_KEYSTORE    signing keystore (default: .keystore/debug.keystore)
"""
from __future__ import annotations

import hashlib
import os
import shutil
import subprocess
import sys
import zipfile
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
APP = ROOT / "app" / "src" / "main"
STUBS = ROOT / "stubs"
BUILD = ROOT / "build"
DEX_DIR = BUILD / "dex"
CLASSES = BUILD / "classes"
STUB_CLASSES = BUILD / "stubs"

MIN_SDK = "27"
TARGET_SDK = "30"

IS_WIN = os.name == "nt"


def die(msg: str) -> None:
    print(f"error: {msg}", file=sys.stderr)
    raise SystemExit(1)


def exe(name: str) -> str:
    return f"{name}.exe" if IS_WIN else name


def tool(path: Path) -> str:
    """Return a command list prefix for a build-tool (handles .bat on Windows)."""
    if IS_WIN and path.suffix.lower() in (".bat", ".cmd"):
        return str(path)
    return str(path)


def run(cmd, cwd: Path | None = None, env: dict | None = None, quiet: bool = False) -> None:
    full = [str(c) for c in cmd]
    print("+ " + " ".join(full))
    if IS_WIN and full and full[0].lower().endswith((".bat", ".cmd")):
        full = ["cmd", "/c"] + full
    if quiet:
        result = subprocess.run(full, cwd=cwd, env=env, capture_output=True, text=True)
        if result.returncode != 0:
            print(result.stdout)
            print(result.stderr, file=sys.stderr)
    else:
        result = subprocess.run(full, cwd=cwd, env=env)
    if result.returncode != 0:
        die(f"command failed with exit code {result.returncode}: {cmd[0]}")


def find_java_home() -> Path:
    java_home = os.environ.get("JAVA_HOME")
    if java_home:
        candidate = Path(java_home)
        if (candidate / "bin" / exe("javac")).exists():
            return candidate
    javac = shutil.which("javac")
    if javac:
        return Path(javac).resolve().parent.parent
    die("javac not found. Install JDK 17+ and set JAVA_HOME.")


def find_sdk() -> Path:
    for env_name in ("ANDROID_HOME", "ANDROID_SDK_ROOT"):
        value = os.environ.get(env_name)
        if value and Path(value).is_dir():
            return Path(value)
    candidates = [
        Path(os.environ.get("LOCALAPPDATA", "")) / "Android" / "Sdk",
        Path.home() / "Android" / "Sdk",
        Path.home() / "Library" / "Android" / "sdk",
    ]
    for candidate in candidates:
        if candidate.is_dir():
            return candidate
    die("Android SDK not found. Set ANDROID_HOME.")


def find_build_tools(sdk: Path) -> Path:
    build_tools = sdk / "build-tools"
    if not build_tools.is_dir():
        die(f"missing {build_tools}")
    for candidate in sorted(build_tools.iterdir(), reverse=True):
        if (candidate / exe("aapt2")).exists() and (
            candidate / ("d8.bat" if IS_WIN else "d8")
        ).exists():
            return candidate
    die("no usable build-tools (need aapt2 + d8). Install one via sdkmanager.")


def find_android_jar(sdk: Path) -> Path:
    platforms = sdk / "platforms"
    if not platforms.is_dir():
        die(f"missing {platforms}")
    for candidate in sorted(platforms.iterdir(), reverse=True):
        jar = candidate / "android.jar"
        if jar.is_file():
            return jar
    die("no platforms/android-*/android.jar. Install a platform via sdkmanager.")


def collect(pattern: str, base: Path) -> list[Path]:
    return sorted(base.rglob(pattern))


def build() -> Path:
    java_home = find_java_home()
    sdk = find_sdk()
    build_tools = find_build_tools(sdk)
    android_jar = find_android_jar(sdk)

    javac = java_home / "bin" / exe("javac")
    keytool = java_home / "bin" / exe("keytool")
    env = os.environ.copy()
    env["JAVA_HOME"] = str(java_home)

    print(f"JDK       : {java_home}")
    print(f"SDK       : {sdk}")
    print(f"build-tools: {build_tools.name}")
    print(f"android.jar: {android_jar}")

    if BUILD.exists():
        shutil.rmtree(BUILD)
    for directory in (STUB_CLASSES, CLASSES, DEX_DIR):
        directory.mkdir(parents=True)

    stubs = collect("*.java", STUBS)
    if not stubs:
        die(f"no stubs found in {STUBS}")
    run(
        [javac, "--release", "8", "-encoding", "UTF-8", "-d", STUB_CLASSES, *stubs],
        env=env,
    )

    sources = collect("*.java", APP)
    if not sources:
        die(f"no sources found in {APP}")
    run(
        [
            javac,
            "--release",
            "8",
            "-encoding",
            "UTF-8",
            "-classpath",
            STUB_CLASSES,
            "-d",
            CLASSES,
            *sources,
        ],
        env=env,
    )

    classes = collect("*.class", CLASSES)
    if not classes:
        die("no compiled classes")
    run(
        [
            tool(build_tools / ("d8.bat" if IS_WIN else "d8")),
            "--min-api",
            MIN_SDK,
            "--output",
            DEX_DIR,
            *classes,
        ],
        env=env,
    )

    base_apk = BUILD / "base.apk"
    aapt2 = build_tools / exe("aapt2")
    link_inputs: list[Path] = []
    res_dir = APP / "res"
    if res_dir.is_dir():
        res_zip = BUILD / "res.zip"
        run([tool(aapt2), "compile", "--dir", res_dir, "-o", res_zip])
        link_inputs.append(res_zip)

    run(
        [
            tool(aapt2),
            "link",
            "-o",
            base_apk,
            "-I",
            android_jar,
            "--manifest",
            APP / "AndroidManifest.xml",
            "--min-sdk-version",
            MIN_SDK,
            "--target-sdk-version",
            TARGET_SDK,
            *link_inputs,
        ]
    )

    with zipfile.ZipFile(base_apk, "a", zipfile.ZIP_DEFLATED) as apk:
        apk.write(DEX_DIR / "classes.dex", "classes.dex")
        apk.write(APP / "assets" / "xposed_init", "assets/xposed_init")

    aligned_apk = BUILD / "aligned.apk"
    run(
        [
            tool(build_tools / exe("zipalign")),
            "-f",
            "-p",
            "4",
            base_apk,
            aligned_apk,
        ]
    )

    keystore = Path(os.environ.get("NOSV_KEYSTORE", ROOT / ".keystore" / "debug.keystore"))
    # 空文件 / 损坏的 keystore（例如 fork PR 拿不到 secret）就重新生成一个临时签名
    if keystore.exists() and keystore.stat().st_size < 100:
        keystore.unlink()
    if not keystore.exists():
        keystore.parent.mkdir(parents=True, exist_ok=True)
        run(
            [
                keytool,
                "-genkeypair",
                "-keystore",
                keystore,
                "-alias",
                "androiddebugkey",
                "-storepass",
                "android",
                "-keypass",
                "android",
                "-keyalg",
                "RSA",
                "-keysize",
                "2048",
                "-validity",
                "10000",
                "-dname",
                "CN=Android Debug,O=Android,C=US",
            ],
            env=env,
            quiet=True,
        )

    output = BUILD / "NoSafeVolume.apk"
    run(
        [
            tool(build_tools / ("apksigner.bat" if IS_WIN else "apksigner")),
            "sign",
            "--ks",
            keystore,
            "--ks-pass",
            "pass:android",
            "--key-pass",
            "pass:android",
            "--out",
            output,
            aligned_apk,
        ],
        env=env,
    )

    digest = hashlib.sha256(output.read_bytes()).hexdigest()
    print()
    print(f"built : {output}")
    print(f"size  : {output.stat().st_size} bytes")
    print(f"sha256: {digest}")
    return output


if __name__ == "__main__":
    build()
