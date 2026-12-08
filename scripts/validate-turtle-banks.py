"""Audit completed real-engine bank trials. Usage: script fixed-root policy-root output."""
import json
import sys
from pathlib import Path

fixed_root, policy_root, output = map(Path, sys.argv[1:])
fixed = [json.loads(p.read_text()) for p in sorted(fixed_root.glob("*/summary.json"))]
policy = [json.loads(p.read_text()) for p in sorted(policy_root.glob("*/summary.json"))]
errors = []
for root, runs in ((fixed_root, fixed), (policy_root, policy)):
    manifest = json.loads((root / "manifest.json").read_text(encoding="utf-8-sig"))
    if len(runs) != manifest["plannedMatches"]:
        errors.append(f"Incomplete batch {root}: {len(runs)}/{manifest['plannedMatches']}")
    for run in runs:
        label = "/".join(str(run[k]) for k in ("opponent", "profile", "seed", "ourSide", "turtles"))
        metrics = run["metrics"]
        for key in ("oursDeniedCollectionActionsByTurtle", "oursFailedMovesIntoTurtle",
                    "oursSharedTurtleAttachmentTurns", "oursOwnPositionErrors", "oursMapPositionErrors"):
            if metrics.get(key, 0):
                errors.append(f"{label}: {key}={metrics[key]}")
        for side in ("ours", "opponent"):
            if metrics.get(side + "Actions") != run["steps"] * 10:
                errors.append(f"{label}: missing {side} actions")
        cap = 5 if run["profile"] == "scarce" else 2
        if metrics.get("maxActiveTurtles", 0) > cap:
            errors.append(f"{label}: active turtle cap exceeded")
        if run["mmdTurnsOver2000Ms"]:
            errors.append(f"{label}: MMD exceeded its action budget")

keys = ("opponent", "profile", "steps", "seed", "ourSide")
baselines = {tuple(r[k] for k in keys): r for r in fixed if r["turtles"] == 0}
for run in fixed:
    baseline = baselines.get(tuple(run[k] for k in keys))
    if baseline is None or baseline["initialStateHash"] != run["initialStateHash"]:
        errors.append("Fixed lineup has no matching initial-state baseline")
for run in policy:
    baseline = baselines.get(tuple(run[k] for k in keys))
    if baseline is None or baseline["initialStateHash"] != run["initialStateHash"]:
        errors.append("Policy run does not match the fixed initial engine state")

runs = fixed + policy
def total(metric):
    return sum(r["metrics"].get(metric, 0) for r in runs)

if total("oursBankCollections") == 0:
    errors.append("No actual bank collection exposure")
result = {
    "passed": not errors,
    "fixedMatches": len(fixed), "policyMatches": len(policy),
    "seeds": sorted({r["seed"] for r in runs}),
    "totalEngineActions": total("oursActions") + total("opponentActions"),
    "bankCollections": total("oursBankCollections"),
    "bankCollectionMatches": sum(r["metrics"].get("oursBankCollections", 0) > 0 for r in runs),
    "friendlyDeniedCollections": total("oursDeniedCollectionActionsByTurtle"),
    "friendlyFailedMovesIntoTurtle": total("oursFailedMovesIntoTurtle"),
    "sharedTurtleAttachmentTurns": total("oursSharedTurtleAttachmentTurns"),
    "ownPositionErrors": total("oursOwnPositionErrors"),
    "peerPositionErrors": total("oursMapPositionErrors"),
    "activeTurtleTurns": total("activeTurtleTurns"),
    "policyPeakByProfile": {profile: max((r["metrics"].get("maxActiveTurtles", 0) for r in policy
                                          if r["profile"] == profile), default=0) for profile in ("scarce", "plentiful")},
    "errors": errors,
    "limits": "One seed and 400 steps; direct interference counters and controlled latency tests do not establish zero total travel cost in every map or queue condition.",
}
output.parent.mkdir(parents=True, exist_ok=True)
output.write_text(json.dumps(result, indent=2) + "\n")
print(json.dumps(result, indent=2))
if errors:
    raise SystemExit(1)
