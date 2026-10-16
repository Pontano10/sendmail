#!/usr/bin/env python3
"""Write GitHub Release notes for one version from CHANGELOG.md."""
import argparse
import re
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]


def section(changelog, version):
    """Return the body under '## <version>' up to the next second-level heading."""
    heading = re.compile(r"^## " + re.escape(version) + r"(\s|$)", re.MULTILINE)
    match = heading.search(changelog)
    if not match:
        raise SystemExit(f"CHANGELOG.md has no '## {version}' section")
    line_end = changelog.find("\n", match.start())
    start = len(changelog) if line_end < 0 else line_end + 1
    following = re.compile(r"^## ", re.MULTILINE).search(changelog, start)
    body = changelog[start:following.start() if following else len(changelog)].strip()
    if not body:
        raise SystemExit(f"CHANGELOG.md section for {version} is empty")
    return body


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--version", required=True)
    parser.add_argument("--output", type=Path, required=True)
    args = parser.parse_args()
    body = section((ROOT / "CHANGELOG.md").read_text(encoding="utf-8"), args.version)
    notes = f"""{body}

## Instalación

```xml
<dependency>
  <groupId>es.construk.sendmail</groupId>
  <artifactId>sendmail-bom</artifactId>
  <version>{args.version}</version>
  <type>pom</type>
  <scope>import</scope>
</dependency>
```

Los JAR adjuntos son la distribución validada antes de publicar, sin firmar; las versiones firmadas se resuelven desde Maven Central. `SHA256SUMS` permite comprobarlos.
"""
    args.output.write_text(notes, encoding="utf-8", newline="\n")
    print(f"Release notes for {args.version} written to {args.output}")


if __name__ == "__main__":
    main()
