#!/usr/bin/env python3
"""Regenerates apps/mobile/androidApp/src/main/assets/emoji-keywords/<lang>.tsv from Unicode CLDR annotations.

Only the emoji Folio offers as stickers (the string literals in StickerSets.kt) are kept. Each line is
`emoji TAB keyword|keyword|...` (the CLDR short name first). Run with:

    python3 -I scripts/emoji-keywords.py <dir holding cldr-annotations-full/<lang>/annotations.json
                                          and derived/<lang>.json>

Fetch the data from jsdelivr, e.g. (pinned release 48.2.0):
    https://cdn.jsdelivr.net/npm/cldr-annotations-full@48.2.0/annotations/<lang>/annotations.json
    https://cdn.jsdelivr.net/npm/cldr-annotations-derived-full@48.2.0/annotationsDerived/<lang>/annotations.json
"""
import json, re, sys
from pathlib import Path

LANGS = ["en", "es", "pt", "fr", "de", "hi", "zh", "tr"]
ROOT = Path(__file__).resolve().parent.parent
SOURCE = ROOT / "apps/mobile/shared/src/commonMain/kotlin/com/allient/folio/StickerSets.kt"
OUT = ROOT / "apps/mobile/androidApp/src/main/assets/emoji-keywords"
FE0F = "️"


def folio_emoji():
    """Every emoji in a quoted literal of StickerSets.kt, in order of appearance, without duplicates."""
    found = []
    for literal in re.findall(r'"([^"\n]*)"', SOURCE.read_text(encoding="utf-8")):
        i = 0
        while i < len(literal):
            c = literal[i]
            if ord(c) >= 0x2190:
                j = i + 1
                while j < len(literal) and literal[j] == FE0F:
                    j += 1
                unit = literal[i:j].replace(FE0F, "")
                if unit not in found:
                    found.append(unit)
                i = j
            else:
                i += 1
    return found


def lookup(table, emoji):
    for key in (emoji, emoji + FE0F):
        if key in table:
            return table[key]
    return None


def main(data):
    data = Path(data)
    emoji = folio_emoji()
    OUT.mkdir(parents=True, exist_ok=True)
    for lang in LANGS:
        main_t = json.loads((data / "cldr-annotations-full" / lang / "annotations.json").read_text(encoding="utf-8"))["annotations"]["annotations"]
        derived_p = data / "derived" / f"{lang}.json"
        derived_t = json.loads(derived_p.read_text(encoding="utf-8"))["annotationsDerived"]["annotations"] if derived_p.exists() else {}
        lines, missing = [], []
        for e in emoji:
            entry = lookup(main_t, e) or lookup(derived_t, e)
            if not entry:
                missing.append(e)
                continue
            words = []
            for w in entry.get("tts", []) + entry.get("default", []):
                if w not in words and "|" not in w and "\t" not in w:
                    words.append(w)
            lines.append(e + "\t" + "|".join(words))
        (OUT / f"{lang}.tsv").write_text("\n".join(lines) + "\n", encoding="utf-8")
        print(lang, len(lines), "emoji", "missing:", "".join(missing) or "none")


if __name__ == "__main__":
    if len(sys.argv) != 2:
        sys.exit(__doc__)
    main(sys.argv[1])
