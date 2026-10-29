"""Builds and checks the frontend locale catalogs.

`locales/en.json` is generated: the hand-authored semantic vocabulary
(`locales/_en_semantic.json`) plus a `ui` section whose values are EXACT
copies of the strings found in the HTML/JS by `i18n_scan.py`. Exact values are
what makes the runtime DOM translation work: the translator indexes the English
catalog by source text, so any occurrence of that text in the UI is replaced by
the active language's value for the same key.

Usage (from the project root):

    python tools/i18n_build.py                 # regenerate locales/en.json
    python tools/i18n_build.py --worksheet hi   # list entries not yet translated
    python tools/i18n_build.py --check          # parity + coverage gate
"""

# The console on Windows defaults to a legacy code page; Devanagari must not
# crash the report. Wrapping happens once, in the shared scanner.
import argparse
import json
import os
import re
import sys

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import i18n_scan  # noqa: E402  (same directory)

i18n_scan.force_utf8()  # Devanagari-safe output on legacy consoles

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
LOCALES = os.path.join(ROOT, "frontend", "locales")
SEMANTIC_BASE = os.path.join(LOCALES, "_en_semantic.json")
EN = os.path.join(LOCALES, "en.json")

SLUG_STOP = re.compile(r"[^\w\s]+")
SLUG_WS = re.compile(r"\s+")


def slugify(text, max_words=7):
    clean = SLUG_STOP.sub(" ", text.lower())
    words = [w for w in SLUG_WS.split(clean.strip()) if w]
    slug = "_".join(words[:max_words])
    return slug[:64] or "string"


def build_en():
    with open(SEMANTIC_BASE, encoding="utf-8") as fh:
        catalog = json.load(fh)

    # Strings already covered by the semantic vocabulary are dropped: the
    # runtime indexes the English catalog by source text, so "Apply" resolves
    # through common.apply and needs no duplicate ui entry.
    covered = set(flatten(catalog).values())
    ui = {}
    used = {}
    for text in sorted(i18n_scan.collect()):
        if text in covered:
            continue
        base = slugify(text)
        slug = base
        if slug in used:
            used[base] += 1
            slug = "%s_%d" % (base, used[base])
        else:
            used[base] = 1
        ui[slug] = text
    catalog["ui"] = ui
    return catalog


def write_en(catalog):
    with open(EN, "w", encoding="utf-8") as fh:
        json.dump(catalog, fh, ensure_ascii=False, indent=2, sort_keys=False)
        fh.write("\n")


def load(path):
    with open(path, encoding="utf-8") as fh:
        return json.load(fh)


def flatten(catalog, prefix=""):
    flat = {}
    for key, value in catalog.items():
        if key.startswith("_"):
            continue
        full = prefix + key
        if isinstance(value, dict):
            flat.update(flatten(value, full + "."))
        else:
            flat[full] = value
    return flat


def prune(path, keep, label):
    """Drop entries the English catalog no longer has.

    A translated key whose source string was renamed or removed is dead weight:
    it can never be reached, and it hides the fact that the catalogs have
    drifted apart. Removing it keeps every language file an exact mirror of the
    English keys, which is what makes adding a language a copy-and-translate
    job.
    """
    catalog = load(path)
    removed = []

    def walk(node, prefix=""):
        for key in list(node):
            full = prefix + key
            value = node[key]
            if isinstance(value, dict):
                walk(value, full + ".")
                if not value and full:
                    del node[key]
            elif full not in keep:
                removed.append(full)
                del node[key]

    walk(catalog)
    if removed:
        with open(path, "w", encoding="utf-8") as fh:
            json.dump(catalog, fh, ensure_ascii=False, indent=2)
            fh.write("\n")
        print("%s: pruned %d stale key(s): %s"
              % (label, len(removed), ", ".join(sorted(removed)[:8])))    
    return removed


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("--worksheet", choices=i18n_scan.LANGS)
    parser.add_argument("--check", action="store_true")
    args = parser.parse_args()

    english = build_en()
    write_en(english)
    en_flat = flatten(english)
    print("built locales/en.json: %d entries (%d semantic + %d ui)"
          % (len(en_flat), len(en_flat) - len(english["ui"]), len(english["ui"])))

    if not args.worksheet:
        for lang in ("hi", "mr"):
            tpath = os.path.join(LOCALES, "%s.json" % lang)
            if os.path.exists(tpath):
                prune(tpath, en_flat, lang)

    if args.worksheet:
        lang = args.worksheet
        path = os.path.join(LOCALES, "%s.json" % lang)
        current = flatten(load(path)) if os.path.exists(path) else {}
        todo = [(k, v) for k, v in en_flat.items() if current.get(k) in (None, "", v) and k.startswith("ui.")]
        print("\n%d ui strings need a %s translation:" % (len(todo), lang))
        for key, value in todo:
            print("%s\t%s" % (key, value))
        return 0

    if args.check:
        failures = 0
        index = {v: k for k, v in en_flat.items()}
        for lang in ("hi", "mr"):
            path = os.path.join(LOCALES, "%s.json" % lang)
            if not os.path.exists(path):
                print("%s: MISSING FILE" % lang)
                failures += 1
                continue
            flat = flatten(load(path))
            missing = [k for k in en_flat if k not in flat]
            untranslated = [k for k, v in flat.items() if k in en_flat and v == en_flat[k]]
            print("%s: %d/%d keys, %d missing, %d untranslated"
                  % (lang, len(flat), len(en_flat), len(missing), len(untranslated)))
            if missing:
                failures += 1
                print("   first missing: " + ", ".join(sorted(missing)[:10]))
            uncovered = [t for t in i18n_scan.collect() if t not in index]
            print("%s: %d UI strings have no English catalog entry" % (lang, len(uncovered)))
            if uncovered:
                failures += 1
                for text in sorted(uncovered)[:15]:
                    print("   " + text[:100])
        return 1 if failures else 0
    return 0


if __name__ == "__main__":
    sys.exit(main())
