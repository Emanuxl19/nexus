"""Scores NEXUS SQL_INJECTION_CANDIDATE findings against the Juliet Test Suite for Java (CWE-89).

Usage: juliet_eval.py <nexus-report.json>

Unit: a test case family, i.e. the files of one case (CWE89_..._54a ... _54e share family CWE89_..._54).
A family is flagged "bad" when a finding sits in a method named bad* or in a class ending in _bad, and flagged "good"
when a finding sits in a method named good* or in a class ending in _goodN. TPR = families flagged bad / families;
FPR = families flagged good / families that define a good variant. Standard library only. Juliet is public domain
test data; keep it outside this repository.
"""

import json
import re
import sys

FAMILY = re.compile(r"^(?P<base>CWE89_SQL_Injection__.+?_\d+)(?P<part>[a-z])?(?P<variant>_base|_bad|_good\d*)?$")


def simple(name):
    return name.rsplit(".", 1)[-1]


def main(argv):
    if len(argv) < 2:
        print(__doc__)
        return 2
    with open(argv[1], encoding="utf-8") as handle:
        report = json.load(handle)
    families = {}
    has_good = set()
    for cls in report["classes"]:
        match = FAMILY.match(simple(cls["name"]))
        if not match:
            continue
        base = match.group("base")
        families.setdefault(base, set()).add(simple(cls["name"]))
        variant = match.group("variant") or ""
        if variant.startswith("_good") or any(m["name"].startswith("good") for m in cls["methods"]):
            has_good.add(base)
    bad, good, other = set(), set(), []
    for finding in report["findings"]:
        if finding["kind"] != "SQL_INJECTION_CANDIDATE":
            continue
        evidence = finding["evidence"][0]
        cls = simple(evidence["className"])
        match = FAMILY.match(cls)
        if not match:
            other.append(cls)
            continue
        base, variant = match.group("base"), match.group("variant") or ""
        method = evidence["methodName"] or ""
        if method.startswith("bad") or variant == "_bad":
            bad.add(base)
        elif method.startswith("good") or variant.startswith("_good"):
            good.add(base)
        else:
            other.append(cls + "#" + method)
    total = len(families)
    tpr = len(bad & set(families)) / total if total else 0.0
    denominator = len(has_good)
    fpr = len(good & has_good) / denominator if denominator else 0.0
    print(f"families={total} with_good_variant={denominator}")
    print(f"flagged bad={len(bad)} flagged good={len(good)} other findings={len(other)}")
    print(f"TPR={tpr:.3f} FPR={fpr:.3f} score={tpr - fpr:.3f}")
    by_source = {}
    for base in families:
        token = re.match(r"CWE89_SQL_Injection__(.+?)_(?:executeBatch|executeLargeUpdate|executeQuery|executeUpdate|execute|prepareCall|prepareStatement)_", base + "_")
        key = token.group(1) if token else "?"
        counts = by_source.setdefault(key, [0, 0, 0])
        counts[0] += 1
        counts[1] += base in bad
        counts[2] += base in good
    print("by source (families, flagged bad, flagged good):")
    for key, (n, b, g) in sorted(by_source.items()):
        print(f"  {key}: {n} {b} {g}")
    print("sample unflagged bad:", sorted(set(families) - bad)[:6])
    print("sample flagged good:", sorted(good)[:6])
    return 0


if __name__ == "__main__":
    sys.exit(main(sys.argv))
