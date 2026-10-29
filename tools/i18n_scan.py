"""UI string scanner for the multilingual frontend.

Walks the static frontend (HTML + JS) and reports every user-facing English
string, so the translation catalog can be checked for completeness.

Usage (from the project root):

    python tools/i18n_scan.py              # inventory, grouped by file
    python tools/i18n_scan.py --missing    # strings absent from locales/*.json
    python tools/i18n_scan.py --lang hi    # gaps for one language only

`--missing` is the completeness gate: a string that appears in the UI but has
no entry in the locale files will show up here.
"""

import argparse
import html
import io
import json
import os
import re
import sys
from collections import defaultdict

# The console on Windows defaults to a legacy code page; Devanagari and emoji
# must not crash the report.
def force_utf8():
    encoding = (getattr(sys.stdout, "encoding", "") or "").lower().replace("-", "")
    if encoding == "utf8":
        return
    try:
        sys.stdout = io.TextIOWrapper(sys.stdout.buffer, encoding="utf-8", errors="replace")
    except Exception:  # pragma: no cover - non-standard stdout (pipes, tests)
        pass


force_utf8()

ROOT = os.path.join(os.path.dirname(os.path.abspath(__file__)), os.pardir)
FRONTEND = os.path.join(ROOT, "frontend")
LOCALES = os.path.join(FRONTEND, "locales")

LANGS = ("en", "hi", "mr")

# Contents of these tags are code/data, never UI copy. Everything else is
# split at element boundaries so each extracted string equals one real DOM
# text node (that is exactly what the runtime translator matches against).
SKIP_TAGS = ("script", "style", "svg")

# Demo data files: sample/demo content that must never be translated (the
# multilingual spec keeps complaint data untouched), so they are not scanned.
IGNORED_JS = ("sample-data.js",)
TAG_RE = re.compile(r"<(/?)([a-zA-Z][a-zA-Z0-9]*)\b[^>]*>", re.S)
ATTR_RE = re.compile(r"""\b(placeholder|title|aria-label|alt)\s*=\s*"([^"]*)\"""", re.S)

# A string is "UI copy" when it looks like prose rather than code.
# NOTE: the trailing branch filters lowercase code tokens (css classes such as
# "form-select", "text-muted"). It must be CASE-SENSITIVE: without that, a
# stray (?i) makes it swallow every plain-word sentence ("Skip to main
# content", "Something went wrong") and the scanner silently loses the most
# common UI copy. The file-extension branch keeps a local (?i:) instead.
NON_UI = re.compile(
    r"""(?x)^(
        https?:// | /[\w./-]* | \d+ |
        [\w.-]+\.(?i:html|js|css|json|png|svg|ico) |
        [a-z0-9_-]+(?:\s+[a-z0-9_-]+)*   # css classes / lowercase tokens
    )$"""
)
# Stat-card hints and similar copy are authored in lower case ("all time",
# "awaiting action"), which is indistinguishable from a list of CSS classes by
# shape alone. Two contexts disambiguate it: a user-facing HTML attribute is
# always copy, and an object-property value in page script (hint: "all time") is
# a label, while class lists appear in class=/className=.
LOWERCASE_PHRASE = re.compile(r"^[a-z][a-z'-]*(?:\s+[a-z][a-z'-]*){1,4}$")
HAS_LETTERS = re.compile(r"[A-Za-z]")
LOOKS_PROSE = re.compile(r"(?:[A-Za-z]{2,}\s+[A-Za-z]{2,})|(?:[A-Z][a-z]{2,})")
# Prose often continues across punctuation ("(children, traffic, contamination).")
# or is split by inline markup ("Be as <strong>exact location</strong> as you
# can." leaves the fragment lower-case). For text that already came out of a
# real element these shapes are copy, never token lists, so they are accepted.
WORD_RUNS = re.compile(r"[A-Za-z]{2,}")
# The leniency above would also swallow the code samples the help pages show in
# prose (database/schema_setup.sql, data-role, pc.badge(), photo.jpg). Those are
# identifiers, not copy, so a code shape vetoes the leniency. Note "(children,
# traffic, contamination)." must survive: only a WORD followed by "(" is a call.
MARKUP_CODE_VETO = re.compile(
    r"[a-z_][\w-]*\.[a-z]\w*"             # app_data.complaints, photo.jpg
    r"|[\w-]+/[\w.-]*\.\w+"             # database/schema_setup.sql
    r"|\b\w+\("                          # pc.badge()
    r"|[{}\[\]<>]"                       # markup / JSON punctuation
    r"|\b(?:data|aria)-[a-z]+\b"          # data-role
    r"|\b[a-z0-9]+_[a-z0-9_]+"            # schema_setup
)
CODE_CHARS = re.compile(r"[<>{}\\]|://|;\s*$|::|=>|\$\(")
# A fragment of a markup attribute ("title=\"View"), never a DOM text node:
# page scripts split long markup literals, and the tag masker can leave the
# attribute tail behind. Prose does not contain '="'.
ATTR_FRAG = re.compile(r'=\s*"')


