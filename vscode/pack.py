#!/usr/bin/env python3
"""Собрать .vsix расширения gitver без vsce и npm.

vsix — это zip: манифест для установщика, типы содержимого и папка расширения
под extension/. Зависимостей у расширения нет, сеть не нужна.

    python3 vscode/pack.py [-o файл.vsix] [--version X.Y.Z]

Без --version версия берётся из ближайшего тега vscode-vX.Y.Z (не ниже
package.json).
"""
import argparse
import json
import os
import re
import subprocess
import zipfile
from xml.sax.saxutils import escape, quoteattr

HERE = os.path.dirname(os.path.abspath(__file__))
FILES = ["package.json", "extension.js", "README.md"]
TAG_PREFIX = "vscode-v"
SEMVER = re.compile(r"^[0-9]+\.[0-9]+\.[0-9]+$")

CONTENT_TYPES = """<?xml version="1.0" encoding="utf-8"?>
<Types xmlns="http://schemas.openxmlformats.org/package/2006/content-types">
<Default Extension=".json" ContentType="application/json"/>
<Default Extension=".js" ContentType="application/javascript"/>
<Default Extension=".md" ContentType="text/markdown"/>
<Default Extension=".vsixmanifest" ContentType="text/xml"/>
</Types>
"""


def manifest(pkg):
    deps = ",".join(pkg.get("extensionDependencies", []))
    return """<?xml version="1.0" encoding="utf-8"?>
<PackageManifest Version="2.0.0" xmlns="http://schemas.microsoft.com/developer/vsx-schema/2011" xmlns:d="http://schemas.microsoft.com/developer/vsx-schema-design/2011">
  <Metadata>
    <Identity Language="en-US" Id=%s Version=%s Publisher=%s />
    <DisplayName>%s</DisplayName>
    <Description xml:space="preserve">%s</Description>
    <Tags>%s</Tags>
    <Categories>%s</Categories>
    <GalleryFlags>Public</GalleryFlags>
    <Properties>
      <Property Id="Microsoft.VisualStudio.Code.Engine" Value=%s />
      <Property Id="Microsoft.VisualStudio.Code.ExtensionDependencies" Value=%s />
      <Property Id="Microsoft.VisualStudio.Code.ExtensionKind" Value="workspace" />
    </Properties>
  </Metadata>
  <Installation>
    <InstallationTarget Id="Microsoft.VisualStudio.Code"/>
  </Installation>
  <Dependencies/>
  <Assets>
    <Asset Type="Microsoft.VisualStudio.Code.Manifest" Path="extension/package.json" Addressable="true" />
    <Asset Type="Microsoft.VisualStudio.Services.Content.Details" Path="extension/README.md" Addressable="true" />
  </Assets>
</PackageManifest>
""" % (quoteattr(pkg["name"]), quoteattr(pkg["version"]), quoteattr(pkg["publisher"]),
       escape(pkg["displayName"]), escape(pkg["description"]),
       escape(",".join(pkg.get("keywords", []))), escape(",".join(pkg.get("categories", []))),
       quoteattr(pkg["engines"]["vscode"]), quoteattr(deps))


def key(v):
    return tuple(int(x) for x in v.split("."))


def default_version():
    with open(os.path.join(HERE, "package.json"), encoding="utf-8") as fh:
        floor = json.load(fh)["version"]
    r = subprocess.run(["git", "-C", HERE, "describe", "--tags", "--abbrev=0", "--match", TAG_PREFIX + "*"],
                       capture_output=True, text=True)
    tag = r.stdout.strip()[len(TAG_PREFIX):] if r.returncode == 0 else ""
    return max([v for v in (tag, floor) if SEMVER.match(v)], key=key)


def write(z, arcname, data):
    info = zipfile.ZipInfo(arcname, date_time=(2020, 1, 1, 0, 0, 0))
    info.compress_type = zipfile.ZIP_DEFLATED
    info.external_attr = (0o100644) << 16
    z.writestr(info, data)


def build(output, version, src=HERE):
    with open(os.path.join(src, "package.json"), encoding="utf-8") as fh:
        pkg = json.load(fh)
    pkg["version"] = version
    with zipfile.ZipFile(output, "w", zipfile.ZIP_DEFLATED) as z:
        write(z, "[Content_Types].xml", CONTENT_TYPES)
        write(z, "extension.vsixmanifest", manifest(pkg))
        for rel in FILES:
            if rel == "package.json":
                data = json.dumps(pkg, ensure_ascii=False, indent=2) + "\n"
            else:
                with open(os.path.join(src, rel), "rb") as fh:
                    data = fh.read()
            write(z, "extension/" + rel, data)
    return output


def main():
    ap = argparse.ArgumentParser(description=__doc__.split("\n")[0])
    ap.add_argument("-o", "--output")
    ap.add_argument("--version", help="X.Y.Z; по умолчанию — по тегу vscode-vX.Y.Z")
    args = ap.parse_args()
    version = args.version or default_version()
    if not SEMVER.match(version):
        ap.error("--version должна быть X.Y.Z, получено: %r" % version)
    print(build(args.output or os.path.join(HERE, "vscode-gitver-%s.vsix" % version), version))


if __name__ == "__main__":
    main()
