# Turtle bank integration — December 7, 2026

The final build passed 36 fixed-lineup matches plus eight dynamic-policy
matches: 44 genuine 10-v-10 games and 352,000 engine actions. Fixed lineups
used zero, one, or two TurtleAntic2 agents against self-play, the adaptive
solo scorer, and MMD. Both batches used seed 17, 400 steps, scarce/plentiful
dispensers, and both faction assignments. Dynamic-policy games used self-play
and adaptive opponents with no initial fixed turtles.

| Final-build observation | Result |
| --- | ---: |
| Successful worker bank collections | 31, across 10 matches |
| Friendly collection actions denied by turtle footprint | 0 |
| Failed friendly moves into turtle footprint | 0 |
| Shared friendly/turtle attachment turns | 0 |
| Own position errors | 0 |
| Aligned peer position errors | 0 |
| Active turtle turns | 17,227 |
| Peak dynamic turtles, scarce / plentiful | 2 / 2 |
| Controlled ready-bank pickup, either planning order | 3 turns |
| Controlled bare-dispenser pickup, same setup | 6 turns |

The matching 36 games in the previous benchmark recorded 691 friendly
collection actions denied by turtles and 1,207 peer-position discrepancies in
one game. Scores are not exactly reproducible: bounded wall-clock planning,
MMD thread scheduling, and action-dependent randomness affect later decisions.

The collection changes prevent normal workers from attaching unreleased shell
blocks. Banks detach while customers approach; solo workers and assembly
builders/couriers wait for confirmation, collect, and leave the donor to refill.
Customer leases, cancellation/reclamation, and stale-source replanning prevent
unsafe or indefinite handoffs. Consecutive close dispenser landmarks recover
the reproduced external-drag pose error. Initial occupation is separated from
the stricter safety check for returning after a bait departure.

Allocation now follows the accepted policy: three-block TurtleAntic2 behavior,
traffic/demand/alternative-cost ranking, distinct target claims, configured
per-type staffing bands, protected deliveries, fresh aligned nearby support,
dynamic retirement, and the ten-turn successful defensive-rotation hold.
Distress calls use observed enemies and energy; helpers include actual routing,
role-zone adoption, and a first-hit/action-order margin. The constructor turtle
remains the default. The authoritative configuration explicitly supplies the
preliminary profile's upper dispenser bound and clear/recharge settings.

Eight strategy check programs passed, including real-engine bank tests for
failed detach, competing customers, cancellation, refill, assembly collection,
dynamic promotion/retirement, and digger assistance. The original drag probe
is now a passing pose-recovery regression; engagement retention is also checked.

These trials establish the measured collection and attachment behavior. They
do not establish that every route or refill queue is cost-free, or that turtles
improve team scores. Fixed turtle lineups scored worse overall here. Against
MMD, mean margin changes versus ten scorers were -265/-245 for one/two turtles
with scarce dispensers and -270/-300 with plentiful dispensers. One seed is
insufficient to infer a reliable score effect.

- [Validation results](validation.json)
- [Fixed-lineup scores and diagnostics](fixed/report.html)
- [Dynamic-policy scores and diagnostics](policy/report.html)
- [Fixed raw match archive](fixed-match-details.zip)
- [Dynamic raw match archive](policy-match-details.zip)
- [Tested agent JAR](snapshot/javaagents.jar)
- [Source/configuration snapshot](snapshot/source.zip)
- [Compiled checks](snapshot/test-classes.zip)
- [Strategy-check output](snapshot/strategy-checks.log)

Each batch manifest records source/binary hashes. Raw archives include engine
configuration, initial states, score checkpoints, submissions, attachment and
map-integrity diagnostics, and opponent logs. Slot-cap failures and the earlier
shared-attachment discovery were corrected before these final batches.

Reproduce from `agents-assemble`:

```powershell
.\scripts\test-strategy.ps1
.\scripts\test-head-to-head.ps1 -SkipBuild -Opponents self,adaptive,mmd -Seeds 17 -Steps 400 -Profiles scarce,plentiful -Sides A,B -MaxParallel 6 -Output javaagents/target/head-to-head/bank-fixed
.\scripts\test-head-to-head.ps1 -SkipBuild -PolicyStaffing -Opponents self,adaptive -Turtles 0 -Seeds 17 -Steps 400 -Profiles scarce,plentiful -Sides A,B -MaxParallel 2 -Output javaagents/target/head-to-head/bank-policy
javaagents/target/opponents/.venv/Scripts/python.exe scripts/validate-turtle-banks.py javaagents/target/head-to-head/bank-fixed javaagents/target/head-to-head/bank-policy javaagents/target/head-to-head/bank-validation.json
```