# Sample complaint data embedded in a page (demo seed maps, sample
# notification bodies, sample AI analysis) is NOT UI copy: the spec requires a
# citizen's complaint text to stay exactly as stored, so an author marks such a
# region and the scanner never extracts copy from it. Marked regions are
# dropped before comment stripping so the markers themselves survive the pass:
#
#     /* pc:data-begin  short reason */   ...   /* pc:data-end */
#     <!-- pc:data-begin -->             ...   <!-- pc:data-end -->
DATA_REGION = re.compile(
    r"/\*\s*pc:data-begin.*?\*/.*?/\*\s*pc:data-end\s*\*/"
    r"|<!--\s*pc:data-begin\s*-->.*?<!--\s*pc:data-end\s*-->",
    re.S,
)


def mask_data_regions(text):
    return DATA_REGION.sub(" ", text)


def strip_comment_and_css(text):
    text = re.sub(r"/\*.*?\*/", " ", text, flags=re.S)
    text = re.sub(r"<!--.*?-->", " ", text, flags=re.S)
    return text


def html_visible_strings(path):
    """Text nodes + user-facing attributes of an HTML file."""
    with open(path, encoding="utf-8") as fh:
        raw = fh.read()
    body = strip_comment_and_css(mask_data_regions(raw))
    found = []

    # Drop the contents of script/style/code/pre/svg blocks before reading text.
    masked = body
    for tag in SKIP_TAGS:
        masked = re.sub(r"<%s\b.*?</%s>" % (tag, tag), " ", masked, flags=re.S | re.I)

    depth_text = TAG_RE.sub("\x00", masked)
    for chunk in depth_text.split("\x00"):
        text = html.unescape(chunk).strip()
        text = re.sub(r"\s+", " ", text)
        if is_ui_copy(text, markup=True):
            found.append(text)

    # Attributes are read from the masked body too: template strings inside
    # inline scripts look like attributes but are code, not copy.
    for attr, value in ATTR_RE.findall(masked):
        value = html.unescape(value).strip()
        if is_ui_copy(value, attr=True):
            found.append(value)
    return found


