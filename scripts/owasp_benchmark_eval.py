"""Scores NEXUS SQL_INJECTION_CANDIDATE findings against the OWASP Benchmark expected results.

Usage: owasp_benchmark_eval.py <expectedresults-1.2.csv> <nexus-report.json> [category]

A test counts as flagged when the report has a finding of the category's kind (SQL_INJECTION_CANDIDATE for sqli,
WEAK_CRYPTO_CANDIDATE for crypto and hash, WEAK_RANDOM_CANDIDATE for weakrand, INSECURE_COOKIE_CANDIDATE for
securecookie) whose evidence class is that test.
Score = true positive rate - false positive rate, as defined by the OWASP Benchmark. Standard library only.
The Benchmark itself is GPL-2.0 test data: keep it outside this repository.
"""

import csv
import json
import sys


KIND_BY_CATEGORY = {
    "crypto": "WEAK_CRYPTO_CANDIDATE",
    "hash": "WEAK_CRYPTO_CANDIDATE",
    "weakrand": "WEAK_RANDOM_CANDIDATE",
    "securecookie": "INSECURE_COOKIE_CANDIDATE",
    "pathtraver": "PATH_TRAVERSAL_CANDIDATE",
    "cmdi": "COMMAND_INJECTION_CANDIDATE",
}


def load_expected(path, category):
    expected = {}
    with open(path, newline="", encoding="utf-8") as handle:
        for row in csv.reader(handle):
            if not row or row[0].startswith("#") or len(row) < 3:
                continue
            if row[1].strip() == category:
                expected[row[0].strip()] = row[2].strip().lower() == "true"
    return expected


def load_flagged(path, kind):
    with open(path, encoding="utf-8") as handle:
        report = json.load(handle)
    flagged = set()
    for finding in report["findings"]:
        if finding["kind"] != kind:
            continue
        for evidence in finding["evidence"]:
            flagged.add(evidence["className"].rsplit(".", 1)[-1])
    return flagged, report


def main(argv):
    if len(argv) < 3:
        print(__doc__)
        return 2
    category = argv[3] if len(argv) > 3 else "sqli"
    expected = load_expected(argv[1], category)
    flagged, report = load_flagged(argv[2], KIND_BY_CATEGORY.get(category, "SQL_INJECTION_CANDIDATE"))
    present = {c["name"].rsplit(".", 1)[-1] for c in report["classes"]}
    missing = sorted(set(expected) - present)
    tp = sum(1 for t, real in expected.items() if real and t in flagged)
    fn = sum(1 for t, real in expected.items() if real and t not in flagged)
    fp = sum(1 for t, real in expected.items() if not real and t in flagged)
    tn = sum(1 for t, real in expected.items() if not real and t not in flagged)
    tpr = tp / (tp + fn) if tp + fn else 0.0
    fpr = fp / (fp + tn) if fp + tn else 0.0
    unexpected = sorted(t for t in flagged if t not in expected)
    print(f"category={category} tests={len(expected)} real={tp + fn} not_real={fp + tn}")
    print(f"TP={tp} FN={fn} FP={fp} TN={tn}")
    print(f"TPR={tpr:.3f} FPR={fpr:.3f} score={tpr - fpr:.3f}")
    print(f"tests missing from the artifact: {len(missing)}")
    print(f"flagged but not in this category: {len(unexpected)}")
    print("sample FN:", [t for t, real in sorted(expected.items()) if real and t not in flagged][:8])
    print("sample FP:", [t for t, real in sorted(expected.items()) if not real and t in flagged][:8])
    return 0


if __name__ == "__main__":
    sys.exit(main(sys.argv))
