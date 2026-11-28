"""Checks the labelled question set against the corpus: ids unique, every gold page exists, and every
required-fact group has at least one alternative present in the gold pages (so no question is
unanswerable by mistake)."""
import json, os, sys

root = os.path.join(os.path.dirname(__file__), "..")
data = json.load(open(os.path.join(root, "eval/questions.json")))
corpus = os.path.join(root, "corpus/kubernetes")
qs = data["questions"]
errors = []
if len({q["id"] for q in qs}) != len(qs):
    errors.append("duplicate question ids")
for q in qs:
    for g in q["gold"]:
        if not os.path.exists(os.path.join(corpus, g)):
            errors.append(f"{q['id']}: missing gold page {g}")
    if q["gold"] and not q["must"]:
        errors.append(f"{q['id']}: answerable question without required facts")
    if q["gold"]:
        text = " ".join(open(os.path.join(corpus, g)).read() for g in q["gold"] if os.path.exists(os.path.join(corpus, g))).lower()
        for grp in q["must"]:
            if not any(a.lower() in text for a in grp):
                errors.append(f"{q['id']}: no alternative of {grp} appears in its gold pages")
answerable = sum(1 for q in qs if q["gold"])
print(f"{len(qs)} questions ({answerable} answerable, {len(qs) - answerable} unanswerable)")
if errors:
    print("\n".join(errors))
    sys.exit(1)
print("OK")
