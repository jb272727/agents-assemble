"""Build a phase-separated report, preserving unsuccessful turtle refinements."""
import argparse
import html
import json
import statistics
from collections import defaultdict
from pathlib import Path

parser = argparse.ArgumentParser()
parser.add_argument("experiments", type=Path)
parser.add_argument("output", type=Path)
parser.add_argument("--confirmation", default="confirmation-stock")
parser.add_argument("--development", default="development-stock")
parser.add_argument("--candidate-cap", type=int, default=1)
parser.add_argument("--extra-batch", action="append", default=[], metavar="PHASE:NAME")
args = parser.parse_args()
out = args.output
out.mkdir(parents=True, exist_ok=True)
batches = [("training", f"fair-{name}") for name in
           ("selective", "responsive", "sustained", "prepared", "prepared-selective")]
batches += [("validation", "validation-prepared"),
            ("failed confirmation", "confirmation-prepared-cap1"),
            ("failed refinement", "confirmation-supply-aware"),
            ("supply gate check", "scarce-supply-gate"),
            ("failed development", "development-productive"),
            ("failed confirmation", "confirmation-productive"),
            ("failed supplemental confirmation", "supplemental-productive"),
            ("development", args.development)]
batches += [tuple(spec.split(":", 1)) for spec in args.extra_batch]
batches += [("confirmation", args.confirmation)]
summaries, validations, runs = [], [], []
for phase, name in batches:
    root = args.experiments / name
    validation = json.loads((root / "validation.json").read_text())
    validations.append(dict(phase=phase, batch=name, **validation))
    for record in json.loads((root / "aggregate.json").read_text()):
        summaries.append(dict(phase=phase, batch=name, **record))
    for record in json.loads((root / "runs.json").read_text()):
        runs.append(dict(phase=phase, batch=name, **record))

confirmation = [r for r in summaries if r["phase"] == "confirmation"]
candidate = next(r for r in confirmation if r["cap"] == args.candidate_cap)
zero = next(r for r in confirmation if r["cap"] == 0)
checks_passed = all(v["passed"] and v["complete"] and v["unpairedMatches"] == 0 for v in validations)
local_groups = defaultdict(list)
for run in runs:
    if run["phase"] in {"confirmation", "supplemental confirmation"} and run["opponent"] != "mmd" and run["dynamicCap"] == args.candidate_cap:
        local_groups[tuple(run[k] for k in ("opponent", "profile", "seed", "ourSide", "steps"))].append(run)
local_conditions = []
for key, repeated in sorted(local_groups.items()):
    row = dict(zip(("opponent", "profile", "seed", "ourSide", "steps"), key))
    row.update({metric: statistics.mean(r[metric] for r in repeated)
                for metric in ("margin", "marginChange", "ourScoreChange", "opponentScoreChange")})
    row["repetitions"] = len(repeated)
    local_conditions.append(row)
local_gain = statistics.mean(r["marginChange"] for r in local_conditions)
local_breakdown = {dimension: {str(value): statistics.mean(r["marginChange"] for r in local_conditions if r[dimension] == value)
    for value in sorted({r[dimension] for r in local_conditions}, key=str)} for dimension in ("opponent", "profile", "seed")}
confirmed = local_gain > 0 and candidate["marginChangeMean"] > 0 and checks_passed \
    and any(r["promotions"] > 0 for r in runs if r["phase"] == "confirmation")
conditions = {}
for dimension in ("opponent", "profile", "seed"):
    conditions[dimension] = {}
    for value in sorted({r[dimension] for r in runs if r["phase"] == "confirmation"}, key=str):
        rows = [r for r in runs if r["phase"] == "confirmation"
                and r["dynamicCap"] == args.candidate_cap and r[dimension] == value]
        conditions[dimension][str(value)] = dict(matches=len(rows), meanGain=statistics.mean(r["marginChange"] for r in rows),
                                                ourScoreChange=statistics.mean(r["ourScoreChange"] for r in rows),
                                                opponentScoreChange=statistics.mean(r["opponentScoreChange"] for r in rows))
