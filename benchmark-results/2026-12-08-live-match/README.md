# Live match adaptation verification ? December 8, 2026

The authoritative profile now discovers its connections/controllers automatically
and computes turtle ceilings from actual match size, current tasks, aligned
support, remaining time, known alternative supply and observed hazards.
The complete rules are in [live-turtle-policy.md](../../docs/live-turtle-policy.md).
The instructor's full email remains in [final-match-readiness.md](../../docs/final-match-readiness.md).

Eleven strategy check programs passed. Coverage includes a local MASSim status
response advertising 10/40/10 and registration of 40 controllers, changing active
rosters, missing-participant rejection, source protection, real action deadlines,
and a controlled engine test that forms a three-block live-policy bank, confirms
an enemy-driven rotation, preserves the engagement hold after a zero-budget
change, and then retires. Existing collection, ownership, assembly and retirement
stock-reuse checks also passed.

Eight real-engine self-play smoke runs compared cap zero with live allocation
(hard ceiling four). Each executed 120 turns with the advertised full match
horizon, preserving paired initial states. They passed action counts, staffing,
late-action, ownership and pose checks. There were zero late actions and no
smoke promotions; these sparse runs therefore do not validate score gains or
four simultaneous banks. The controlled engine test provides actual formation
and retirement coverage.

| Case | Agents/team | Map | Advertised turns | Task sizes | Types | Event chance | Peak combined planning ms |
| --- | ---: | --- | ---: | --- | ---: | ---: | ---: |
| small-solo | 10 | 50x50 | 400 | 1-3 | 2 | 5% | 63 |
| small-assembly | 10 | 50x50 | 400 | 2-4 | 4 | 20% | 49 |
| large-mixed | 40 | 100x100 | 800 | 1-4 | 4 | 5% | 509 |
| large-assembly | 40 | 100x100 | 800 | 2-4 | 2 | 20% | 413 |

The initial timing diagnostic peaked at 2,473 ms for combined preparation and
planning across both simulated teams. Batching map sharing reduced the observed
peak in the final matrix to 509 ms. The earlier diagnostic's validation is kept
separately; this is an engineering timing observation, not a statistical score
comparison. All final smoke action-deadline counters are zero.

Reproduce from `agents-assemble`:

```powershell
.\scripts\test-strategy.ps1
.\scripts\test-live-match.ps1 -SkipBuild
# For full competitive horizons rather than smoke integration:
.\scripts\test-live-match.ps1 -SkipBuild -FullLength -Output javaagents/target/live-match-full
```

`validation.json` describes the scope and cases. `cases/` contains manifests,
paired tables and audits; `engine-matches.zip` contains the eight raw runs.
`source.zip` and `javaagents.jar` freeze the tested implementation, with file
hashes in `provenance.json`. Historical turtle-tuning results in the neighboring
archive remain unchanged and apply to their own fixed ten-agent profile.
The supplied final-server password/attachment have not been verified locally;
all new network tests used a local status fixture.
