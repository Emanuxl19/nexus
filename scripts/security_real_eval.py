"""Scores NEXUS security candidates against labels written by a reader of the source (real code).

Usage: security_real_eval.py <labels.tsv> <nexus-report.json>

Labels TSV columns: file, class, method, line, family, api_call, constant_in_method, label, reason.
family is WEAK_CRYPTO, WEAK_RANDOM, HARDCODED_SECRET or INSECURE_COOKIE; label is VULN, SAFE or UNCLEAR.
A row counts as flagged when the report has a finding of that family's kind in the same outer class and the same
method name. UNCLEAR rows are counted apart and left out of the rates. Findings that match no row are listed: they
are either false positives of the tool or occurrences the labeler missed, and only a reader can tell which.
Standard library only.
"""

import csv
import json
import sys

KIND = {
    "WEAK_CRYPTO": "WEAK_CRYPTO_CANDIDATE",
    "WEAK_RANDOM": "WEAK_RANDOM_CANDIDATE",
    "HARDCODED_SECRET": "HARDCODED_SECRET_CANDIDATE",
    "INSECURE_COOKIE": "INSECURE_COOKIE_CANDIDATE",
}


def outer(name):
    return name.rsplit(".", 1)[-1].split("$", 1)[0]


def main(argv):
    if len(argv) < 3:
        print(__doc__)
        return 2
    with open(argv[1], newline="", encoding="utf-8") as handle:
        rows = list(csv.DictReader(handle, delimiter="\t"))
    with open(argv[2], encoding="utf-8") as handle:
        report = json.load(handle)
    found = {}
    for finding in report["findings"]:
        for family, kind in KIND.items():
            if finding["kind"] == kind:
                evidence = finding["evidence"][0]
                found.setdefault((family, outer(evidence["className"]), evidence["methodName"]), []).append(finding)
    synthetic = {}
    for (family, cls, method), items in found.items():
        if method == "<clinit>" or method == "<init>" or method.startswith("lambda$"):
            synthetic.setdefault((family, cls), []).append((family, cls, method))
    matched = set()
    counts = {}
    for row in rows:
        key = (row["family"], row["class"].split("$", 1)[0], row["method"])
        flagged = key in found
        if flagged:
            matched.add(key)
        elif key[:2] in synthetic and not key[2].replace("_", "").isalnum():
            # The labeler wrote "(static init)", "(constant)" or a path: those are class-level code in bytecode.
            flagged = True
            matched.update(synthetic[key[:2]])
        row["flagged"] = flagged
        label = row["label"].strip().upper()
        cell = counts.setdefault(row["family"], {})
        name = ("flagged " if flagged else "unflagged ") + label
        cell[name] = cell.get(name, 0) + 1
    for family, cell in sorted(counts.items()):
        print(family, dict(sorted(cell.items())))
    tp = sum(c.get("flagged VULN", 0) for c in counts.values())
    fn = sum(c.get("unflagged VULN", 0) for c in counts.values())
    fp = sum(c.get("flagged SAFE", 0) for c in counts.values())
    tn = sum(c.get("unflagged SAFE", 0) for c in counts.values())
    unclear = sum(c.get("flagged UNCLEAR", 0) + c.get("unflagged UNCLEAR", 0) for c in counts.values())
    print(f"TP={tp} FN={fn} FP={fp} TN={tn} unclear={unclear}")
    extra = sorted(k for k in found if k not in matched)
    print(f"findings that match no labeled row: {len(extra)}")
    for key in extra:
        print("  ", key)
    print("flagged rows:")
    for row in rows:
        if row["flagged"]:
            print("  ", row["label"], row["family"], row["class"], row["method"], "-", row["reason"][:90])
    print("missed vulnerable rows:")
    for row in rows:
        key = (row["family"], row["class"].split("$", 1)[0], row["method"])
        if row["label"].strip().upper() == "VULN" and not row["flagged"]:
            print("  ", row["family"], row["class"], row["method"], row["line"], "-", row["reason"][:90])
    return 0


if __name__ == "__main__":
    sys.exit(main(sys.argv))