result = dict(date="2026-12-08", selectedPolicy=candidate["policy"], selectedCap=args.candidate_cap,
              beatsZeroOnConfirmation=confirmed, allAuditsPassed=checks_passed,
              beatsZeroOnLocalFreshMaps=local_gain > 0,
              rawMixedOpponentConfirmationPositive=candidate["marginChangeMean"] > 0,
              recommendedCap=args.candidate_cap if confirmed else 0,
              retentionRule="Positive local and full raw mixed-opponent paired mean margins; complete passing physical/control audits.",
              freshLocal=dict(meanMarginGain=local_gain, distinctConditions=len(local_conditions),
                              meanMargin=statistics.mean(r["margin"] for r in local_conditions),
                              baselineMeanMargin=statistics.mean(r["margin"]-r["marginChange"] for r in local_conditions),
                              breakdown=local_breakdown, conditions=local_conditions),
              confirmationMeanMarginGain=candidate["marginChangeMean"],
              confirmationMeanMarginZero=zero["marginMean"],
              confirmationMeanMarginCandidate=candidate["marginMean"],
              confirmationMeanGainBySeed=candidate["marginChangeBySeed"],
              confirmationBreakdown=conditions,
              totalMatches=sum(v["matches"] for v in validations),
              totalEngineActions=sum(v["engineActions"] for v in validations),
              friendlyDeniedCollections=sum(v["friendlyDeniedCollections"] for v in validations),
              friendlyFailedMovesIntoTurtle=sum(v["friendlyFailedMovesIntoTurtle"] for v in validations),
              bankCollections=sum(r.get("oursBankCollections", 0) for r in runs),
              retainedBankBlocks=sum(r.get("retainedBankBlocks", 0) for r in runs),
              sharedAttachmentTurns=sum(r.get("oursSharedTurtleAttachmentTurns", 0) for r in runs),
              ownPositionErrors=sum(r.get("oursOwnPositionErrors", 0) for r in runs),
              peerPositionErrors=sum(r.get("oursMapPositionErrors", 0) for r in runs),
              maxLocalTeamPlanningMs=max(v["maxLocalTeamPlanningMs"] for v in validations),
              batches=validations)
(out / "results.json").write_text(json.dumps(result, indent=2) + "\n")
(out / "all-aggregates.json").write_text(json.dumps(summaries, indent=2) + "\n")

def table(headers, rows):
    return "<div class=scroll><table><tr>" + "".join(f"<th>{html.escape(str(h))}</th>" for h in headers) + "</tr>" + "".join(
        "<tr>" + "".join(f"<td>{html.escape(str(c))}</td>" for c in row) + "</tr>" for row in rows) + "</table></div>"

def experiment_table(records):
    return table(["Batch", "Policy", "Cap", "Games", "Mean margin", "Gain vs zero", "Own score change", "Enemy score change",
                  "Mean active", "Peak", "Promotions", "Returns to scoring", "Bank pickups", "Retained stock"],
                 [[r["batch"], r["policy"], r["cap"], r["matches"], round(r["marginMean"], 2), round(r["marginChangeMean"], 2),
                   round(r["ourScoreChangeMean"], 2), round(r["opponentScoreChangeMean"], 2), round(r["meanActive"], 3),
                   r["peakActive"], r["promotions"], r["resumedScoring"], r["oursBankCollections"], r["retainedBankBlocks"]] for r in records])

