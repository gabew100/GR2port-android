#!/usr/bin/env python3
# SPDX-License-Identifier: GPL-2.0-or-later

import argparse
from pathlib import Path
import re
from zipfile import ZipFile


def main():
    parser = argparse.ArgumentParser(description="Collect Android dependency notices")
    parser.add_argument("--ndk", type=Path, required=True)
    parser.add_argument("--reference-apk", type=Path, required=True)
    parser.add_argument("--output", type=Path, required=True)
    args = parser.parse_args()
    source = Path(__file__).resolve().parents[2]
    trees = ("externals", "third_party", "LICENSES", "out/ffmpeg-source",
             "out/fex-source", "out/adrenotools-source", "out/ps4-pkg-tools")
    notice_name = re.compile(r"^(licen[cs]e|copying|copyright|notice|authors)([._ -]|$)", re.I)
    sections = [
        "GR2port Android third-party notices. See android/LICENSES.md for sources and "
        "instructions for substituting modified FFmpeg and OpenAL Soft libraries.",
        (source / "REUSE.toml").read_text(encoding="utf-8"),
    ]
    for tree in trees:
        root = source / tree
        if not root.is_dir():
            raise FileNotFoundError(root)
        paths = sorted(path for path in root.rglob("*") if path.is_file()
                       and ".git" not in path.relative_to(root).parts
                       and not path.relative_to(source).is_relative_to("externals/aacdec/fdk-aac")
                       and (tree == "LICENSES" or notice_name.match(path.name))
                       and path.suffix.lower() in ("", ".txt", ".md", ".rst", ".html", ".1", ".0", ".license"))
        if not paths:
            raise ValueError(f"No license documents found in {root}")
        for path in paths:
            if path.stat().st_size:
                sections.append(f"{path.relative_to(source).as_posix()}\n\n"
                                + path.read_text(encoding="utf-8", errors="replace"))
    with ZipFile(args.reference_apk) as archive:
        notices = archive.read("assets/licenses.txt").decode("utf-8")
        if "Mesa" not in notices or "Turnip" not in notices:
            raise ValueError("Missing Turnip notices in the pinned driver distribution")
        sections.append("Notices from the pinned upstream Turnip distribution\n\n" + notices)
    sections.append("Android NDK toolchain notices\n\n" +
                    (args.ndk / "NOTICE.toolchain").read_text(encoding="utf-8", errors="replace"))
    args.output.parent.mkdir(parents=True, exist_ok=True)
    args.output.write_text("\n\n".join(sections) + "\n", encoding="utf-8")


if __name__ == "__main__":
    main()
