"""Scores NEXUS security candidates against labels written by a reader of the source (real code).

Usage: security_real_eval.py <labels.tsv> <nexus-report.json>

Labels TSV columns: file, class, method, line, family, api_call, constant_in_method, label, reason.
family is WEAK_CRYPTO, WEAK_RANDOM, HARDCODED_SECRET, INSECURE_COOKIE, PATH_TRAVERSAL, SSRF or COMMAND; label is VULN, SAFE or UNCLEAR.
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
    "SQL": "SQL_INJECTION_CANDIDATE",
    "PATH_TRAVERSAL": "PATH_TRAVERSAL_CANDIDATE",
    "SSRF": "SSRF_CANDIDATE",
    "COMMAND": "COMMAND_INJECTION_CANDIDATE",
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
    helper = {}
    for finding in report["findings"]:
        for family, kind in KIND.items():
            if finding["kind"] == kind:
                evidence = finding["evidence"][0]
                found.setdefault((family, outer(evidence["className"]), evidence["methodName"]), []).append(finding)
                sink = finding["value"].get("sink")
                if finding["value"].get("viaHelper") and sink and "#" in sink:
                    # A flow reported at the caller also vouches for the helper the labeler marked.
                    owner, name = sink.split("#", 1)
                    helper.setdefault((family, outer(owner), name), []).append(finding)
    synthetic = {}
    for (family, cls, method) in found:
        synthetic.setdefault((family, cls), []).append((family, cls, method))
    matched = set()
    counts = {}
    for row in rows:
        key = (row["family"], row["class"].split("$", 1)[0], row["method"])
        flagged = key in found or key in helper
        if flagged:
            matched.add(key)
            if key in helper:
                matched.update(k for k, v in found.items() if any(f in v for f in helper[key]))
        elif key[:2] in synthetic and not key[2].replace("_", "").isalnum():
            # The labeler wrote "(static init)", "(constant)" or a path: a class-level place, so any finding of the
            # same family in that class counts.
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
