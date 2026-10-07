#!/usr/bin/env python3
"""Validate the public Maven payload and assemble an unsigned review bundle."""
import argparse
import hashlib
import re
import shutil
import xml.etree.ElementTree as ET
from pathlib import Path
from zipfile import ZipFile

ROOT = Path(__file__).resolve().parents[1]
NS = {"m": "http://maven.apache.org/POM/4.0.0"}
POMS = ("sendmail-parent", "sendmail-bom")
LIBRARIES = ("sendmail-core", "sendmail-smtp-javax", "sendmail-smtp-jakarta",
             "sendmail-remote-fs", "sendmail-spring-boot4-starter")


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--version", required=True)
    parser.add_argument("--output", type=Path, default=ROOT / "target" / "distribution")
    args = parser.parse_args()
    if not re.fullmatch(r"(0|[1-9]\d*)\.(0|[1-9]\d*)\.(0|[1-9]\d*)", args.version):
        parser.error("A stable X.Y.Z version is required")
    output = args.output.resolve()
    output.mkdir(parents=True, exist_ok=True)
    if any(output.iterdir()):
        parser.error("Use an empty output directory to avoid mixing releases")
    files = []
    for artifact in POMS + LIBRARIES:
        module = ROOT if artifact == "sendmail-parent" else ROOT / artifact
        pom = module / ".flattened-pom.xml"
        project = ET.parse(pom)
        version = project.findtext("m:version", namespaces=NS) or project.findtext("m:parent/m:version", namespaces=NS)
        if version != args.version or "${revision}" in pom.read_text(encoding="utf-8"):
            raise ValueError(f"Unresolved or incorrect version in {pom}")
        destination = output / f"{artifact}-{args.version}.pom"
        shutil.copyfile(pom, destination)
        files.append(destination)
        if artifact in POMS:
            continue
        expected_major = 61 if artifact in ("sendmail-smtp-jakarta", "sendmail-spring-boot4-starter") else 52
        for classifier in ("", "-sources", "-javadoc"):
            jar = module / "target" / f"{artifact}-{args.version}{classifier}.jar"
            with ZipFile(jar) as archive:
                for notice in ("LICENSE", "NOTICE"):
                    if archive.read(f"META-INF/{notice}") != (ROOT / notice).read_bytes():
                        raise ValueError(f"Incorrect {notice} in {jar}")
                if not classifier:
                    classes = [name for name in archive.namelist() if name.endswith(".class")]
                    if not classes:
                        raise ValueError(f"Empty binary JAR: {jar}")
                    for name in classes:
                        data = archive.read(name)
                        if data[:4] != b"\xca\xfe\xba\xbe" or int.from_bytes(data[6:8], "big") != expected_major:
                            raise ValueError(f"Wrong Java target in {jar}: {name}")
                elif classifier == "-sources" and not any(name.endswith(".java") for name in archive.namelist()):
                    raise ValueError(f"Empty sources: {jar}")
                elif classifier == "-javadoc" and "index.html" not in archive.namelist():
                    raise ValueError(f"Missing Javadoc index: {jar}")
            destination = output / jar.name
            shutil.copyfile(jar, destination)
            files.append(destination)
    checksums = "".join(f"{hashlib.sha256(file.read_bytes()).hexdigest()}  {file.name}\n" for file in sorted(files))
    (output / "SHA256SUMS").write_text(checksums, encoding="utf-8", newline="\n")
    print(f"Validated {len(files)} artifacts: resolved POMs, Java targets, sources, Javadoc and Apache notices.")


if __name__ == "__main__":
    main()
