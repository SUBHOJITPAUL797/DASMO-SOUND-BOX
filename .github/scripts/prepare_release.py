#!/usr/bin/env python3
"""
Release helper for GitHub Actions CI/CD.
Supports:
  - bump: computes next semantic version & versionCode, updates app/build.gradle.kts,
          and writes outputs to GITHUB_OUTPUT (or stdout).
  - finalize: generates release notes with git changelog + SHA-256 checksum table
              and updates RELEASE.md cleanly.
"""

from __future__ import annotations

import argparse
import os
import re
import subprocess
import sys
from datetime import datetime, timezone
from pathlib import Path
from typing import Optional, Tuple


GRADLE_FILE = Path("app/build.gradle.kts")
RELEASE_MD = Path("RELEASE.md")


def run_git(*args: str, check: bool = True) -> str:
    res = subprocess.run(
        ["git", *args],
        stdout=subprocess.PIPE,
        stderr=subprocess.PIPE,
        text=True,
        check=check,
    )
    return res.stdout.strip()


def parse_semver(ver: str) -> Tuple[int, int, int]:
    cleaned = ver.strip().lstrip("vV")
    parts = [int(p) for p in re.findall(r"\d+", cleaned)[:3]]
    while len(parts) < 3:
        parts.append(0)
    return parts[0], parts[1], parts[2]


def format_semver(parts: Tuple[int, int, int]) -> str:
    return f"{parts[0]}.{parts[1]}.{parts[2]}"


def bump_semver(parts: Tuple[int, int, int], bump_type: str) -> Tuple[int, int, int]:
    major, minor, patch = parts
    if bump_type == "major":
        return (major + 1, 0, 0)
    if bump_type == "minor":
        return (major, minor + 1, 0)
    return (major, minor, patch + 1)


def read_gradle_version(text: str) -> Tuple[int, str]:
    code_m = re.search(r"versionCode\s*=\s*(\d+)", text)
    name_m = re.search(r'versionName\s*=\s*"([^"]+)"', text)
    if not code_m or not name_m:
        raise RuntimeError("Could not find versionCode or versionName in app/build.gradle.kts")
    return int(code_m.group(1)), name_m.group(1)


def get_existing_tags() -> list[str]:
    out = run_git("tag", "-l", "v*", check=False)
    tags = [t.strip() for t in out.splitlines() if t.strip()]
    tags.sort(key=parse_semver)
    return tags


def read_tag_version_code(tag: str) -> int:
    try:
        content = run_git("show", f"{tag}:app/build.gradle.kts")
        code, _ = read_gradle_version(content)
        return code
    except Exception:
        return 0


def set_github_output(values: dict[str, str]) -> None:
    out_path = os.environ.get("GITHUB_OUTPUT")
    if out_path:
        with open(out_path, "a", encoding="utf-8") as f:
            for k, v in values.items():
                f.write(f"{k}={v}\n")
    for k, v in values.items():
        print(f"{k}={v}")


def cmd_bump(args: argparse.Namespace) -> None:
    gradle_text = GRADLE_FILE.read_text(encoding="utf-8")
    current_code, current_name = read_gradle_version(gradle_text)
    current_ver = parse_semver(current_name)

    existing_tags = get_existing_tags()
    tag_set = set(existing_tags)
    prev_tag = existing_tags[-1] if existing_tags else ""
    highest_tag_ver = parse_semver(prev_tag) if prev_tag else (0, 0, 0)
    highest_tag_code = read_tag_version_code(prev_tag) if prev_tag else 0

    # If the developer already bumped versionName in this commit above the latest tag
    # and the corresponding tag does not exist yet, preserve that versionName.
    if current_ver > highest_tag_ver and f"v{format_semver(current_ver)}" not in tag_set:
        new_ver = current_ver
        new_code = max(current_code, highest_tag_code + 1)
    else:
        base_ver = max(current_ver, highest_tag_ver)
        new_ver = bump_semver(base_ver, args.bump_type)
        while f"v{format_semver(new_ver)}" in tag_set:
            new_ver = bump_semver(new_ver, "patch")
        new_code = max(current_code, highest_tag_code) + 1

    new_name = format_semver(new_ver)

    if not args.dry_run:
        updated = re.sub(
            r"(versionCode\s*=\s*)\d+",
            rf"\g<1>{new_code}",
            gradle_text,
            count=1,
        )
        updated = re.sub(
            r'(versionName\s*=\s*)"[^"]+"',
            rf'\g<1>"{new_name}"',
            updated,
            count=1,
        )
        GRADLE_FILE.write_text(updated, encoding="utf-8")

    set_github_output({
        "VERSION": new_name,
        "TAG": f"v{new_name}",
        "VERSION_CODE": str(new_code),
        "PREV_TAG": prev_tag,
    })