def js_literals(source):
    """Quote-aware scan for JavaScript string literals.

    A regular expression cannot do this reliably: page scripts build HTML
    inside strings ("'<td class=\"x\">'"), so the quote characters inside a
    single-quoted string desynchronize a regex scanner, which then swallows the
    rest of the file and the inventory silently loses most of the page's copy.
    Walking the source character by character (skipping comments, honouring
    escapes) is what keeps the inventory correct.
    """
    out = []
    i, n = 0, len(source)
    while i < n:
        ch = source[i]
        if ch in "\"'`":
            quote = ch
            i += 1
            buf = []
            while i < n:
                c = source[i]
                if c == "\\":
                    if i + 1 < n:
                        buf.append(source[i + 1])
                    i += 2
                    continue
                if c == quote:
                    i += 1
                    break
                if c == "\n" and quote != "`":
                    break  # unterminated single-line string
                buf.append(c)
                i += 1
            out.append("".join(buf))
            continue
        if ch == "/" and i + 1 < n and source[i + 1] == "/":
            j = source.find("\n", i)
            i = n if j < 0 else j + 1
            continue
        if ch == "/" and i + 1 < n and source[i + 1] == "*":
            j = source.find("*/", i + 2)
            i = n if j < 0 else j + 2
            continue
        i += 1
    return out


# Code strings that are literals but never UI copy. Protocol keywords matter
# for the single-Capitalized-word rule below: "Authorization" and "Bearer" are
# header names, not labels.
JS_STOP = {
    "use strict", "granted", "denied", "true", "false", "null", "undefined",
    "application/json", "content-type", "utf-8", "get", "post",
    "authorization", "bearer", "accept", "origin", "put", "patch",
}

# Strings that read like markup or CSS rather than prose.
# (No re.VERBOSE here: the leading '#' of a colour literal would start a comment.)
JS_MARKUP = re.compile(r"(<[a-z/]|</\w+>|class=|style=|\bpx\b|#[0-9a-fA-F]{3,8}\b)")

# Code fragments that survive the literal sweep (selectors, assignments, ...).
JS_CODE = re.compile(
    r"""(?x)(
        [()\[\]{}] | <[a-z/] | = | \+\s*\w+\s*\+| \?\s | \|\| | ^\s*[.,;)] |
        document\. | querySelector | getElementById | addEventListener | className |
        textContent | innerHTML | setAttribute | function\s*\( | return\s | \bvar\b
    )"""
)
# A copy-shaped word token, and the glue symbols that legitimately stand
# alone inside a label ("Roads & Infrastructure", "Waste · Sanitation").
WORD_OK = re.compile(r"^[A-Za-z][A-Za-z'-]*[.,:…!?\u2014\u2019]*$")
GLUE_OK = re.compile(r"^[&+\u2014\u2013\u00b7/|%]$")

# Strings that are clearly code, not copy.
JS_NOISE = re.compile(
    r"""(?x)^(
        [a-z0-9_-]+ | -?\d+(\.\d+)? | [.#][\w-]+ | \w+\.(js|json|html|css) |
        [a-z-]+:[a-z-]+ | [A-Z_]{3,} | [a-z]+_[a-z_]+ |
        \s*[\w.-]+\s*[/,]\s*[\w.-]+\s*|
        # A list of TWO OR MORE hyphenated lower-case tokens is a CSS class
        # list passed as a helper argument (el("span", "pc-meta d-block", ...)),
        # never a label: real lower-case copy uses plain words ("all time"),
        # and a single hyphenated token ("e-ticket") is conservatively kept.
        [a-z][a-z0-9]*-[a-z0-9-]*(?:\s+[a-z][a-z0-9]*-[a-z0-9-]*)+
    )$"""
)


SCRIPT_BLOCK = re.compile(r"<script\b[^>]*>(.*?)</script>", re.S | re.I)


def inline_js_strings(path):
    """User-facing literals from the page's own <script> blocks: dynamically
    generated markup (detail grids, empty states, toasts) lives there."""
    with open(path, encoding="utf-8") as fh:
        raw = fh.read()
    found = []
    for block in SCRIPT_BLOCK.findall(mask_data_regions(raw)):
        found.extend(js_strings_from_text(block))
    return found


def js_strings(path):
    with open(path, encoding="utf-8") as fh:
        raw = fh.read()
    return js_strings_from_text(mask_data_regions(raw))


# A tag, or the start of one that a concatenation cut in half.
TAG_MASK = re.compile(r"<[^>]*>?")


