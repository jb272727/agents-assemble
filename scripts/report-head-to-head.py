"""Make a portable HTML report and a static matplotlib figure from match results."""
import csv
import html
import json
import statistics
import sys
from pathlib import Path

root = Path(sys.argv[1])
groups = json.loads((root / "aggregate.json").read_text())
runs = [json.loads(p.read_text()) for p in sorted(root.glob("*/summary.json"))]
seed_names = ", ".join(str(seed) for seed in sorted({r["seed"] for r in runs}))
side_names = ", ".join(sorted({r["ourSide"] for r in runs}))
policy_staffing = any(r.get("policyStaffing", False) for r in runs)
bank_metrics = any("oursBankCollections" in r["metrics"] for r in runs)

try:
    import matplotlib
    matplotlib.use("Agg")
    import matplotlib.pyplot as plt
    import numpy as np
    figure, axes = plt.subplots(1, 3, figsize=(14, 4.8), sharey=True)
    categories = sorted({(r["profile"], r["steps"]) for r in runs})
    for axis, opponent in zip(axes, ("self", "adaptive", "mmd")):
        for turtles, offset, color in ((1, -.18, "#2563eb"), (2, .18, "#f59e0b")):
            subset = {(g["profile"], g["steps"]): g for g in groups if g["opponent"] == opponent and g["turtles"] == turtles}
            values = [subset.get(c, {}).get("marginChangeMean", 0) for c in categories]
            x = np.arange(len(categories)) + offset
            axis.bar(x, values, .32, label=f"{turtles} turtle{'s' if turtles > 1 else ''}", color=color)
            for position, category in zip(x, categories):
                seed_values = subset.get(category, {}).get("marginChangeBySeed", {}).values()
                axis.scatter([position] * len(seed_values), list(seed_values), s=22, color="#111827", zorder=4)
        axis.axhline(0, color="#475569", linewidth=.8)
        axis.set_title({"self": "Current MukkiAgent", "adaptive": "Adaptive solo scorer", "mmd": "Published MMD"}[opponent])
        axis.set_xticks(range(len(categories)), [f"{p}\n{s} steps" for p, s in categories], fontsize=9)
        axis.grid(axis="y", alpha=.2)
    axes[0].set_ylabel("Change in our score margin vs. 10 scorers")
    axes[-1].legend(frameon=False)
    figure.suptitle("Turtle allocation: measured score-margin changes")
    figure.text(.5, .015, "Bars: mean across seeds and faction assignments. Dots: each seed's mean. Positive favors turtles.", ha="center", fontsize=9)
    figure.tight_layout(rect=(0, .045, 1, .95))
    figure.savefig(root / "margin-changes.png", dpi=160)
    plt.close(figure)
    plot = '<img src="margin-changes.png" alt="Score-margin changes for one and two turtles, with individual seed means">'
except ImportError:
    plot = ""
if policy_staffing:
    plot = ""

def table(headers, rows):
    return "<table><thead><tr>" + "".join(f"<th>{html.escape(str(h))}</th>" for h in headers) + "</tr></thead><tbody>" + "".join(
        "<tr>" + "".join(f"<td>{html.escape(str(cell))}</td>" for cell in row) + "</tr>" for row in rows) + "</tbody></table>"