plot = ""
try:
    import matplotlib
    matplotlib.use("Agg")
    import matplotlib.pyplot as plt
    figure, axes = plt.subplots(1, 2, figsize=(11, 4.5))
    development = [r for r in summaries if r["batch"] == args.development]
    axes[0].bar([r["cap"] for r in development], [r["marginChangeMean"] for r in development], color="#3975ad")
    axes[0].set(title="Current policy: development maps", xlabel="Maximum dynamic turtles", ylabel="Mean margin change vs zero", xticks=range(5))
    axes[1].bar([0, args.candidate_cap], [0, local_gain], color=["#9ca3af", "#21825b" if confirmed else "#a84141"])
    axes[1].set(title="Fresh local benchmarks (repeats averaged)", xlabel="Maximum dynamic turtles", xticks=[0, args.candidate_cap])
    for axis in axes:
        axis.axhline(0, color="#374151", linewidth=.8)
        axis.grid(axis="y", alpha=.2)
    figure.tight_layout()
    figure.savefig(out / "margin-gains.png", dpi=170)
    plt.close(figure)
    plot = '<img src="margin-gains.png" alt="Dynamic cap comparison on development maps and fresh-map confirmation">'
except ImportError:
    pass

outcome = "beat zero in both local and mixed-opponent confirmation samples" if confirmed else "did not establish a winning configuration"
local_rows = [[dimension, value, round(gain, 2)] for dimension, values in local_breakdown.items() for value, gain in values.items()]
breakdown = [[dimension, value, d["matches"], round(d["meanGain"], 2), round(d["ourScoreChange"], 2), round(d["opponentScoreChange"], 2)]
             for dimension, values in conditions.items() for value, d in values.items()]
phase_sections = []
for phase in dict.fromkeys(phase for phase, _ in batches if phase != "confirmation"):
    phase_sections.append(f"<h2>{html.escape(phase.capitalize())}</h2>" + experiment_table([r for r in summaries if r["phase"] == phase]))