def collect_changes(prev_tag: str) -> list[str]:
    rev_range = f"{prev_tag}..HEAD" if prev_tag else "HEAD~10..HEAD"
    try:
        log_out = run_git("log", rev_range, "--pretty=format:- %s (`%h`)", check=False)
    except Exception:
        log_out = ""
    lines = []
    for line in log_out.splitlines():
        s = line.strip()
        if not s:
            continue
        if "[skip ci]" in s or s.startswith("- chore(release):") or s.startswith("- chore: bump version"):
            continue
        lines.append(s)
    if not lines:
        lines.append("- Automated build, security audit, and stability release.")
    return lines[:25]


def cmd_finalize(args: argparse.Namespace) -> None:
    tag = f"v{args.version}"
    size_mb = args.apk_size_bytes / (1024 * 1024)
    now_str = datetime.now(timezone.utc).strftime("%B %Y")
    changes = collect_changes(args.prev_tag)
    changes_block = "\n".join(changes)

    notes = f"""# {args.emoji} {args.app_name} {tag} — Automated Verified Release

### 🏷️ Metadata
- **Version:** `{tag}`
- **versionCode:** `{args.version_code}`
- **Package:** `{args.package_id}`
- **Channel:** Production (Stable)
- **Minimum OS:** Android 7.0 (API Level 24)
- **Target OS:** Android 15 (API Level 36)
- **Release Date:** {now_str}

---

### 🚀 Changes in This Release

{changes_block}

---

### ✅ CI/CD Test & Security Audit
- Passed unit & Robolectric test suite (`:app:testDebugUnitTest`).
- Passed release lint gate (`lintVitalRelease`) and release signature verification (`apksigner verify`).

---

### 📦 Artifacts & Downloads

| File | Type | Target Architecture | Size | Checksum (SHA-256) |
| :--- | :--- | :--- | :--- | :--- |
| [`{args.apk_name}`](https://github.com/{args.repo_slug}/releases/download/{tag}/{args.apk_name}) | Production APK | Universal (arm64-v8a, armeabi-v7a, x86_64) | {size_mb:.2f} MB ({args.apk_size_bytes:,} bytes) | `{args.sha256}` |
"""

    out_notes = Path(args.out_notes)
    out_notes.parent.mkdir(parents=True, exist_ok=True)
    out_notes.write_text(notes, encoding="utf-8")

    if not args.dry_run and RELEASE_MD.exists():
        md_text = RELEASE_MD.read_text(encoding="utf-8")
        # Update optional section header "## 📋 GitHub Release Notes (vX.Y.Z)"
        md_text = re.sub(
            r"(## 📋 GitHub Release Notes )\(v[^\)]+\)",
            rf"\g<1>({tag})",
            md_text,
            count=1,
        )
        # Replace the first ```markdown ... ``` block
        md_text = re.sub(
            r"```markdown\r?\n.*?```",
            f"```markdown\n{notes.strip()}\n```",
            md_text,
            count=1,
            flags=re.DOTALL,
        )
        # Update Current Production Release summary if formatted like DASMO-APP-LOCK
        md_text = re.sub(
            r"(## 🚀 Current Production Release: )v[^\r\n]+",
            rf"\g<1>{tag}",
            md_text,
            count=1,
        )
        md_text = re.sub(
            r"(- \*\*Tag:\*\* `)v[^`]+(`)",
            rf"\g<1>{tag}\g<2>",
            md_text,
            count=1,
        )
        md_text = re.sub(
            r"(- \*\*Version Code:\*\* `)\d+(`)",
            rf"\g<1>{args.version_code}\g<2>",
            md_text,
            count=1,
        )
        md_text = re.sub(
            r"(- \*\*Version Name:\*\* `)[^`]+(`)",
            rf"\g<1>{args.version}\g<2>",
            md_text,
            count=1,
        )
        RELEASE_MD.write_text(md_text, encoding="utf-8")


def main() -> int:
    parser = argparse.ArgumentParser(description="CI/CD release helper")
    sub = parser.add_subparsers(dest="cmd", required=True)

    p_bump = sub.add_parser("bump")
    p_bump.add_argument("--bump-type", choices=["patch", "minor", "major"], default="patch")
    p_bump.add_argument("--dry-run", action="store_true")

    p_fin = sub.add_parser("finalize")
    p_fin.add_argument("--version", required=True)
    p_fin.add_argument("--version-code", required=True)
    p_fin.add_argument("--prev-tag", default="")
    p_fin.add_argument("--apk-name", required=True)
    p_fin.add_argument("--apk-size-bytes", type=int, required=True)
    p_fin.add_argument("--sha256", required=True)
    p_fin.add_argument("--app-name", required=True)
    p_fin.add_argument("--emoji", default="🚀")
    p_fin.add_argument("--package-id", required=True)
    p_fin.add_argument("--repo-slug", required=True)
    p_fin.add_argument("--out-notes", required=True)
    p_fin.add_argument("--dry-run", action="store_true")

    args = parser.parse_args()
    if args.cmd == "bump":
        cmd_bump(args)
    elif args.cmd == "finalize":
        cmd_finalize(args)
    return 0


if __name__ == "__main__":
    sys.exit(main())