score_rows = []
metric_rows = []
for group in groups:
    common = [group[k] for k in ("opponent", "profile", "steps", "turtles")]
    score_rows.append(common + [group["matches"], f"{group['ourScoreMean']:.1f} : {group['opponentScoreMean']:.1f}",
        f"{group['marginMean']:+.1f}", f"{group['marginChangeMean']:+.1f}",
        f"{group['seedMeanMarginChangeMin']:+.1f} to {group['seedMeanMarginChangeMax']:+.1f}",
        f"{group['wins']}/{group['draws']}/{group['matches']-group['wins']-group['draws']}"])
    if group["turtles"]:
        metric_rows.append(common + [f"{group['turtlesReadyMean']:.2f}", f"{group['turtleGuardTurnsMean']:.1f}",
            f"{group['opponentDeniedCollectionActionsByTurtleMean']:.1f}", f"{group['opponentFailedMovesIntoTurtleMean']:.1f}",
            f"{group['oursDeniedCollectionActionsByTurtleMean']:.1f}", f"{group['oursFailedMovesIntoTurtleMean']:.1f}",
            f"{group['turtleDeactivatedTurnsMean']:.1f}", group["matchesWithDuplicateTurtleTargets"],
            group["matchesWithOurMapPositionErrors"]])

mmd_index = {(g["profile"], g["steps"], g["turtles"]): g for g in groups if g["opponent"] == "mmd"}
mmd_rows = []
for profile in ("scarce", "plentiful"):
    for steps in (400, 800):
        baseline = mmd_index.get((profile, steps, 0))
        if baseline is None:
            continue
        effects = [mmd_index.get((profile, steps, count)) for count in (1, 2)]
        mmd_rows.append([profile, steps, f"{baseline['ourScoreMean']:.1f} : {baseline['opponentScoreMean']:.1f}",
            f"{baseline['marginMean']:+.1f}",
            *[f"{effect['marginChangeMean']:+.1f}" if effect else "pending" for effect in effects]])
mmd_table = table(['Dispensers','Steps','10-scorer mean score: ours : MMD','10-scorer margin','1-turtle margin change','2-turtle margin change'], mmd_rows)
mmd_record = []
for count in (0, 1, 2):
    selected = [r for r in runs if r["opponent"] == "mmd" and r["turtles"] == count]
    if selected:
        wins = sum(r["margin"] > 0 for r in selected)
        draws = sum(r["margin"] == 0 for r in selected)
        losses = sum(r["margin"] < 0 for r in selected)
        mmd_record.append(f"{count} turtle{'s' if count != 1 else ''}: "
                          f"{wins} win{'s' if wins != 1 else ''}, "
                          f"{draws} draw{'s' if draws != 1 else ''}, "
                          f"{losses} loss{'es' if losses != 1 else ''}")
mmd_effects = [g["marginChangeMean"] for g in groups if g["opponent"] == "mmd" and g["turtles"] > 0]
effect_note = ""
if mmd_effects and min(mmd_effects) < 0 < max(mmd_effects):
    effect_note = " Turtle allocations improved mean margin in some conditions and reduced it in others."
mmd_record_note = "<p>Against MMD, the recorded results were " + "; ".join(mmd_record) + "." + effect_note + "</p>" if mmd_record else ""

ours_error_matches = sum(r["metrics"].get("oursMapPositionErrors", 0) > 0 for r in runs)
budget_matches = sum(r["mmdTurnsOver2000Ms"] > 0 for r in runs)
ready = [t["firstGuardStep"] for r in runs for t in r["turtleMetrics"] if t["firstGuardStep"] >= 0]
allocated = sum(len(r["turtleMetrics"]) for r in runs) if policy_staffing else sum(r["turtles"] for r in runs)
ready_text = f"{len(ready)} of {allocated} allocated turtles reached their dispenser with three blocks; median first guard step {statistics.median(ready):.0f}." if ready else "No turtle reached guard position."
manifest = json.loads((root / "manifest.json").read_text()) if (root / "manifest.json").exists() else {}
run_date = html.escape(str(manifest.get("date", "Date not recorded")))
checks_note = ""
if manifest.get("existingStrategyChecksPassed"):
    checks_note = "<p>The repository strategy checks passed before this benchmark; see the manifest for the validation command.</p>"