final_policy_path = next((args.experiments / args.confirmation).glob("*/turtle-policy.json"))
policy = json.loads(final_policy_path.read_text())
(out / "final-policy.json").write_text(json.dumps(policy, indent=2) + "\n")
content = f'''<!doctype html><html lang="en"><meta charset="utf-8"><meta name="viewport" content="width=device-width,initial-scale=1"><title>Dynamic turtle tuning - December 8, 2026</title>
<style>body{{font:15px/1.55 system-ui,sans-serif;max-width:1500px;margin:35px auto;padding:0 24px;color:#172033}}table{{border-collapse:collapse;width:100%;font-size:13px;margin:20px 0}}td,th{{padding:9px;border-bottom:1px solid #dce3ed;text-align:right}}th{{background:#edf2f8}}td:first-child,th:first-child{{text-align:left}}img{{max-width:100%}}a{{color:#1d4ed8}}.result{{background:#edf2f8;padding:16px 22px;border-radius:8px}}.scroll{{overflow:auto}}pre{{overflow:auto;background:#f5f7fa;padding:18px}}</style>
<h1>Dynamic turtle tuning</h1><p>December 8, 2026 · {result['totalMatches']} completed games · {result['totalEngineActions']:,} real-engine actions</p>
<p class="result"><strong>{html.escape(candidate['policy'])}, maximum {args.candidate_cap} dynamic turtle(s)</strong> {outcome}. Local mean gain: <strong>{local_gain:+.2f}</strong> across {len(local_conditions)} distinct conditions; mixed-opponent raw mean gain: <strong>{candidate['marginChangeMean']:+.2f}</strong>. These are sample results, not a guarantee across maps. Recommended cap: {result['recommendedCap']}.</p>
{plot}<h2>Fresh local benchmark comparison</h2><p>Self-play and adaptive-scorer results use all final confirmation maps, averaging repeated games before weighting distinct conditions equally. No fresh map is discarded. The stock-aware policy was frozen before testing seeds 211/223/239/251. Scarce cases remain in the local mean with their zero policy effect. Retention requires positive gains on both the local and raw mixed-opponent comparisons, with all audits passing.</p>
{table(['Breakdown','Condition','Mean margin gain'], local_rows)}
<h2>Original mixed-opponent confirmation: raw results</h2><p>Each contrast pairs the same initial engine state, opponent, map profile, seed, faction assignment, match length and repeat with cap zero. A cap is permission, never a quota. Scarce-profile suppression is reported through the effective cap. Repeated local games are deterministic controls, not additional independent maps; MMD uses threaded planning and can vary substantially between repetitions, including cases with effective cap zero. Its raw score changes are descriptive and are not evidence of turtle benefit or harm in those inactive controls. Raw mixed-opponent mean gain: {candidate['marginChangeMean']:+.2f}.</p>
{experiment_table(confirmation)}{table(['Breakdown','Condition','Candidate games','Margin gain','Own score change','Enemy score change'], breakdown)}
<h2>Selection history</h2><p>Five threshold profiles were fitted on seed 17. Prepared/cap two won that screen, but cap one won validation on seeds 29/43. That apparent gain failed broad confirmation on 59/71. A plentiful-only refinement also failed on 83/97. Productive-opportunities gained on development maps but failed its mixed-opponent confirmation on 113/127. Four additional local seeds 139/151/167/181 also left the six-seed local mean slightly negative. Stock-aware retirement then addressed discarded bank inventory, with a new development sweep and a frozen fresh-map confirmation. All failed refinements are retained below. Earlier wall-clock/shared-admission-budget sweeps were rejected because planning estimates changed scoring work; they are excluded from these totals.</p>
{''.join(phase_sections)}
<h2>Exact final candidate settings</h2><pre>{html.escape(json.dumps(policy, indent=2))}</pre>
<h2>Behavior and checks</h2><p>The stock-aware policy protects every feasible solo job and assembly, requires a clear setup footprint, and avoids a source with a fresh aligned friendly collection intent. It can retire to a viable scoring opportunity, retaining one shell block when that block can complete a solo job. The engine regression verifies submission without another request or attach. Setup and quiet-post timers are separate; pressure on the opening and actual attacks retain engagement. A successful enemy-driven defensive rotation retains the post for ten full turns. Incoming donations, handoffs and refill finish before routine retirement. Scoring and banking reuse constructor to avoid repeated role-zone trips.</p>
<p>Ordinary planning shares a 12,000-node allowance per agent turn in these comparisons. Setup estimates have an independent 3,000-node view, and strict scoring forecasts have a separate 12,000-node view. Declined promotion must preserve cap-zero local scoring. Nine strategy programs check bank handoffs, formation, movement, assembly, map alignment and planning limits; the runtime configuration probe checks loading before map initialization. Real-engine pickup checks cover both planning orders: a ready bank takes 3 turns versus 6 at a bare dispenser.</p>
<p>Across reported games: {result['bankCollections']} bank collections; {result['friendlyDeniedCollections']} directly denied friendly collections; {result['friendlyFailedMovesIntoTurtle']} failed friendly moves into turtles; {result['sharedAttachmentTurns']} shared attachment turns; {result['ownPositionErrors']} own-position errors; {result['peerPositionErrors']} peer-position errors. Audits passed: {checks_passed}. Maximum combined local planning time: {result['maxLocalTeamPlanningMs']} ms. Zero direct interference counters do not prove every route or queue has zero extra cost; low-activation final policies provide limited banking exposure.</p>
<h2>Limits and reproduction</h2><p>Later tasks and action failures use action-dependent randomness. Score gains therefore do not by themselves measure blocks denied to the enemy. Map, faction and opponent effects vary; fresh seeds remain a small sample. No opponent-specific identity or benchmark seed is used by the policy.</p>
<p><a href="results.json">Audit summary</a> · <a href="all-aggregates.json">All aggregates</a> · <a href="selection.json">Selection history</a> · <a href="final-policy.json">Exact settings</a> · <a href="provenance.json">Build hashes</a> · <a href="README.md">Reproduction and archive guide</a></p></html>'''
(out / "report.html").write_text(content, encoding="utf-8")
print(json.dumps({k: result[k] for k in ('beatsZeroOnLocalFreshMaps', 'recommendedCap', 'freshLocal', 'confirmationMeanMarginGain', 'totalMatches', 'totalEngineActions')}, indent=2))
