"""Pair dynamic caps with cap zero, retaining repeat, opponent, map, side, and seed."""
import csv
import html
import json
import re
import statistics
import sys
from collections import defaultdict
from pathlib import Path

root = Path(sys.argv[1])
runs = []
for path in sorted(root.glob("*/summary.json")):
    run = json.loads(path.read_text())
    repeat = re.search(r"-repeat(\d+)$", path.parent.name)
    run["repeat"] = int(repeat[1]) if repeat else 1
    run["directory"] = path.parent.name
    runs.append(run)
keys = ("opponent", "profile", "seed", "steps", "ourSide", "repeat")
baseline = {tuple(r[k] for k in keys): r for r in runs if r["dynamicCap"] == 0}
flat = []
for r in runs:
    row = {k: r[k] for k in (*keys, "dynamicCap", "ourScore", "opponentScore", "margin", "planningBudgetMs", "directory")}
    row["searchNodesPerTurn"] = r.get("searchNodesPerTurn", -1)
    row["teamSize"] = r.get("teamSize", 10)
    row["matchHorizon"] = r.get("matchHorizon", r["steps"])
    row["effectiveDynamicCap"] = r.get("effectiveDynamicCap", r["dynamicCap"])
    row["maxLocalTeamPlanningMs"] = r["maxLocalTeamPlanningMs"]
    row["policy"] = r["policySettings"].get("name", "opportunistic")
    row.update(r["metrics"])
    b = baseline.get(tuple(r[k] for k in keys))
    if b:
        if b["initialStateHash"] != r["initialStateHash"]:
            raise ValueError("Paired runs have different initial engine states")
        row["marginChange"] = r["margin"] - b["margin"]
        row["ourScoreChange"] = r["ourScore"] - b["ourScore"]
        row["opponentScoreChange"] = r["opponentScore"] - b["opponentScore"]
    transitions = [e for t in r["turtleMetrics"] for e in t.get("transitions", [])]
    row["promotions"] = sum(e["event"] == "promote" for e in transitions)
    row["releases"] = sum(e["event"] == "release" for e in transitions)
    row["resumedScoring"] = sum(e["event"] == "scoring" for e in transitions)
    row["retainedBankBlocks"] = sum(e["event"] == "scoring" and e.get("reason", "").startswith("retained bank block") for e in transitions)
    row["agentsReachedGuard"] = sum(t["firstGuardStep"] >= 0 for t in r["turtleMetrics"])
    row["guardTurns"] = sum(t["guardTurns"] for t in r["turtleMetrics"])
    row["rotationsNearEnemy"] = sum(t["successfulRotationsNearEnemy"] for t in r["turtleMetrics"])
    row["noPromotionControlMismatch"] = int(row["dynamicCap"] > 0 and row["promotions"] == 0
        and r["opponent"] != "mmd" and b is not None
        and (row["ourScoreChange"] != 0 or row["opponentScoreChange"] != 0))
    flat.append(row)

grouped = defaultdict(list)
for row in flat:
    grouped[row["policy"], row["dynamicCap"]].append(row)
aggregates = []
for (policy, cap), rows in sorted(grouped.items()):
    paired = [r for r in rows if "marginChange" in r]
    by_seed = defaultdict(list)
    for r in paired:
        by_seed[r["seed"]].append(r["marginChange"])
    a = dict(policy=policy, cap=cap, matches=len(rows), pairedMatches=len(paired),
             marginMean=statistics.mean(r["margin"] for r in rows),
             marginChangeMean=statistics.mean(r["marginChange"] for r in paired) if paired else None,
             ourScoreChangeMean=statistics.mean(r["ourScoreChange"] for r in paired) if paired else None,
             opponentScoreChangeMean=statistics.mean(r["opponentScoreChange"] for r in paired) if paired else None,
             betterThanZero=sum(r["marginChange"] > 0 for r in paired),
             sameAsZero=sum(r["marginChange"] == 0 for r in paired),
             worseThanZero=sum(r["marginChange"] < 0 for r in paired),
             marginChangeBySeed={str(s): statistics.mean(v) for s, v in by_seed.items()},
             wins=sum(r["margin"] > 0 for r in rows), draws=sum(r["margin"] == 0 for r in rows),
             peakActive=max(r.get("maxActiveTurtles", 0) for r in rows),
             meanActive=sum(r.get("activeTurtleTurns", 0) for r in rows) / sum(r["steps"] for r in rows))
    for metric in ("oursBankCollections", "oursDeniedCollectionActionsByTurtle", "oursFailedMovesIntoTurtle",
                   "oursSharedTurtleAttachmentTurns", "oursOwnPositionErrors", "oursMapPositionErrors",
                   "promotions", "releases", "resumedScoring", "retainedBankBlocks", "agentsReachedGuard", "guardTurns",
                   "rotationsNearEnemy", "noPromotionControlMismatch"):
        a[metric] = sum(r.get(metric, 0) for r in rows)
    a["capViolationMatches"] = sum(r.get("maxActiveTurtles", 0) > r["effectiveDynamicCap"] for r in rows)
    aggregates.append(a)
    print(f"{policy} cap {cap}: {len(paired)}/{len(rows)} paired, delta {a['marginChangeMean']}, active mean {a['meanActive']:.3f}, peak {a['peakActive']}, promotions {a['promotions']}")
