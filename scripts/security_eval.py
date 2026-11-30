"""Scores NEXUS security candidates against the Juliet Test Suite for Java.

Usage: security_eval.py <nexus-report.json>

Unit: a test case family, i.e. the files of one case (CWE259_..._81a ... _81_bad share family CWE259_..._81).
Each CWE subtype is scored on its own kind:
  CWE259, CWE321 -> HARDCODED_SECRET_CANDIDATE   CWE327, CWE328 -> WEAK_CRYPTO_CANDIDATE
  CWE338 -> WEAK_RANDOM_CANDIDATE                CWE614 -> INSECURE_COOKIE_CANDIDATE
  CWE23, CWE36 -> PATH_TRAVERSAL_CANDIDATE   CWE78 -> COMMAND_INJECTION_CANDIDATE
A family is flagged "bad" when a finding of that kind sits in a method named bad* or in a class ending in _bad or
_base, and "good" when it sits in a method named good* or in a class whose name ends in _good*. TPR = families flagged
bad / families; FPR = families flagged good / families that define a good variant. Standard library only. Juliet is
public domain test data; keep it outside this repository.
"""

import json
import re
import sys

KIND_BY_CWE = {
    "CWE259": "HARDCODED_SECRET_CANDIDATE",
    "CWE321": "HARDCODED_SECRET_CANDIDATE",
    "CWE327": "WEAK_CRYPTO_CANDIDATE",
    "CWE328": "WEAK_CRYPTO_CANDIDATE",
    "CWE338": "WEAK_RANDOM_CANDIDATE",
    "CWE614": "INSECURE_COOKIE_CANDIDATE",
    "CWE23": "PATH_TRAVERSAL_CANDIDATE",
    "CWE36": "PATH_TRAVERSAL_CANDIDATE",
    "CWE78": "COMMAND_INJECTION_CANDIDATE",
}
FAMILY = re.compile(
    r"^(?P<base>(?P<cwe>CWE\d+)_.+?__.+?_\d+)(?P<part>[a-z])?(?P<variant>_base|_bad|_good\w*)?$")


def simple(name):
    return name.rsplit(".", 1)[-1]


def subtype(base):
    return re.sub(r"_\d+$", "", base)


def main(argv):
    if len(argv) < 2:
        print(__doc__)
        return 2
    with open(argv[1], encoding="utf-8") as handle:
        report = json.load(handle)
    families, has_good = {}, set()
    for cls in report["classes"]:
        match = FAMILY.match(simple(cls["name"]))
        if not match or match.group("cwe") not in KIND_BY_CWE:
            continue
        base = match.group("base")
        families.setdefault(base, set()).add(simple(cls["name"]))
        variant = match.group("variant") or ""
        if variant.startswith("_good") or any(m["name"].startswith("good") for m in cls["methods"]):
            has_good.add(base)
    bad, good, other = set(), set(), 0
    for finding in report["findings"]:
        evidence = finding["evidence"][0]
        match = FAMILY.match(simple(evidence["className"]))
        if not match or match.group("cwe") not in KIND_BY_CWE or finding["kind"] != KIND_BY_CWE[match.group("cwe")]:
            other += 1
            continue
        base, variant = match.group("base"), match.group("variant") or ""
        method = evidence["methodName"] or ""
        if method.startswith("good") or variant.startswith("_good"):
            good.add(base)
        elif method.startswith("bad") or variant in ("_bad", "_base"):
            bad.add(base)
        else:
            other += 1
    print(f"families={len(families)} with_good_variant={len(has_good)} flagged bad={len(bad)} "
          f"flagged good={len(good)} other findings={other}")
    groups = {}
    for base in families:
        groups.setdefault(subtype(base), []).append(base)
    print("subtype: families / with good | bad flagged | good flagged")
    for key, members in sorted(groups.items()):
        goods = [m for m in members if m in has_good]
        print(f"  {key}: {len(members)} / {len(goods)} | {sum(m in bad for m in members)} | "
              f"{sum(m in good for m in goods)}")
    total, denominator = len(families), len(has_good)
    tpr = len(bad & set(families)) / total if total else 0.0
    fpr = len(good & has_good) / denominator if denominator else 0.0
    print(f"TPR={tpr:.3f} FPR={fpr:.3f} score={tpr - fpr:.3f}")
    print("sample unflagged bad:", sorted(set(families) - bad)[:6])
    print("sample flagged good:", sorted(good)[:6])
    return 0


if __name__ == "__main__":
    sys.exit(main(sys.argv))
