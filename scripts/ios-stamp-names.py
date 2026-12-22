#!/usr/bin/env python3
"""Writes the iPad's stamp, stamp group and anatomy names (iosApp/Stamps.xcstrings) from Android's translated resources.

Run it after adding or renaming a stamp: python3 scripts/ios-stamp-names.py
"""
import json
import re
import xml.etree.ElementTree as ET
from pathlib import Path

MOBILE = Path(__file__).resolve().parent.parent / "apps/mobile"
KOTLIN = MOBILE / "androidApp/src/main/kotlin/com/allient/folio"
RES = MOBILE / "androidApp/src/main/res"
LANGUAGES = {"en": "values", "es": "values-es", "pt-BR": "values-pt-rBR", "fr": "values-fr", "de": "values-de", "hi": "values-hi", "zh-Hans": "values-zh"}


def strings(folder: str) -> dict[str, str]:
    found = {}
    for file in sorted((RES / folder).glob("strings*.xml")):
        for item in ET.parse(file).getroot().iter("string"):
            found[item.get("name")] = re.sub(r"\\(['\"@?\\])", r"\1", item.text or "")
    return found


def main() -> None:
    folders = {tag: name if (RES / name).is_dir() else name.split("-r")[0] for tag, name in LANGUAGES.items()}
    tables = {tag: strings(folder) for tag, folder in folders.items()}
    resources = {}
    for file in ("StampLabelsStudy.kt", "StampLabelsWork.kt", "StampPicker.kt"):
        for stamp, name in re.findall(r'"([\w-]+)" (?:to|->) R\.string\.(\w+)', (KOTLIN / file).read_text()):
            resources["stamp." + stamp] = name
    for name in tables["en"]:
        if name.startswith("stamps_"):
            resources["group." + name.removeprefix("stamps_")] = name
        if name.startswith("block_diagram_"):
            resources["diagram." + name.removeprefix("block_diagram_").replace("_", "-")] = name
    entries = {
        key: {"extractionState": "manual", "localizations": {
            tag: {"stringUnit": {"state": "translated", "value": table[name]}} for tag, table in tables.items()}}
        for key, name in sorted(resources.items())
    }
    target = MOBILE / "iosApp/iosApp/Stamps.xcstrings"
    target.write_text(json.dumps({"sourceLanguage": "en", "strings": entries, "version": "1.0"}, ensure_ascii=False, indent=2) + "\n")
    print(f"{len(entries)} names in {len(tables)} languages")


if __name__ == "__main__":
    main()
