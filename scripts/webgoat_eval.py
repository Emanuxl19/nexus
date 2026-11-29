"""Scores a NEXUS report against hand labels of SQL call sites (TSV: file, class, method, line, sink_call, label, ...).

Usage: webgoat_eval.py <nexus-report.json> <labels.tsv> <list-of-labelled-files.txt>
Used for WebGoat-Lessons and OWASP Security Shepherd; labels and sources stay outside the repository (GPL).
"""
import csv
import json
import sys

report, labels, srcs = sys.argv[1], sys.argv[2], sys.argv[3]
in_scope_files = set()
for line in open(srcs, encoding="utf-8"):
    p = line.strip().replace("\\", "/")
    if p.startswith("lessons/"):
        p = p[len("lessons/"):]
    in_scope_files.add(p)

rows = []
with open(labels, encoding="utf-8", newline="") as handle:
    for row in csv.DictReader(handle, delimiter="\t"):
        f = row["file"].replace("\\", "/")
        if f.startswith("lessons/"):
            f = f[len("lessons/"):]
        row["file"] = f
        if f in in_scope_files:
            rows.append(row)

rep = json.load(open(report, encoding="utf-8"))
findings = [x for x in rep["findings"] if x["kind"] == "SQL_INJECTION_CANDIDATE"]

def cls_of(subject):
    return subject.split("#")[0]

direct = {}
via = {}
for x in findings:
    ev = x["evidence"][0]
    cls = ev["className"]
    if x["value"].get("viaHelper"):
        sink = x["value"]["sink"]  # Class#method
        via.setdefault(sink, []).append(x)
    else:
        direct.setdefault((cls, ev["sourceLine"]), []).append(x)

sink_methods = {}
for r in rows:
    key = (r["class"], r["method"])
    sink_methods.setdefault(key, []).append(r)

tp = fn = fp = tn = unclear = 0
detail = []
for r in rows:
    label = r["label"]
    line = int(r["line"])
    cls = None
    # find the class name with package from the direct map by simple name
    hit = [k for k in direct if k[0].split(".")[-1] == r["class"] and k[1] == line]
    # a helper-reported finding counts for a sink method when that method is the finding's sink
    helper_hit = [s for s in via if s.split("#")[0].split(".")[-1] == r["class"] and s.split("#")[1] == r["method"]]
    flagged = bool(hit) or bool(helper_hit)
    if label == "UNCLEAR":
        unclear += 1
        detail.append((label, flagged, r["class"], r["method"], line))
        continue
    if label == "VULNERABLE":
        if flagged:
            tp += 1
        else:
            fn += 1
    else:
        if flagged:
            fp += 1
        else:
            tn += 1
    detail.append((label, flagged, r["class"], r["method"], line))

print("rows in scope:", len(rows), "findings:", len(findings))
print("TP", tp, "FN", fn, "FP", fp, "TN", tn, "UNCLEAR(excluded)", unclear)
if tp + fn:
    print("TPR %.3f" % (tp / (tp + fn)))
if fp + tn:
    print("FPR %.3f" % (fp / (fp + tn)))
for d in detail:
    if d[0] == "VULNERABLE" or d[1]:
        print(d)