bank_section = ""
if bank_metrics:
    banking_rows = [[r[k] for k in ("opponent", "profile", "ourSide", "turtles")] +
                    [r["metrics"].get(k, 0) for k in ("oursBankCollections", "oursDeniedCollectionActionsByTurtle",
                    "oursFailedMovesIntoTurtle", "oursSharedTurtleAttachmentTurns", "oursOwnPositionErrors", "maxActiveTurtles")]
                   for r in runs]
    bank_section = "<h2>Friendly bank validation</h2>" + table(
        ["Opponent", "Dispensers", "Faction", "Initial turtles", "Donations collected", "Denied friendly collection",
         "Failed moves into turtles", "Shared attachment turns", "Own pose errors", "Peak active turtles"], banking_rows)
lineup_note = ("Workers start without fixed turtles and may temporarily become TurtleAntic2 banks. The turtles column gives the initial fixed allocation; peak active counts appear in the bank table. Margin-change values are not a comparison against a separate scoring-only run."
               if policy_staffing else "Compared fixed allocations of ten scorers, nine scorers plus one TurtleAntic2, and eight scorers plus two TurtleAntic2. Dynamic promotion is disabled in these comparisons.")
strategy_note = ("These runs exercise integrated bank collection, distinct targets, traffic ranking, and assistance; dynamic staffing is "
                 + ("enabled." if policy_staffing else "disabled to preserve the fixed-lineup comparison.")
                 if bank_metrics else "These archived runs predate integrated bank collection and dynamic staffing.")
probe_note = ""
if (root / "turtle-displacement-repro.json").exists() and (root / "TurtleDisplacementProbe.java").exists():
    probe_note = '<p>A separate controlled real-engine probe reproduced one cause of turtle pose drift: a friendly agent attaches to a turtle\'s block, moves the connected structure one tile, and the turtle still believes its old local position after receiving its next real percept. The move and attachment both succeed. See <a href="turtle-displacement-repro.json">probe output</a> and <a href="TurtleDisplacementProbe.java">probe source</a>. This demonstrates a concrete failure mode; it does not establish the cause of every recorded map discrepancy.</p>'
