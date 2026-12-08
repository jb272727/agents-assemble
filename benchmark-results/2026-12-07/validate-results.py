"""Validate the completed matrix and its original inputs from the repo root."""
import hashlib
import itertools
import json
import sys
from pathlib import Path

root = Path(sys.argv[1])
manifest = json.loads((root / "manifest.json").read_text())
runs = [json.loads(p.read_text()) for p in root.glob("*/summary.json")]
fields = ("opponent", "profile", "steps", "seed", "ourSide", "turtles")
expected = set(itertools.product(manifest["opponents"], manifest["profiles"], manifest["lengths"],
                                 manifest["seeds"], manifest["factionAssignments"], manifest["turtles"]))
actual = {tuple(r[k] for k in fields) for r in runs}
assert actual == expected, f"Incomplete matrix: missing={expected-actual}, extra={actual-expected}"
assert len(runs) == len(actual), "Duplicate runs"
baselines = {tuple(r[k] for k in fields[:-1]): r for r in runs if r["turtles"] == 0}
for run in runs:
    key = tuple(run[k] for k in fields[:-1])
    assert run["initialStateHash"] == baselines[key]["initialStateHash"], f"Different starting state: {key}"
    assert run["metrics"]["oursActions"] == 10 * run["steps"]
    assert run["metrics"]["opponentActions"] == 10 * run["steps"]
    assert run["margin"] == run["ourScore"] - run["opponentScore"]
    assert len(run["startPositions"]) == 20
for original in manifest["sourceAndBinaryHashes"]:
    actual_hash = hashlib.sha256(Path(original["path"]).read_bytes()).hexdigest()
    assert actual_hash == original["sha256"].lower(), f"Input changed during run: {original['path']}"
agent_hash = next(p["sha256"].lower() for p in manifest["sourceAndBinaryHashes"]
                  if p["path"].endswith("javaagents-2022-1.1-jar-with-dependencies.jar"))
assert hashlib.sha256((root / "snapshot/javaagents.jar").read_bytes()).hexdigest() == agent_hash
result = {
    "matrixComplete": True, "matches": len(runs), "pairedStartingStatesVerified": True,
    "engineSteps": sum(r["steps"] for r in runs),
    "actionsExecuted": sum(r["steps"] * 20 for r in runs),
    "originalInputsUnchanged": True, "archivedAgentMatchesTestedBuild": True,
    "mmdMatches": sum(r["opponent"] == "mmd" for r in runs),
    "mmdTurnsOver2000Ms": sum(r["mmdTurnsOver2000Ms"] for r in runs),
    "maximumMmdTurnMs": max(r["maxMmdTurnMs"] for r in runs),
    "matchesWithOurMapPositionErrors": sum(r["metrics"].get("oursMapPositionErrors", 0) > 0 for r in runs),
    "tenScorerMatchesWithOurMapPositionErrors": sum(r["turtles"] == 0 and r["metrics"].get("oursMapPositionErrors", 0) > 0 for r in runs),
}
(root / "validation.json").write_text(json.dumps(result, indent=2) + "\n")
print(json.dumps(result, indent=2))
