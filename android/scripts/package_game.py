#!/usr/bin/env python3
# SPDX-FileCopyrightText: 2026 GR2port Android contributors
# SPDX-License-Identifier: GPL-2.0-or-later

import argparse
import os
from pathlib import Path
from shutil import copytree
from struct import Struct
import subprocess
from tempfile import TemporaryDirectory
from xml.etree import ElementTree
from zipfile import ZIP_STORED, ZipFile


ELF64_HEADER = Struct("<16sHHIQQQI6H")
ELF64_PROGRAM_HEADER = Struct("<II6Q")
PAGE_SIZE = 16 * 1024
ET_DYN = 3
EM_AARCH64 = 183
PT_LOAD = 1
FFMPEG_LIBRARIES = ("libavformat.so", "libavfilter.so", "libavcodec.so", "libswscale.so",
                    "libswresample.so", "libavutil.so")
ANDROID = "{http://schemas.android.com/apk/res/android}"
PRODUCTION_ID = "org.gr2port.android"
COMPANION_QA_ID = "org.gr2port.android.companionqa"
COMPANION_QA_LABEL = "GR2port Companion QA"


def configure_manifest(tree, version_code, version_name, unsigned_release=False, companion_qa=False):
    root = tree.getroot()
    app = root.find("application")
    if companion_qa:
        if unsigned_release:
            raise ValueError("Companion QA is a debug-only package")
        if root.get("package") != PRODUCTION_ID or ANDROID + "sharedUserId" in root.attrib:
            raise ValueError("Unexpected base package or shared user ID for Companion QA")
        # Retain the actual Java/JNI namespace, not relative names under the QA ID.
        # Fail closed if a new component or process needs an isolation review.
        expected = {PRODUCTION_ID + "." + name
                    for name in ("SetupActivity", "GameActivity", "RestartActivity")}
        seen = set()
        for component in app:
            if component.tag != "activity":
                raise ValueError(f"Unsupported QA manifest component: {component.tag}")
            name = component.get(ANDROID + "name", "")
            name = PRODUCTION_ID + name if name.startswith(".") else name
            if name not in expected or name in seen:
                raise ValueError(f"Unexpected QA activity: {name}")
            seen.add(name)
            component.set(ANDROID + "name", name)
            is_launcher = name == PRODUCTION_ID + ".SetupActivity"
            if component.get(ANDROID + "exported") != ("true" if is_launcher else "false"):
                raise ValueError(f"Unexpected QA activity export: {name}")
            # Play and restart intents are explicit. Only advertise the launcher,
            # never register a second handler for production app links or actions.
            filters = component.findall("intent-filter")
            if is_launcher and len(filters) == 1:
                entries = [(child.tag, child.get(ANDROID + "name")) for child in filters[0]]
                if sorted(entries) == [("action", "android.intent.action.MAIN"),
                                       ("category", "android.intent.category.LAUNCHER")]:
                    continue
            if is_launcher or filters:
                raise ValueError(f"Unexpected QA intent filter: {name}")
        if seen != expected:
            raise ValueError("Missing QA activity")
        for element in (app, *app.findall("activity")):
            if (not element.get(ANDROID + "process", ":").startswith(":")
                    or ANDROID + "taskAffinity" in element.attrib):
                raise ValueError("Explicit external process or task affinity in QA manifest")
        root.set("package", COMPANION_QA_ID)
        app.set(ANDROID + "label", COMPANION_QA_LABEL)
    root.set(ANDROID + "versionCode", str(version_code))
    root.set(ANDROID + "versionName", version_name)
    if unsigned_release:
        app.set(ANDROID + "debuggable", "false")


def verify_qa_badging(badging):
    lines = badging.splitlines()
    if (not any(line.startswith(f"package: name='{COMPANION_QA_ID}' ") for line in lines)
            or f"application-label:'{COMPANION_QA_LABEL}'" not in lines
            or not any(line.startswith(f"launchable-activity: name='{PRODUCTION_ID}.SetupActivity' ")
                       for line in lines)):
        raise ValueError("Linked APK was not the expected isolated Companion QA app")


def verify_native_library(path):
    with path.open("rb") as library:
        header = library.read(ELF64_HEADER.size)
        if len(header) != ELF64_HEADER.size:
            raise ValueError("truncated ELF header")
        ident, kind, machine, version, _, phoff, _, _, ehsize, phsize, phnum, _, _, _ = (
            ELF64_HEADER.unpack(header)
        )
        if (ident[:7] != b"\x7fELF\x02\x01\x01" or kind != ET_DYN or machine != EM_AARCH64
                or version != 1):
            raise ValueError("expected a 64-bit little-endian AArch64 shared library")
        size = os.fstat(library.fileno()).st_size
        if (ehsize != ELF64_HEADER.size or phsize != ELF64_PROGRAM_HEADER.size
                or phoff < ehsize or phoff + phsize * phnum > size):
            raise ValueError("invalid ELF program header table")

        library.seek(phoff)
        has_load_segment = False
        for index in range(phnum):
            segment = library.read(phsize)
            kind, _, offset, address, _, file_size, mem_size, alignment = (
                ELF64_PROGRAM_HEADER.unpack(segment)
            )
            if kind != PT_LOAD:
                continue
            has_load_segment = True
            if file_size > mem_size or offset + file_size > size:
                raise ValueError(f"invalid ELF load segment {index}")
            if (alignment < PAGE_SIZE or alignment & (alignment - 1)
                    or (address - offset) % alignment):
                raise ValueError(f"ELF load segment {index} lacks 16 KiB alignment")
        if not has_load_segment:
            raise ValueError("ELF has no loadable segments")