content = f"""<!doctype html><html lang="en"><meta charset="utf-8"><title>Agent head-to-head results — {run_date}</title>
<style>body{{font:15px/1.5 system-ui,sans-serif;color:#172033;margin:40px auto;padding:0 24px;max-width:1450px}}h1{{font-size:30px}}h2{{margin-top:36px}}p{{max-width:1100px}}table{{border-collapse:collapse;font-size:13px;width:100%;margin:20px 0}}th,td{{padding:8px 10px;border-bottom:1px solid #dce3ed;text-align:right}}th{{background:#edf2f8;position:sticky;top:0}}td:first-child,th:first-child{{text-align:left}}img{{max-width:100%}}a{{color:#1d4ed8}}.scroll{{overflow:auto}}code{{background:#f1f5f9;padding:2px 4px}}</style>
<h1>Current agent: head-to-head results</h1><p>{run_date} · {len(runs)} completed matches · 10 agents per team.</p>
<p>{lineup_note} Opponents include the current MukkiAgent, a benchmark-only adaptive solo scorer, and the published <a href="https://github.com/agentcontest/mapc2022-MMD">MMD implementation</a>. MMD revision: <code>f46e9d5eda5abbe75f9da73834dda50f17044a01</code>.</p>
<p>The primary measurement is the change in our score margin against the paired ten-scorer baseline. Positive values favor allocating turtles. {ready_text}</p>
{mmd_record_note}
{plot}
{bank_section}
<h2>Independent benchmark: MMD</h2><p>Changes below are score points against the corresponding ten-scorer baseline. Use the seed ranges in the full table to assess consistency.</p>
<div class="scroll">{mmd_table}</div>
<h2>Scores</h2><p>Recorded seeds: {seed_names}; faction assignments: {side_names}. Each row groups the matching completed runs. Seed ranges describe observed variation, not confidence intervals.</p>
<div class="scroll">{table(['Opponent','Dispensers','Steps','Turtles','Matches','Mean score: ours : opponent','Mean margin','Margin change','Seed mean change range','W/D/L'],score_rows)}</div>
<h2>Setup, interference, and integrity</h2><p>Counts below are per-match means, except the last two columns, which count matches. Ready means the turtle actually occupied its target dispenser with three directly attached blocks. Guard turns include subsequent safe bait steps beside that dispenser. Directly blocked actions are failed collection actions or failed moves whose target intersects the turtle's pre-action footprint; they are measurable interference proxies, not a count of all causally wasted turns. A collection action is a request or attach.</p>
<div class="scroll">{table(['Opponent','Dispensers','Steps','Turtles','Ready','Guard turns','Enemy blocked collection','Enemy blocked moves','Friendly blocked collection','Friendly blocked moves','Disabled turns','Duplicate targets: matches','Our map errors: matches'],metric_rows)}</div>
<h2>Method and limits</h2>
{checks_note}
<p>The real supplied MASSim engine executes all twenty actions per step. Each controller receives its own server observations. Our teams have separate MailService instances; MMD runs its original Python scheduler and clients over the MASSim TCP protocol. Only its optional explanation GUI import is disabled. No hidden positions, maps, or metrics are passed into a controller.</p>
<p>Scarce uses 1–3 dispensers per block type. Plentiful preserves the preliminary profile's 8–12 per type. Other preliminary settings are retained: 50×50 cave map, three block types, tasks of 1–3 blocks, moving goals, events, standard roles, and 1% random action failure. Match lengths are 400 and 800. The authoritative MukkiAgents deployment remains ten MukkiAgent workers; its connection and lineup files were not changed.</p>
<p>The engine starts corresponding opposing agents at identical positions by design. The A/B swap therefore checks faction/action-order effects, not separate geographic starts. Starting engine states are hashed and verified to match across lineups. Later events and tasks can diverge as different actions consume engine randomness. Planning has a wall-clock budget, and MMD uses threads, so identical seeds do not guarantee identical scores. Treat this seed sample as a preliminary comparison.</p>
<p>The 400- and 800-step games are separate simulations with the horizon announced to each team. They are not extensions of the same run. Each match's scores.json also records checkpoints every 100 steps for inspecting startup within that game.</p>
<p>The adaptive opponent changes solo jobs and avoids blocked sources for forty turns. It does not perform multi-block assembly; current MukkiAgent and MMD cover that capability. MMD's original strategy is used without tuning it for this ten-agent, preliminary-profile experiment. These are tests against the published implementation under these conditions, not a recreation of its contest performance.</p>
<p>Our map-position audit detected discrepancies in {ours_error_matches} of {len(runs)} matches; per-match JSON includes up to 100 detailed examples and the total count. The audit covers local Java controllers; MMD's internal map state is not instrumented. These are current-agent defects observed without intervention: matches continue with the agent's own internal state. They limit tactical attribution but do not invalidate the engine's recorded scores. MMD exceeded the nominal 2000 ms action budget in {budget_matches} matches; see individual summaries for counts. The benchmark records delays without injecting timeout penalties.</p>
{probe_note}
<p>{strategy_note} Nearby agents alone do not prove demand, and zero directly blocked actions do not prove that all friendly travel times improved.</p>
<p><a href="runs.csv">All match scores and metrics (CSV)</a> · <a href="aggregate.json">Grouped results (JSON)</a> · <a href="manifest.json">Source and binary provenance</a></p>
<p>Re-run from agents-assemble: <code>.\\scripts\\test-head-to-head.ps1 -MaxParallel 4</code>. Requires Java 17+, git and uv for initial MMD setup. Raw per-match directories contain configuration, initial state, score checkpoints, submissions, turtle metrics, integrity errors, and MMD output.</p></html>"""
(root / "report.html").write_text(content, encoding="utf-8")
print(f"Report: {root / 'report.html'}")
