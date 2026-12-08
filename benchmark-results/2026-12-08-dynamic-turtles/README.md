# Dynamic turtle tuning — December 8, 2026

Positive on both comparisons in this sample. Recommended cap: **1**.
Final stock-aware cap-one gain: **+44.58** raw mixed-opponent mean margin;
**+18.75** on deterministic local benchmarks.
The local mean weights 32 distinct conditions equally.
These are finite-sample outcomes, not a guarantee on other maps.

See [the report](report.html), [results](results.json), [selection history](selection.json)
and [exact candidate settings](final-policy.json). The actual configured lineup
is saved separately in [configured-lineup.json](configured-lineup.json).

## Cap comparison

The final development sweep used known plentiful maps on seeds 29/59/83,
self-play and the adaptive scorer, both factions, 400 steps. Ceilings are not
quotas; the current admission rules found no simultaneous second useful post.
Earlier prepared-policy validation did actually reach four active turtles and
its cap-four mean change was -19.17; that is a different threshold profile.

| Dynamic ceiling | Development mean gain vs zero | Actual peak | Retained stock blocks |
| --- | ---: | ---: | ---: |
| 0 | +0.00 | 0 | 0 |
| 1 | +29.17 | 1 | 2 |
| 2 | +29.17 | 1 | 2 |
| 3 | +29.17 | 1 | 2 |
| 4 | +29.17 | 1 | 2 |

## Selection and confirmation

Five threshold sets were screened on seed 17. Prepared/cap two won training;
cap one won validation on 29/43, then lost 8.96 in broad confirmation on 59/71.
The plentiful-only refinement lost 55.00 on 83/97. Productive-opportunities won
its development sweep but lost 23.96 in mixed-opponent confirmation on 113/127.
Supplemental local seeds 139/151/167/181 left its combined six-seed local mean
at -1.67. None of those failed gains is presented as a winner.

The stock-aware implementation then retained a useful shell block when returning
to solo scoring. After a new cap sweep it was frozen before confirmation on
**211/223/239/251**, against self-play, adaptive and original MMD, both profiles
and factions, 400 steps, one repetition. Retention was precommitted to positive
paired mean margins in both the local subset and the full mixed-opponent batch,
with complete physical/control audits. Every final map is included.

MMD's threaded planner varies substantially even in inactive controls where
the supply gate forbids every turtle. Its raw changes remain visible, with
opponent/profile/seed breakdowns; they cannot establish a causal turtle effect
in those inactive cases. Repetitions of deterministic local opponents do not
add independent maps. Action-dependent engine randomness changes later tasks
and failures after strategies diverge.

## Banking and verification

Promotions protect feasible solo scoring and assembly, require fresh aligned
support and enemy evidence, avoid friendly collection intent, and require room
for a shell. Setup and quiet-post release timers are separate. Actual opening
pressure, attacks and the ten-turn successful defensive-rotation hold retain
engagement. Handoffs and refill finish before retirement. Constructor scoring
avoids repeated role changes. A returning scorer can keep one bank block.

Nine strategy programs passed. Focused real-engine pickup tests take **3 turns
at a ready bank versus 6 at a bare dispenser**, in both planning orders. They
cover failed detach, cancelled/vanished donations, ownership, refill and assembly.
The retirement test submits from bank stock without another request or attach.
Runtime configuration loading was checked before map initialization.

Across 916 archived games and 7,328,000
engine actions: 154 bank pickups,
0 directly denied friendly collections,
0 failed friendly moves into turtles,
0 shared attachments, 0
own pose errors and 0 peer pose errors. These counters
do not prove zero extra cost on every possible route or queue. The final policy
activates infrequently, so banking exposure is limited.

## Reproduction

From `agents-assemble` with the archived final source and supplied server JAR:

```powershell
.\scripts\test-strategy.ps1
.\scripts\test-head-to-head.ps1 -SkipBuild -PolicyStaffing -Turtles 0 -DynamicCaps 0,1,2,3,4 -PolicyFile javaagents/conf/MukkiAgents/turtle-policies/stock-aware-opportunities.json -SearchNodesPerTurn 12000 -Opponents self,adaptive -Seeds 29,59,83 -Steps 400 -Profiles plentiful -Sides A,B -MaxParallel 8 -Output javaagents/target/reproduction/development-stock
.\scripts\test-head-to-head.ps1 -SkipBuild -PolicyStaffing -Turtles 0 -DynamicCaps 0,1 -PolicyFile javaagents/conf/MukkiAgents/turtle-policies/stock-aware-opportunities.json -SearchNodesPerTurn 12000 -Opponents self,adaptive,mmd -Seeds 211,223,239,251 -Steps 400 -Profiles scarce,plentiful -Sides A,B -MaxParallel 8 -Output javaagents/target/reproduction/confirmation-stock
```

The zero-cap controls keep the same scoring behavior, constructor preparation
and 12,000-node planning allowance as their candidate. They are not pooled with
the older worker-role zero-turtle scores. Setup estimates have an independent
3,000-node allowance and strict solo forecasts an independent 12,000-node view.
No-promotion local controls must preserve scores; the audit checks that invariant.
Use `-SkipBuild -Resume` only after verifying manifest source and binary hashes.

`batches/` contains per-phase tables, every run row, audits and original manifests.
`match-details.zip` contains all 916 matches' exact initial states, settings,
scores, submissions, integrity/attachment diagnostics and available MMD/error logs.
Extract it under `batches/` to combine raw matches with their phase tables.
`snapshots/` retains each tested JAR, Java/test sources and compiled test classes;
the build-to-batch mapping and SHA256 checks are in `provenance.json`.
`final-source.zip` preserves the final workspace sources/configuration/scripts/docs.
Historical source ZIPs have `src/`, `MukkiAgents/` and `scripts/` roots: restore
the first two under `javaagents/src` and `javaagents/conf/MukkiAgents` respectively.
The pinned original MMD submission is commit
`f46e9d5eda5abbe75f9da73834dda50f17044a01`; its strategy was not modified.

Initial wall-clock/shared-estimate-budget screening runs were rejected and are
excluded from these totals. Old configurations and final configurations were
paired within their own builds. Cross-build score totals are not comparisons.