COMPANION_QA_KEY_NAME = "gr2-companion-qa-debug.keystore"


def select_debug_key(output, *, companion_qa=False, unsigned_release=False, qa_key=None):
    """Return the debug keystore path and whether this run should create it."""
    if qa_key is not None:
        if not companion_qa or unsigned_release:
            raise ValueError("--companion-qa-keystore is only for --companion-qa")
        if qa_key.name != COMPANION_QA_KEY_NAME or qa_key.is_symlink() or not qa_key.is_file():
            raise ValueError("Use an existing regular Companion QA debug keystore with its standard name")
        if qa_key.resolve() == output.resolve() or (output.exists() and qa_key.samefile(output)):
            raise ValueError("The APK output must not overwrite the Companion QA debug keystore")
        return qa_key.resolve(), False
    name = COMPANION_QA_KEY_NAME if companion_qa else "gr2-game-debug.keystore"
    key = output.parent / name
    if not unsigned_release and (key.resolve() == output.resolve() or
                                 (key.exists() and output.exists() and key.samefile(output))):
        raise ValueError("The APK output must not overwrite the debug keystore")
    return key, not unsigned_release and not key.exists()


def main():
    parser = argparse.ArgumentParser(description="Package the Android GR2port app")
    parser.add_argument("--sdk", required=True, type=Path)
    parser.add_argument("--jdk", required=True, type=Path)
    parser.add_argument("--library", required=True, type=Path)
    parser.add_argument("--pkg-tool", required=True, type=Path,
                        help="Standalone Android ARM64 ps4-pkg-tool executable")
    parser.add_argument("--output", required=True, type=Path)
    parser.add_argument("--turnip-driver", type=Path)
    parser.add_argument("--hooks-dir", type=Path)
    parser.add_argument("--libcxx", type=Path, help="NDK libc++_shared.so if the game links it")
    parser.add_argument("--ffmpeg-dir", type=Path, help="FFmpeg install prefix for Android ARM64")
    parser.add_argument("--openal", type=Path, help="Android ARM64 libopenal.so")
    mode = parser.add_mutually_exclusive_group()
    mode.add_argument("--unsigned-release", action="store_true",
                        help="Build a non-debuggable, aligned APK for external signing")
    mode.add_argument("--companion-qa", action="store_true",
                      help="Build a separately installable debug APK with isolated app data")
    parser.add_argument("--companion-qa-keystore", type=Path,
                        help="Use an existing dedicated Companion QA debug key instead of the output folder's key")
    parser.add_argument("--version-name", default="0.1-dev")
    parser.add_argument("--version-code", type=int, default=1)
    parser.add_argument("--license-bundle", type=Path, help="Additional third-party license notices")
    args = parser.parse_args()
    if args.version_code < 1:
        parser.error("--version-code must be positive")
    if bool(args.ffmpeg_dir) != bool(args.openal):
        parser.error("--ffmpeg-dir and --openal must be provided together")
    if args.unsigned_release and not (args.ffmpeg_dir and args.license_bundle):
        parser.error("--unsigned-release requires the shared media libraries and --license-bundle")

    try:
        debug_key, create_debug_key = select_debug_key(args.output, companion_qa=args.companion_qa,
                                                       unsigned_release=args.unsigned_release,
                                                       qa_key=args.companion_qa_keystore)
    except (OSError, ValueError) as error:
        parser.error(str(error))

    source = Path(__file__).resolve().parents[2]
    app = source / "android" / "app"
    sdl = source / "externals" / "sdl3" / "android-project" / "app" / "src" / "main" / "java"
    controller_patch = source / "android" / "patches" / "sdl-android-joystick-lock.patch"
    tools = args.sdk.resolve() / "build-tools" / "36.0.0"
    platform = args.sdk.resolve() / "platforms" / "android-36" / "android.jar"
    jdk = args.jdk.resolve()
    exe = ".exe" if os.name == "nt" else ""
    bat = ".bat" if os.name == "nt" else ""
    aapt = tools / f"aapt2{exe}"
    d8 = tools / f"d8{bat}"
    align = tools / f"zipalign{exe}"
    signer = tools / f"apksigner{bat}"
    javac = jdk / "bin" / f"javac{exe}"
    keytool = jdk / "bin" / f"keytool{exe}"
    env = os.environ | {"JAVA_HOME": str(jdk)}

    libraries = {"libgr2port.so": args.library, "libgr2_pkg_tool.so": args.pkg_tool}
    if args.libcxx:
        libraries["libc++_shared.so"] = args.libcxx
    if args.ffmpeg_dir:
        libraries.update({name: args.ffmpeg_dir / "lib" / name for name in FFMPEG_LIBRARIES})
        libraries["libopenal.so"] = args.openal
    if args.turnip_driver and not args.hooks_dir:
        parser.error("--turnip-driver requires --hooks-dir")
    if args.turnip_driver:
        libraries["libvulkan_freedreno.so"] = args.turnip_driver
    if args.hooks_dir:
        for name in ("libmain_hook.so", "libfile_redirect_hook.so", "libgsl_alloc_hook.so",
                     "libhook_impl.so"):
            libraries[name] = args.hooks_dir / name
    controller_path = Path("org/libsdl/app/SDLControllerManager.java")
    if not (sdl / controller_path).is_file():
        parser.error(f"Initialize the SDL submodule: missing {sdl / controller_path}")
    for path in (aapt, d8, align, signer, javac, keytool, platform, *libraries.values()):
        if not path.is_file():
            parser.error(f"Missing required file: {path}")
    for path in libraries.values():
        try:
            verify_native_library(path)
        except (OSError, ValueError) as error:
            parser.error(f"{path}: {error}")

    def run(*command):
        subprocess.run(command, env=env, check=True)

    args.output.parent.mkdir(parents=True, exist_ok=True)
    password = "pass:android"
    if create_debug_key:
        run(keytool, "-genkeypair", "-keystore", debug_key, "-storepass", "android",
            "-keypass", "android", "-alias", "androiddebugkey", "-keyalg", "RSA", "-keysize",
            "2048", "-validity", "3650", "-dname", "CN=GR2port Debug")

    with TemporaryDirectory(dir=args.output.parent) as temp:
        work = Path(temp)
        sdl_sources = copytree(sdl, work / "sdl")
        controller = sdl_sources / controller_path
        controller.write_bytes(controller.read_bytes().replace(b"\r\n", b"\n"))
        # Keep git apply from filtering patch paths against the enclosing worktree.
        patch_env = env | {"GIT_CEILING_DIRECTORIES": str(work.resolve())}
        patch = controller_patch.read_bytes().replace(b"\r\n", b"\n")
        subprocess.run(("git", "apply", "--no-index", "-"), cwd=sdl_sources,
                       input=patch, env=patch_env, check=True)
        java = sorted(sdl_sources.rglob("*.java")) + sorted((app / "java").rglob("*.java"))
        classes = work / "classes"
        classes.mkdir()
        run(javac, "-encoding", "UTF-8", "-source", "11", "-target", "11", "-classpath",
            platform, "-d", classes, *java)
        jar = work / "app.jar"
        with ZipFile(jar, "w") as archive:
            for entry in sorted(classes.rglob("*.class")):
                archive.write(entry, entry.relative_to(classes).as_posix())
        run(d8, "--min-api", "33", "--lib", platform, "--output", work, jar)

        unaligned = work / "unaligned.apk"
        aligned = work / "aligned.apk"
        resources = work / "resources.zip"
        run(aapt, "compile", "--dir", app / "res", "-o", resources)
        manifest = work / "AndroidManifest.xml"
        android_ns = "http://schemas.android.com/apk/res/android"
        ElementTree.register_namespace("android", android_ns)
        manifest_tree = ElementTree.parse(app / "AndroidManifest.xml")
        configure_manifest(manifest_tree, args.version_code, args.version_name,
                           args.unsigned_release, args.companion_qa)
        manifest_tree.write(manifest, encoding="utf-8", xml_declaration=True)
        run(aapt, "link", "-I", platform, "--manifest", manifest, "-o", unaligned, resources)
        if args.companion_qa:
            verify_qa_badging(subprocess.check_output(
                [aapt, "dump", "badging", unaligned], env=env, text=True, encoding="utf-8"))
        with ZipFile(unaligned, "a", compression=ZIP_STORED) as apk:
            apk.write(work / "classes.dex", "classes.dex")
            for artwork in ("splash.jpg", "logo.png"):
                apk.write(source / "src" / "resources" / "launcher" / artwork,
                          "assets/launcher/" + artwork)
            apk.write(app / "ps4-pkg-tool-license.txt", "assets/licenses/ps4-pkg-tool.txt")
            apk.write(source / "LICENSE", "assets/licenses/GPL-2.0.txt")
            apk.write(app / "gsr2-license.txt", "assets/licenses/gsr2.txt")
            if args.license_bundle:
                apk.write(args.license_bundle, "assets/licenses/third-party.txt")
            for name, path in libraries.items():
                apk.write(path, f"lib/arm64-v8a/{name}")
        run(align, "-P", "16", "-f", "4", unaligned, aligned)
        if args.unsigned_release:
            aligned.replace(args.output)
        else:
            run(signer, "sign", "--ks", debug_key, "--ks-key-alias", "androiddebugkey", "--ks-pass",
                password, "--key-pass", password, "--out", args.output, aligned)

    run(align, "-c", "-P", "16", "4", args.output)
    if not args.unsigned_release:
        run(signer, "verify", "--verbose", args.output)


if __name__ == "__main__":
    main()
