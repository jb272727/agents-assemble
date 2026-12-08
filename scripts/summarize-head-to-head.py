"""Aggregate paired score-margin changes; seeds are the sampling units."""
import csv
import json
import statistics
import sys
from collections import defaultdict
from pathlib import Path

root = Path(sys.argv[1])
runs = [json.loads(p.read_text()) for p in sorted(root.glob("*/summary.json"))]
keys = ("opponent", "profile", "steps", "seed", "ourSide")
baselines = {tuple(r[k] for k in keys): r for r in runs if r["turtles"] == 0}
flat = []
groups = defaultdict(list)
for run in runs:
    row = {k: run[k] for k in (*keys, "turtles", "ourScore", "opponentScore", "margin", "wallSeconds")}
    baseline = baselines.get(tuple(run[k] for k in keys))
    if baseline:
        if run["initialStateHash"] != baseline["initialStateHash"]:
            raise ValueError(f"Different starting engine state in paired runs: {row}")
        row["marginChange"] = run["margin"] - baseline["margin"]
        row["ourScoreChange"] = run["ourScore"] - baseline["ourScore"]
        row["opponentScoreChange"] = run["opponentScore"] - baseline["opponentScore"]
    row.update(run["metrics"])
    row["turtlesReady"] = sum(t["firstGuardStep"] >= 0 for t in run["turtleMetrics"])
    row["turtleGuardTurns"] = sum(t["guardTurns"] for t in run["turtleMetrics"])
    row["turtleDeactivatedTurns"] = sum(t["deactivatedTurns"] for t in run["turtleMetrics"])
    row["enemyNearbyTurtleTurns"] = sum(t["enemyNearbyTurns"] for t in run["turtleMetrics"])
    row["turtleFirstGuardSteps"] = ";".join(str(t["firstGuardStep"]) for t in run["turtleMetrics"])
    row["adaptiveSourceSwitches"] = run["adaptiveSourceSwitches"]
    row["oursMapPositionErrors"] = run["metrics"].get("oursMapPositionErrors", 0)
    row["opponentMapPositionErrors"] = None if run["opponent"] == "mmd" else run["metrics"].get("opponentMapPositionErrors", 0)
    selected_targets = [tuple(t["target"]) for t in run["turtleMetrics"] if "target" in t]
    row["duplicateTurtleTargets"] = len(selected_targets) - len(set(selected_targets))
    flat.append(row)
    groups[tuple(run[k] for k in ("opponent", "profile", "steps", "turtles"))].append(row)

aggregates = []
for key, rows in sorted(groups.items()):
    group = dict(zip(("opponent", "profile", "steps", "turtles"), key))
    group["matches"] = len(rows)
    group["seeds"] = len({r["seed"] for r in rows})
    for metric in ("ourScore", "opponentScore", "margin", "marginChange", "ourScoreChange", "opponentScoreChange",
                   "turtlesReady", "turtleGuardTurns", "enemyNearbyTurtleTurns", "turtleDeactivatedTurns",
                   "opponentDeniedCollectionActionsByTurtle", "oursDeniedCollectionActionsByTurtle",
                   "opponentFailedMovesIntoTurtle", "oursFailedMovesIntoTurtle",
                   "opponentCollectionsAtTurtleTargets", "oursCollectionsAtTurtleTargets",
                   "oursBankCollections", "oursSharedTurtleAttachmentTurns", "oursOwnPositionErrors",
                   "maxActiveTurtles", "activeTurtleTurns"):
        values = [r.get(metric, 0) for r in rows]
        group[metric + "Mean"] = round(statistics.mean(values), 3)
    group["matchesWithOurMapPositionErrors"] = sum(r["oursMapPositionErrors"] > 0 for r in rows)
    group["matchesWithOpponentMapPositionErrors"] = None if key[0] == "mmd" else sum(r["opponentMapPositionErrors"] > 0 for r in rows)
    group["matchesWithDuplicateTurtleTargets"] = sum(r["duplicateTurtleTargets"] > 0 for r in rows)
    per_seed = defaultdict(list)
    for row in rows:
        if "marginChange" in row:
            per_seed[row["seed"]].append(row["marginChange"])
    seed_means = [statistics.mean(v) for v in per_seed.values()]
    group["marginChangeBySeed"] = {str(k): statistics.mean(v) for k, v in per_seed.items()}
    group["seedMeanMarginChangeMin"] = min(seed_means, default=0)
    group["seedMeanMarginChangeMax"] = max(seed_means, default=0)
    group["wins"] = sum(r["margin"] > 0 for r in rows)
    group["draws"] = sum(r["margin"] == 0 for r in rows)
    aggregates.append(group)

for filename, records in (("runs.csv", flat), ("aggregate.csv", aggregates)):
    fields = list(dict.fromkeys(k for record in records for k in record))
    with (root / filename).open("w", newline="") as stream:
        writer = csv.DictWriter(stream, fieldnames=fields)
        writer.writeheader()
        writer.writerows(records)
(root / "aggregate.json").write_text(json.dumps(aggregates, indent=2) + "\n")
print(f"Saved {len(runs)} matches in {root / 'runs.csv'} and {root / 'aggregate.json'}")
for group in aggregates:
    print(f"{group['opponent']:8} {group['profile']:9} {group['steps']:3} steps {group['turtles']} turtles: "
          f"{group['ourScoreMean']:7.1f}-{group['opponentScoreMean']:<7.1f} "
          f"margin change {group['marginChangeMean']:+7.1f} ({group['matches']} matches)")