def text_runs(literal):
    """Human-readable runs inside an HTML-fragment literal.

    Page scripts build markup in strings ("'<h3>No open critical
    complaints</h3>'"); discarding those literals loses real UI copy, so the
    tags are masked out and what is left between them is kept.
    """
    out = []
    for chunk in TAG_MASK.sub("\x00", literal).split("\x00"):
        chunk = chunk.strip(" \t\r\n\"'`>")
        if chunk:
            out.append(chunk)
    return out


# A label-ish object property value in page script: { label: "Pending",
# hint: "all time" }. Only the multi-word lower-case shape is taken, so
# status/type/state enums ("normal", "review", "open") stay internal values.
# An inner period is allowed ("incl. closed", "no. of complaints") because
# abbreviations are common in hints; identifiers and versions are filtered by
# JS_NOISE afterwards.
JS_PROP_VALUE = re.compile(r"""[:,(]\s*["']([a-z][a-z'.\-]*(?:\s+[a-z][a-z'.\-]*){1,4})["']""")


def lower_case_labels(raw):
    out = []
    for match in JS_PROP_VALUE.findall(mask_data_regions(strip_comment_and_css(raw))):
        text = re.sub(r"\s+", " ", match).strip()
        if JS_NOISE.match(text) or is_data_like(text) or MARKUP_CODE_VETO.search(text):
            continue
        out.append(text)
    return out


def js_strings_from_text(raw):
    found = []
    for lit in js_literals(strip_comment_and_css(raw)):
        lit = lit.strip()
        if lit.lower() in JS_STOP:
            continue
        if JS_CODE.search(lit) or JS_NOISE.match(lit) or JS_MARKUP.search(lit):
            for run in text_runs(lit):
                if run.lower() in JS_STOP or JS_NOISE.match(run):
                    continue
                if is_ui_copy(run):
                    found.append(re.sub(r"\s+", " ", run))
            continue
        words = re.sub(r"\s+", " ", lit).split(" ")
        # Dynamic copy is prose: word-ish tokens each starting with a letter
        # ("Save", "Mark as read"), never a code fragment. Glue symbols (&, ·, /)
        # are allowed as standalone tokens so real labels like "Roads &
        # Infrastructure" survive. A SINGLE word is taken only when it is a
        # Capitalized label ("Severity", "Urgency"): detail grids are built from
        # one-word labels, and dropping them left those headers in English on
        # every portal. All-caps tokens are enum values ("ROAD", "HIGH") and
        # stay out — they are translated through their label keys instead.
        word_tokens = [w for w in words if not GLUE_OK.match(w)]
        if not all(WORD_OK.match(w) for w in word_tokens):
            continue
        if len(word_tokens) < 2 and not re.match(r"^[A-Z][a-z]{2,}[.:…]?$", lit.strip()):
            continue
        if is_ui_copy(lit):
            found.append(re.sub(r"\s+", " ", lit))
    found.extend(lower_case_labels(raw))
    return found


# Sample/demo data that happens to sit in markup (dates, complaint ids, sample
# addresses) is NOT UI copy: the multilingual spec keeps complaint data and
# identifiers untranslated, so these are never catalog entries.
DATA_LIKE = (
    re.compile(r"\bCMP-\d{4}\b"),
    re.compile(r"\b\d{1,2}\s+(Jan|Feb|Mar|Apr|May|Jun|Jul|Aug|Sep|Oct|Nov|Dec)\s+\d{4}\b"),
    re.compile(r"\b\d{4}-\d{2}-\d{2}\b"),
    re.compile(r"[\w.+-]+@[\w-]+\.[A-Za-z]{2,}"),
)


def is_data_like(text):
    return any(pattern.search(text) for pattern in DATA_LIKE)


