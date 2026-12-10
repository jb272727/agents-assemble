# Live match adaptation

The authoritative `javaagents/conf/MukkiAgents/` profile now enables automatic
roster discovery and client-side turtle adaptation. `LiveMatchProfile` records
server facts and local evidence; `LiveTurtlePolicy` computes staffing and setup
limits. A ceiling permits opportunities; it never requires filling posts.

## Installed rules

| Current condition | Turtle configuration |
| --- | --- |
| 10–19 active agents | At most 1 active turtle. |
| 20–29 active agents | At most 2. |
| 30–39 active agents | At most 3. |
| 40 active agents | At most 4. |
| Missing team size or match horizon | No new promotions. |
| Current largest task has 1 / 2 / 3 / 4 blocks | Reserve at least 3 / 4 / 6 / 8 living aligned agents for productive work. |
| Too few aligned agents to satisfy that reserve | Lower the local bank ceiling, possibly to zero. Unaligned teammates are not counted as available support. |
| Only one known source of the demanded type | Keep it available to friendlies; no promotion there. A busy bank's underlying dispenser is not counted as a fallback. |
| No current demand, or demand expires before setup plus useful service | No new post for that demand. |
| Fewer than 41 match turns remain with the installed defaults | No new formation. Actual setup must also fit setup + 24 useful turns + 4 retirement turns. |
| Energy below 50 | No new promotion. |
| Visible hazard marker or deactivation within 12 turns | Halve the observer's team ceiling, rounding up; require 4 enemy observations, approach within 2 tiles, setup within 10 turns, 2 idle turns, and a 60-turn retirement/reentry cooldown. |
| Recent deactivation | Also block new admissions for the base 40-turn recovery window after the last disabled observation. |
| Quiet bank exceeds a reduced staffing budget | Retire surplus banks in stable owner-name order when safe. |
| Successful defensive rotation or continuing engagement | Preserve the ten-full-turn hold and continuing engagement, even after a budget reduction. |
| Handoff, customer request or refill is pending | Finish it before routine retirement. |

The normal close-post limits remain three enemy-observation turns within eight
turns, approach within three tiles, setup within thirteen turns, and alternatives
at least eight tiles away. Assembly and feasible solo deliveries have priority.
Fresh friendly collection intent prevents occupying that source during setup.
Setup requires known space for the shell. A returning scorer can retain one
shell block for a feasible solo task.

The aligned-group ceiling is the smaller of the team ceiling and
`max(0, living aligned agents - scoring reserve)`. Claims also enforce the
faction-wide ceiling without exposing unaligned agents' positions or assignments.
An explicit benchmark cap can reduce the ceiling, including zero; it cannot
increase it above the live allowance. Builders, guarding banks and servicing banks
all occupy slots. No dedicated baseline is forced.

Task reserve uses current task requirements, so a match with no solo tasks
immediately leaves more agents for assembly. Match length comes from the actual
`steps` percept, including 800-step matches. Map size affects route feasibility
and setup cost; a larger map does not independently justify more or farther banks.
Task and match deadlines both constrain scoring forecasts.
The useful-service requirement is a prospective payback window, not a new
minimum guarding commitment; quiet posts can still retire under the idle rules.

## Facts, observations and unknowns

The initial percept supplies `teamSize`, `steps` and role definitions. Action
requests supply timestamps, deadlines, current tasks, visible things and agent
status. Profiles reset with the map manager's simulation ID, so a new match does
not inherit hazards, task bounds or discovered types from an earlier round.

Discovered dispenser counts and observed block types are lower bounds. Exact
dimensions are reported only for axes certified by map alignment. The event
probability stays unknown: a recent marker is a reason for caution, not an
estimate of the hidden global event probability. Configuration value
`dispenser-upper-bound: 0` explicitly records that no final dispenser bound was
announced. Live admission uses a known alternative source instead of the old
preliminary supply-band assumption.

The previous fixed `max-active: 1` and minimum dispenser-bound fields remain
available when `live-adaptation.enabled` is false. Archived tuning profiles omit
the live block and retain that fixed-profile behavior. Their historical score
results do not validate the new scaling rules.

Each decision change logs `live-turtle-policy` with the ceilings, threshold
values, reason and observed profile. `HeadToHeadMatch` also records live profiles
in its summaries. It does not supply hidden benchmark map/configuration facts
to the controllers; their match facts come through normal percepts.

## Variable rosters and time budgets

Both authoritative counts are `-1`. EIS queries the supplied status endpoint and
creates connections for the maximum scheduled team size. The Java scheduler
creates a controller for each matching discovered entity, preserving numeric
indices and checking missing/duplicate assignments.

For automatic rosters, map discovery requires exactly the current server-
announced number of unique same-step friendly identities. Idle connections are
excluded from that proof. Missing active participants still prevent discovery;
an unexpected roster change within one simulation invalidates alignment. A new
simulation clears old transforms, messages and policy evidence.

The scheduler batches map sharing during preparation and completes the merged
maps before any action selection. Each group is shared once per batch rather
than rebuilding its merged map for every publisher. Planning retains its
configured node allowance and also stops at the server action deadline with a
50-millisecond margin. This deadline applies in node-budget mode too.

## Validation and limits

Run the complete strategy checks and a small real-engine configuration matrix:

```powershell
.\scripts\test-strategy.ps1
.\scripts\test-live-match.ps1 -SkipBuild
```

The strategy checks include a real local status response advertising 10/40/10,
40 controller registrations, 10→40→10 active map rosters, missing-participant
rejection, deadline handling, source safety and policy limits. A controlled
ten-agent engine scenario actually forms a live-policy three-block bank with
unknown total supply and a known alternative, confirms a defensive rotation,
then reduces its budget to zero. It verifies the engagement hold and subsequent
quiet retirement. Existing ownership, handoff, assembly and stock-reuse checks
remain in the suite.

The smoke matrix compares zero with live allocation at four corners: 10 or 40
agents, 50×50 or 100×100 maps, advertised horizons of 400 or 800 steps, minimum
task sizes 1 or 2 and maximum 3 or 4, two or four block types, and 5% or 20% events.
By default it executes the first 120 turns of each advertised match and audits
actions, deadlines, initial-state pairing, staffing, ownership and position
integrity. `-FullLength` runs the complete horizons. Smoke results are integration
coverage, not a competitive performance claim or evidence that four banks pay
off on every forty-agent map.

The policy deliberately preserves a known fallback. Banks now serve queued
customers from remaining shell stock before replenishing, with one customer
reservation per shell tile and one physical donation at a time. Once no queued
request can use current stock, deferred donations are replenished; an active
refill trip is not interrupted. Sustained banking and
full-length competitive tuning across final conditions remain separate work.
The instructor's `team-mukki.json` attachment is now verified and the authoritative
connection profile is updated. Live authentication still requires the competition
network; see [Debian deployment](preliminary-server.md).
