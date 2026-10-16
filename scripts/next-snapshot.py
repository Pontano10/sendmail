#!/usr/bin/env python3
"""Move pom.xml to the next patch -SNAPSHOT after a release and date its changelog entry.

Prints the new revision, or nothing when pom.xml no longer declares the released
version (someone already moved main forward)."""
import argparse
import re
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
VERSION = re.compile(r"(0|[1-9]\d*)\.(0|[1-9]\d*)\.(0|[1-9]\d*)")


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--released", required=True)
    parser.add_argument("--date", required=True, help="release date, YYYY-MM-DD")
    parser.add_argument("--root", type=Path, default=ROOT)
    args = parser.parse_args()
    match = VERSION.fullmatch(args.released)
    if not match or not re.fullmatch(r"\d{4}-\d{2}-\d{2}", args.date):
        parser.error("Use --released X.Y.Z and --date YYYY-MM-DD")

    pom = args.root / "pom.xml"
    text = pom.read_text(encoding="utf-8")
    current = f"<revision>{args.released}</revision>"
    if current not in text:
        return
    major, minor, patch = (int(part) for part in match.groups())
    upcoming = f"{major}.{minor}.{patch + 1}"
    pom.write_text(text.replace(current, f"<revision>{upcoming}-SNAPSHOT</revision>", 1),
                   encoding="utf-8", newline="")

    changelog = args.root / "CHANGELOG.md"
    log = changelog.read_text(encoding="utf-8")
    heading = re.compile(r"^## " + re.escape(args.released) + r"\b.*$", re.MULTILINE)
    log, dated = heading.subn(f"## {args.released} — {args.date}", log, count=1)
    if not dated:
        raise SystemExit(f"CHANGELOG.md has no '## {args.released}' section")
    log = log.replace("# Changelog\n\n", f"# Changelog\n\n## {upcoming} — sin publicar\n\n- Sin cambios todavía.\n\n", 1)
    changelog.write_text(log, encoding="utf-8", newline="")
    print(f"{upcoming}-SNAPSHOT")


if __name__ == "__main__":
    main()