def is_ui_copy(text, attr=False, markup=False):
    # Text that came out of a real element can be a full paragraph: the help
    # copy on the profile pages is ~260 characters, and the old 200-character
    # cut-off dropped it from the inventory silently (so the gate reported 0
    # untranslated while an English paragraph shipped). JS literals keep the
    # short bound: long strings there are usually markup templates.
    limit = 1200 if markup else 200
    if not text or len(text) < 2 or len(text) > limit:
        return False
    if not HAS_LETTERS.search(text):
        return False
    if CODE_CHARS.search(text) or is_data_like(text) or ATTR_FRAG.search(text):
        return False
    # title/placeholder/aria-label/alt always hold user-facing copy, so lower-
    # case wording there is copy too ("all time", "awaiting action").
    if attr and LOWERCASE_PHRASE.match(text):
        return True
    # A fragment that came from a real element cannot be a CSS class list: the
    # markup split it out of a sentence. "or drag it here" (lower case because
    # it continues an earlier clause) and "(children, traffic, contamination)."
    # (prose interrupted by commas) are both copy.
    if markup and not MARKUP_CODE_VETO.search(text):
        if LOWERCASE_PHRASE.match(text) or len(WORD_RUNS.findall(text)) >= 2:
            return True
    if NON_UI.match(text):
        return False
    return bool(LOOKS_PROSE.search(text))


def collect():
    inventory = defaultdict(set)
    for name in sorted(os.listdir(FRONTEND)):
        if name.endswith(".html"):
            path = os.path.join(FRONTEND, name)
            for s in html_visible_strings(path):
                inventory[s].add(name)
            for s in inline_js_strings(path):
                inventory[s].add(name + " (script)")
    js_dir = os.path.join(FRONTEND, "js")
    for name in sorted(os.listdir(js_dir)):
        if name.endswith(".js") and name not in IGNORED_JS:
            for s in js_strings(os.path.join(js_dir, name)):
                inventory[s].add("js/" + name)
    return inventory


def load_catalog(lang):
    path = os.path.join(LOCALES, "%s.json" % lang)
    if not os.path.exists(path):
        return {}
    with open(path, encoding="utf-8") as fh:
        return json.load(fh)


def flatten(catalog, prefix=""):
    flat = {}
    for key, value in catalog.items():
        full = prefix + key
        if isinstance(value, dict):
            flat.update(flatten(value, full + "."))
        else:
            flat[full] = value
    return flat


def reverse_index(lang="en"):
    """English source text -> key, so source strings can be looked up."""
    index = {}
    for key, value in flatten(load_catalog(lang)).items():
        index.setdefault(value, key)
    return index


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("--missing", action="store_true", help="only strings without a locale entry")
    parser.add_argument("--lang", default="en", choices=LANGS)
    parser.add_argument("--limit", type=int, default=400)
    args = parser.parse_args()

    inventory = collect()
    index = reverse_index("en")
    catalog = flatten(load_catalog(args.lang))

    if args.missing:
        gaps = []
        for text, files in sorted(inventory.items()):
            key = index.get(text)
            if key is None or not catalog.get(key):
                gaps.append((text, sorted(files)))
        print("%d of %d UI strings have no %s translation" % (len(gaps), len(inventory), args.lang))
        for text, files in gaps[: args.limit]:
            print("  %-72s  %s" % (text[:72], ", ".join(files[:3])))
        if len(gaps) > args.limit:
            print("  ... and %d more" % (len(gaps) - args.limit))
        return 0 if not gaps else 1

    grouped = defaultdict(list)
    for text, files in inventory.items():
        grouped[", ".join(sorted(files)[:2])].append(text)
    print("%d distinct UI strings across %d files" % (len(inventory), len(grouped)))
    for where in sorted(grouped):
        print("\n== %s (%d)" % (where, len(grouped[where])))
        for text in sorted(grouped[where])[: args.limit]:
            print("   " + text)
    return 0


if __name__ == "__main__":
    sys.exit(main())