for filename, records in (("runs.csv", flat), ("aggregate.csv", aggregates)):
    fields = list(dict.fromkeys(k for row in records for k in row))
    with (root / filename).open("w", newline="") as stream:
        writer = csv.DictWriter(stream, fields)
        writer.writeheader()
        writer.writerows(records)
(root / "aggregate.json").write_text(json.dumps(aggregates, indent=2) + "\n")
(root / "runs.json").write_text(json.dumps(flat, indent=2) + "\n")
validation_errors = []
for r, row in zip(runs, flat):
    for side in ("ours", "opponent"):
        if r["metrics"].get(side + "Actions") != r["steps"] * r.get("teamSize", 10):
            validation_errors.append(f"{r['directory']}: missing {side} actions")
        if r["metrics"].get(side + "LateActions", 0):
            validation_errors.append(f"{r['directory']}: {side} actions exceeded their server deadline")
    for metric in ("oursSharedTurtleAttachmentTurns", "oursOwnPositionErrors", "oursMapPositionErrors",
                   "oursDeniedCollectionActionsByTurtle", "oursFailedMovesIntoTurtle"):
        if r["metrics"].get(metric, 0): validation_errors.append(f"{r['directory']}: {metric}")
    if r["metrics"].get("maxActiveTurtles", 0) > r.get("effectiveDynamicCap", r["dynamicCap"]):
        validation_errors.append(f"{r['directory']}: cap exceeded")
    if row["noPromotionControlMismatch"]:
        validation_errors.append(f"{r['directory']}: no-promotion control changed scores")
manifest = json.loads((root / "manifest.json").read_text(encoding="utf-8-sig")) if (root / "manifest.json").exists() else {}
(root / "validation.json").write_text(json.dumps({"passed": not validation_errors, "complete": len(runs) == manifest.get("plannedMatches"),
    "matches": len(runs), "plannedMatches": manifest.get("plannedMatches"), "unpairedMatches": sum("marginChange" not in r for r in flat),
    "engineActions": sum(r["steps"] * 2 * r.get("teamSize", 10) for r in runs), "errors": validation_errors,
    "friendlyDeniedCollections": sum(r["metrics"].get("oursDeniedCollectionActionsByTurtle", 0) for r in runs),
    "friendlyFailedMovesIntoTurtle": sum(r["metrics"].get("oursFailedMovesIntoTurtle", 0) for r in runs),
    "mmdTurnsOverBudget": sum(r.get("mmdTurnsOver2000Ms", 0) for r in runs),
    "maxLocalTeamPlanningMs": max((r["maxLocalTeamPlanningMs"] for r in runs), default=0)}, indent=2) + "\n")
headers = ["Policy", "Dynamic cap", "Paired matches", "Mean margin", "Mean change vs zero", "Mean active", "Peak", "Promotions", "Returns to scoring", "Bank collections", "Shared attachment turns", "Own pose errors"]
table_rows = [[a["policy"], a["cap"], a["pairedMatches"], round(a["marginMean"], 2), a["marginChangeMean"], round(a["meanActive"], 3), a["peakActive"], a["promotions"], a["resumedScoring"], a["oursBankCollections"], a["oursSharedTurtleAttachmentTurns"], a["oursOwnPositionErrors"]] for a in aggregates]
table = "<table><tr>" + "".join(f"<th>{html.escape(h)}</th>" for h in headers) + "</tr>" + "".join("<tr>" + "".join(f"<td>{html.escape(str(c))}</td>" for c in row) + "</tr>" for row in table_rows) + "</table>"
(root / "report.html").write_text('<!doctype html><meta charset="utf-8"><title>Dynamic turtle tuning</title><style>body{font:15px/1.5 system-ui;margin:32px;color:#172033}table{border-collapse:collapse}td,th{padding:10px;border-bottom:1px solid #ddd;text-align:right}th{background:#edf2f8}</style><h1>Dynamic turtle settings: matched cap comparison</h1><p>A cap is a maximum, not a fixed lineup. Positive margin change favors the dynamic policy over cap zero with the same opponent, seed, steps, profile, faction, and repeat. Initial engine states are checked. Training and held-out results must be interpreted separately; wall-clock planning and MMD scheduling can vary scores.</p>' + table + '<p><a href="runs.csv">Match data</a> · <a href="aggregate.json">Aggregates</a> · <a href="manifest.json">Provenance</a></p>', encoding="utf-8")
if validation_errors:
    raise SystemExit(f"Validation failed: {validation_errors}")
