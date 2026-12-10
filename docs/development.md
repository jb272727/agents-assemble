# Building and editing our agents

The repository now builds the Java agents and their two supporting modules
(`protocol` and `eismassim`). Run the supplied server and monitor JARs separately.

The [final-match readiness assessment](final-match-readiness.md) preserves Prof.
Heflin's complete email. Its 10–40-agent announcement is now handled by automatic
connection/controller discovery and verified per-simulation active rosters.
See [live turtle adaptation](live-turtle-policy.md) for implemented staffing,
remaining-time, task-reserve and hazard rules and the smoke-test matrix.

## Requirements

- A JDK version 17 or newer. Check with `java -version` and `javac -version`.
- Internet access for the first build to download Maven and dependencies.

The Maven wrapper pins Maven 3.9.9, so a global Maven installation is unnecessary.
Compilation targets Java 17, including when building with a newer JDK.

## Build

From the repository root in PowerShell:

```powershell
.\mvnw.cmd clean package
```

On Ubuntu:

```sh
sh ./mvnw clean package
```

The runnable agent JAR is:

```text
javaagents/target/javaagents-2022-1.1-jar-with-dependencies.jar
```

Always run this newly built JAR when testing source changes. The original JARs
beside `javaagents/conf/` are the prebuilt release and do not change when building.
Use the root build command so Maven builds all three modules in dependency order.

## Run locally

In one PowerShell terminal, starting at the repository root:

```powershell
cd server
java -jar server-2022-1.1-jar-with-dependencies.jar -conf conf/SimplifiedConfig.json --monitor 8000
```

In a second terminal, starting at the repository root:

```powershell
cd javaagents
java -jar target/javaagents-2022-1.1-jar-with-dependencies.jar conf/MukkiLocal
```

Once the agents connect, press Enter in the server terminal. Open
<http://localhost:8000/> to watch. This configuration runs 20 agents on team A
against the single-team `SimplifiedConfig.json`; it is for development, not a
competitive evaluation. Stop the agent process with Ctrl+C after the simulation.
The same Java commands work on Ubuntu.

## Watch three local self-play games

From `agents-assemble/` in PowerShell, choose **one** command and run the other
games whenever you want:

```powershell
.\runSelfPlay.ps1 -Game 1
.\runSelfPlay.ps1 -Game 2
.\runSelfPlay.ps1 -Game 3
```

| Game | Agents per team | Map | Steps | Task sizes | Block types | Event chance | Seed |
| --- | --- | --- | --- | --- | --- | --- | --- |
| 1: small, mixed tasks | 10 | 50x50 | 400 | 1-3 | 2 | 5% | 29 |
| 2: medium, mixed tasks | 25 | 75x75 | 600 | 1-4 | 3 | 10% | 43 |
| 3: large, assembly | 40 | 100x100 | 800 | 2-4 | 4 | 20% | 97 |

These are representative presets within Prof. Heflin's email ranges. His exact
three classroom configurations were not supplied. Unannounced settings retain
the preliminary configuration: cave terrain, 8-12 dispensers per block type,
moving goals, task durations, roles, norms and random action failures. Those are
local practice assumptions; the final email does not confirm them. Edit
`server/conf/MukkiSelfPlayPresets.json` to adjust the preset variables.

The launcher builds the current source, starts the bundled server, and starts
two separate Java agent processes using that same freshly built JAR. Every run
copies `javaagents/conf/MukkiAgents/`, preserving its current class, automatic
roster discovery (`count: -1` in both layers), turtle policy and planning settings.
Only local connection settings and team identity are replaced: team `MG` versus
team `Mirror`, both on localhost with disposable practice credentials. Separate
JVMs isolate team communication and static state. The server schedules exactly
one two-team game with round-robin mode, which avoids the bundled server's
manual-schedule bug.

After **all** agents authenticate, the launcher opens
<http://localhost:8000/> and waits for Enter before starting. Watch there, then
press Enter in PowerShell when finished to close the monitor and release both
ports. Ctrl+C stops an ongoing game and cleans up its processes. Games run as fast
as agent replies allow. Logs, effective server/client configurations, final
scores and browser-compatible replays are saved in a unique directory under
`javaagents/target/self-play/`; a Maven **clean** deletes that directory. For
replaying a saved game, see [the monitor documentation](monitor.md).

Useful options:

- `-SkipBuild`: reuse the existing agent JAR after you have built current source.
- `-Seed 123`: change the map/event seed for another practice run. Scheduling and
  wall-clock planning limits can still change outcomes with the same seed.
- `-NoBrowser`: open the printed monitor URL yourself.
- `-Port 12301 -MonitorPort 8001`: use different ports when the defaults are busy.
- `-PrepareOnly`: generate and print the configuration directory without building
  or starting Java.
- `-Steps 10 -AutoStart -NoBrowser`: run a short connection/monitor check with no
  prompts; `-AutoStart` also closes the monitor automatically at completion.

## Where to implement behavior

Optional `TurtleAnt`, `TurtleAntic`, and `TurtleAntic2` behaviors are also registered with the
scheduler. See [Turtle dispenser behaviors](turtle-behaviors.md) for selection,
shared controller structure, shell-block handoffs, and regression checks.
The authoritative `javaagents/conf/MukkiAgents/` lineup uses `count: -1` in both
layers and resolves controllers from EIS's discovered entity names.

- `javaagents/src/main/java/massim/javaagents/agents/MukkiAgent.java` is our
  editable agent. `step()` answers each action request once. The strategy seeks
  a role zone, adopts `worker`, and scores solo or in temporary assembly squads.
- `Observation.java` reads the current EIS snapshot. `LocalMap.java` keeps each
  agent's private map and runs bounded A* over one-cell moves and block rotations.
- `AssemblyPlan.java` orders connected task requirements and searches pickup and
  delivery poses. `AssemblyCoordinator.java` runs the per-worker builder/courier
  protocol, leases, pickup reservations, and recovery.
- `getPercepts()` exposes the current observations. Persistent map and task
  memory should live in fields on the agent.
- `javaagents/src/main/java/massim/javaagents/Scheduler.java` registers
  `MukkiAgent` alongside the original `BasicAgent`.
- `javaagents/conf/MukkiLocal/javaagentsconfig.json` selects the agent class,
  team, and count.
- `javaagents/conf/MukkiLocal/eismassimconfig.json` selects the server host,
  port, and connection credentials. The legacy scenario key `assemble2020` is
  also used by the official 2022 starter configuration.

Every MukkiAgent targets only `worker` via `PREFERRED_ROLE` in
`MukkiAgent.java`. Isolated workers independently select one-block tasks, request
and confirm blocks, attach and confirm ownership, navigate to a goal, rotate,
and submit. In a verified map team, available workers can instead form a temporary
builder/courier pair for a multi-block task. Tasks remain repeatable: commitments
reserve agents, assembly sites, deliveries, and dispenser pickups, rather than
locking a task name for the whole team. Progress follows actual server results.

Workers and turtles also participate in [map-team discovery and sharing](map-teams.md).
The scheduler prepares all updated snapshots before choosing actions. The mailbox
routes normal messages only within a verified map team; sharing a configured
faction alone does not authorize coordination. Each behavior keeps its private
pose and target coordinates, with explicit frame conversion for shared locations.

Agents avoid occupied cells, escape clear-event markers, and clear adjacent
obstacles only when trapped and energy permits. Disappeared or expired attempts
release their blocks. Norm compliance and inventory reconstruction after
deactivation remain deferred. Logs show step, state, role, local position, action,
previous result, score, task, and assembly assignment/release events.

### Multi-block assembly

The task parser retains every required offset and type, deadline, and reward.
Available workers advertise only inside their verified map team. Builders propose
complete feasible schedules, rather than yielding to a goal-near worker that may
have no feasible plan. Expiring site claims arbitrate overlapping proposals by
commitment, expected finish, and name. Separate sites can run concurrent squads.
Workers carrying an active solo delivery remain unavailable.

Each proposal assigns every remaining block to a named courier, with a typed
requirement, source, pickup, delivery pose, staging pose, dependency, and arrival
estimate. Every participant receives the complete manifest and accepts the same
revision. Nobody collects until all assigned couriers accept and the builder
commits. One courier can own multiple explicitly planned trips; future trips use
that courier's preceding delivery position and availability. Loaded routes through
staging and the final delivery pose are checked during admission. Admission has
an independent bounded node allowance, preserving the worker's navigation budget.
Configured node allowances supplement the live time allowance; they no longer
disable the per-agent wall-clock budget. Search diagnostics distinguish an
exhausted time or node allowance from a route that does not exist.

After commitment, the builder collects its base while different couriers collect
in parallel. Future deliveries wait outside the complete structure in assigned
staging poses. Only the active delivery enters the rendezvous. The builder announces a future
connection turn; the courier acknowledges and holds position. Both use the
partner's observed server entity name and their own local block coordinates in
matching `connect` actions. A successful connect establishes ownership; visible
attachments alone never do. The courier detaches, confirms the result, and reports
release. The builder confirms that the peer is unloaded before advancing. A courier
with another assigned trip remains reserved; a finished courier leaves the site.

This repeats for larger connected shapes. The structure is assembled in the
task's final orientation at the goal, so a worker need not move after acquiring
three blocks. The builder checks every typed offset and current goal terrain
before submitting. Disconnected or inaccessible shapes are skipped. This is a
bounded assembly order and fresh route search, with no reusable route/plan cache.

Offers, readiness, connection turns, releases, and locations carry simulation,
sender-frame, step, contract identity, revision, and delivery index. Helpers hold
one task agreement at a time; changed manifests require a new revision and fresh
acceptance. Stale revisions and retired contracts cannot restart collection.
A dispenser pickup is announced one turn before use, with oldest
reservation/name ordering and a three-step
expiry; solo workers use the same protocol. This prevents two friendly workers
from simultaneously attaching the same newly requested block.

Control messages have an eight-step lease. Delayed or missing couriers and blocked
routes trigger bounded repair of the remaining schedule while retaining completed
work and compatible carried deliveries. Repairs require a new complete agreement.
Actual movement/assembly progress is tracked separately from lease renewal. A
repair with no feasible crew for eighteen turns cancels the agreement.

Hazard warnings suspend connection timing and attempt escape with the entire
owned footprint. Couriers detach a shared connection before escaping. Unmovable
stock can still require emergency release. Permanent obstacles or a confirmed
moved goal relocate the build; temporary occupancy does not invalidate the site.
Failed sites cool down for twelve turns. Cancelled solo and assembly stock first
tries another compatible solo delivery or assembly agreement; unusable stock has
a bounded salvage period and an explicit discard reason. A new simulation resets
contracts, ownership, diagnostics and cooldowns.

`strategy-event` logs proposals, commitments, revisions, blocked deliveries,
expected/actual delivery times, completions, reuse and discards. Periodic
`strategy-counters` include admission rejection reasons, route failure categories,
carrying turns, discarded block counts and time in each behavior. Engine match
summaries export the same counters in `strategyMetrics`; head-to-head runs also
write `strategy-metrics.json`. Logging does not grant access to hidden engine state.

To run the large self-play validation with the authoritative policy:

```powershell
.\scripts\test-head-to-head.ps1 -SkipBuild -PolicyStaffing -Turtles 0 `
    -Opponents self -Seeds 97 -Steps 800 -Profiles plentiful -Sides A -MaxParallel 1 `
    -TeamSize 40 -MapSize 100 -MinTaskSize 2 -MaxTaskSize 4 -BlockTypes 4 `
    -EventChance 20 -SearchNodesPerTurn 12000 -Output javaagents/target/task-squad-match
```

The [December 10 validation](../benchmark-results/2026-12-10-task-squads/validation.json)
records eleven passing regression programs, a full 400-turn worker match, and
an 800-turn 40-agent-per-team self-play run on a 100x100 map. The large run completed
21 tasks across both teams (eight four-block, two three-block and eleven two-block),
with zero late actions or pose/ownership audit errors. Peak combined planning for
both teams was 702 ms, including 62 ms peak preparation. The archived baseline
has matching initial state but missed deadlines and was run concurrently with an
exploratory test; it does not establish a controlled score gain. This single-seed
validation also does not establish a win rate. Source hashes and reproduction
settings are in the neighboring manifest.

Run the dependency-free regression checks in PowerShell:

```powershell
.\scripts\test-strategy.ps1
```

Add `-FullMatch` to run a 400-step ten-worker engine match after the regression
suites. It verifies every reported aligned peer position and inferred map period
against the engine's hidden absolute positions/dimensions. Those absolute values
are used only in the test harness; production agents do not receive them.

`AssemblyEngineTest` uses the bundled server engine and real EIS conversions to
check two-block scoring, reversed action ordering, injected action failures,
three-block repeated-type tasks, a different final orientation, four blocks with
three deliveries by one courier, conflicting/stale offers, blocked-site recovery,
root loss, expiration during connection, unavailable helpers, and isolated solo
scoring. It also withholds acceptance to check the collection barrier, exercises
parallel couriers and separate squads, replaces a missing courier without losing
the root, and verifies loaded hazard escape without task cancellation.
It runs with the other regression suites by default. Use
`-Dassembly.tests.verbose=true` with its Java main class to inspect action logs.

To exercise larger tasks throughout a full ten-worker cave match, run:

```powershell
.\scripts\test-assembly-matches.ps1 -Seeds 17,42
```

This runs separate 400-step matches containing only three-block tasks and only
four-block tasks. It overrides the task-size bounds in memory; competition/client
profiles are not edited. Terrain generation, two concurrent tasks, task durations,
random failures, moving goals, clear events, and norms use the preliminary match
settings. `-Steps`, `-Sizes`, and `-Seeds` select other experiments, and `-SkipBuild`
uses the current build. Runs are sequential so they do not compete for planning
time. There is no network connection or live server change.

Each run saves its effective match configuration, submission steps/sizes, task
availability timeline, planning time, builder cancellation counts, and concise
assembly events under `javaagents/target/assembly-matches/sizeN-seedS-stepsT/`.
The engine score includes actions from the final turn. Spatial correctness checks
still run against hidden engine truth; those coordinates are never supplied to
the workers. These are scenario experiments, with completed submission counts
reported directly, rather than a guarantee of a particular score on every seed.

On December 7, 2026, the 400-step experiments completed six three-block tasks
on seed 17 (540 points), six on seed 42 (540 points), five four-block tasks on
seed 17 (800 points), and two on seed 42 (320 points). Larger tasks were available
from step zero. Some assemblies were cancelled after helper failures, hazards,
or competing site claims; throughput varied with the scenario.

Maven compiles these check classes; the script explicitly runs them after the
build. On Ubuntu, build with `sh ./mvnw package`, then run:

```sh
java -cp 'javaagents/target/test-classes:javaagents/target/javaagents-2022-1.1-jar-with-dependencies.jar' massim.javaagents.agents.MukkiAgentTest
java -cp 'javaagents/target/test-classes:javaagents/target/javaagents-2022-1.1-jar-with-dependencies.jar' massim.javaagents.IndependentWorkerTest
```

## Preliminary competition server

To run the preliminary scenario locally, build from the repository root:

```powershell
.\mvnw.cmd clean package
.\scripts\build-local-server.ps1
```

In one terminal, starting at the repository root:

```powershell
cd server
java -jar target/server-2022-1.1-local-fixed.jar -conf conf/cse431prelim.json --monitor 8000
```

In a second terminal, starting at the repository root:

```powershell
cd javaagents
java -jar target/javaagents-2022-1.1-jar-with-dependencies.jar conf/MukkiPrelimLocal
```

After the 50 clients authenticate, press Enter in the server terminal and open
<http://localhost:8000/>. This runs the professor's `cse431prelim.json` unchanged.
The local client profile starts 10 `MukkiAgent` clients for `MukkiGames`, plus
10 stock `BasicAgent` clients for each other scheduled team (`007`, `BestTeam`,
`V2`, and `SwarmX`). Those local stand-ins supply actions for the scheduled
teams; they are not the other students' implementations. The server runs each
team separately for 400 steps, starting with `007`, then `MukkiGames`.

The supplied server JAR has a manual-schedule parsing bug: it uses the outer
match index instead of the inner team index, so later single-team matches are
skipped. `scripts/build-local-server.ps1` downloads `Server.java` from the
official v1.1.1 commit, changes `teamList.optString(i, "")` to
`teamList.optString(j, "")`, and compiles that class against the supplied server.
It creates a separate JAR under `server/target/`. The original server JAR and
the professor's server JSON remain unchanged. Use the fixed JAR for the full
local schedule.

All these clients connect to `localhost`. Restart the Java agent process after
editing the JSON files; client configuration changes do not require a rebuild.
The `MukkiAgents` profile for the remote competition server discovers its roster
automatically with `count: -1` in both configuration files.

See [Running MukkiAgent through Guacamole](preliminary-server.md) for the
verified final `MG` configuration, Debian transfer, and launch instructions.
`MukkiAgents` connects to `cse431-comp.cse.lehigh.edu`; `MukkiLocal` connects to localhost.

On Debian or Ubuntu, use the launcher from any working directory:

```sh
sh /path/to/agents-assemble/runMukki.sh
```

It builds the current source with the Maven wrapper, then starts the automatic-roster
competition profile. Use `--skip-build` to run the existing JAR or `--build-only`
to compile without connecting. `--config MukkiLocal` selects the local profile;
start a compatible local simulation server separately. This launcher leaves
match start to the competition server. The existing `runMukki.ps1` starts a
local simulation server and uses the already-built agent JAR.

## Two-team turtle benchmark

Run genuine ten-versus-ten matches in the supplied simulation engine:

```powershell
.\scripts\test-head-to-head.ps1 -MaxParallel 4
```

This compares zero, one, and two `TurtleAntic2` agents against current
`MukkiAgent` workers, a benchmark-only adaptive solo scorer, and the published
MMD competition implementation. Defaults cover seeds 17, 29, and 43; both A/B
faction assignments; 1-3 and 8-12 dispensers per block type; and 400/800 steps:
216 matches. The engine intentionally gives opposing agents corresponding
starting positions, so the faction swap is an ordering check, not a geographic
swap. Each team receives only its own observations and communication.

Java 17+, git, and `uv` are needed for the full benchmark. Initial setup clones
MMD at revision `f46e9d5eda5abbe75f9da73834dda50f17044a01` and creates a Python
3.10 environment under ignored `javaagents/target/opponents/`. MMD uses its
original scheduler and MASSim TCP clients; only the optional explanation GUI
import is disabled. This external code is an opponent, not part of our deployed
agent or its dependencies. The adaptive scorer avoids blocked sources for
forty turns and changes solo jobs; it does not implement multi-block assembly.

Results default to `javaagents/target/head-to-head/full/`: `report.html`,
`runs.csv`, `aggregate.json`, source/binary hashes, and per-match configurations,
initial engine states, submissions, score checkpoints, turtle metrics,
map-position audit errors, and MMD output. Install `matplotlib` in the benchmark
environment to include the optional static score-margin chart. Use `-Output`
to select another directory, `-Resume` to continue missing matches, and
`-Opponents`, `-Seeds`, `-Steps`, `-Profiles`, or `-Sides` to narrow a run.
Use `-SkipBuild` only with already compiled current source. Preserve output
outside `target/` before a clean build.

The primary comparison is each lineup's change in score margin against its
matching ten-scorer baseline. Paired runs verify identical initial engine
states; subsequent tasks/events can diverge with action-dependent randomness.
Wall-clock planning limits and MMD's threaded scheduling also prevent exact
score reproduction. Failed actions into a turtle's footprint measure direct
interference, not every causally wasted turn. Map-position discrepancies are
recorded without altering agent decisions or aborting matches. Fixed-lineup
benchmarks disable worker promotion so their zero/one/two allocations stay
comparable; add `-PolicyStaffing -Turtles 0` to exercise the configured dynamic
policy separately. The configured ten-worker roster enables dynamic banks by
default through its `turtle-policy` block; its planning inputs must match the
announced server profile.

`TurtleBankEngineTest`, included in `test-strategy.ps1`, compares ready bank and
bare-dispenser pickup latency in both planning orders. It also exercises failed
detachment, cancellation/reclamation, competing customers, replenishment,
assembly bank collection, dynamic promotion/retirement, and routed digger help.
Queued-customer checks exercise two real workers receiving different shell blocks
before the first refill, in both planning orders. Turtle checks also drain the
whole shell before restoring it, preserve the original opening, skip depleted
requests in favor of available stock, and recover from cancellation, deactivation
and injected failures during deferred replenishment.
`TurtleAgentTest` now replays the real-engine shared-attachment drag and checks
pose correction, along with the ten-turn confirmed-rotation hold.

Match summaries additionally record `oursBankCollections`,
`oursSharedTurtleAttachmentTurns`, `oursOwnPositionErrors`, `maxActiveTurtles`,
and `activeTurtleTurns`. `attachment-errors.json` records the first shared
attachment observations with both actions and physical positions. A bank attach
counts only when the engine reports success on a shell/donation tile. Neither
zero failed collection actions nor bank occupancy alone demonstrates a time
saving; keep the controlled latency checks and the match exposure counts.

## Dynamic turtle tuning

Compare maximum dynamic allocations independently of fixed turtle lineups:

```powershell
.\scripts\test-head-to-head.ps1 -PolicyStaffing -Turtles 0 -DynamicCaps 0,1,2,3,4 -PolicyFile javaagents/conf/MukkiAgents/turtle-policies/prepared.json -SearchNodesPerTurn 12000 -Opponents self,adaptive -Seeds 17 -Steps 400 -Profiles scarce,plentiful -Sides A,B -MaxParallel 8 -Output javaagents/target/dynamic-tuning/training
```

Each cap is permission to promote, not a quota. Cap zero retains the same
scoring policy and role preparation. Each match records the exact policy JSON,
cap, search allowance, promotion/release/scoring transitions, peak and average
staffing, guard exposure, donations, and attachment/pose diagnostics. The report
pairs each nonzero cap with zero using the same opponent, seed, profile, step
count, faction, and repeat. Add `-Repeats 2` for repeated games and
`-SkipBuild -Resume` to finish missing cases with the same tested build.

The initial five profiles in `javaagents/conf/MukkiAgents/turtle-policies/` vary entry evidence,
setup cost, idle/dwell time, cooldown, scoring protection, and constructor
preparation. The seed-17 screen selected prepared/cap two; validation on 29/43
with MMD added selected cap one. That gain failed confirmation on 59/71, and a
plentiful-only refinement failed on 83/97. Preserve those failed refinements in
reports. The subsequent productive-opportunities candidate protects all feasible
scoring and friendly source intent, checks setup space, and uses opening pressure
for retention. Its development sweep uses known seeds 29/59/83 and caps zero
through four; confirmation on 113/127 and an additional local check on
139/151/167/181 failed to establish an improvement. Stock-aware retirement then
retains an existing block for a feasible solo job, with a new cap sweep on the
known plentiful maps and frozen confirmation on 211/223/239/251. Keep phases
separate. A fixed
12,000-node search allowance reduces wall-clock noise; the adaptive benchmark
uses the same work-budget mechanism. MMD's threaded planning remains variable.
Admission estimates use a separate allowance so a declined promotion leaves
ordinary scoring unchanged. No-promotion local controls must match zero-cap
scores; the report audits that invariant along with effective caps, direct
friendly interference, and physical ownership. `report-turtle-tuning.py` combines
the phase reports while retaining unsuccessful settings and fresh-seed breakdowns.

The retained stock-aware policy gained 44.58 raw mean margin in its 96-game
confirmation and 18.75 in the local subset. Both means were positive on each
fresh seed. The complete archive contains 916 games, including failed candidates;
see [the final report](../benchmark-results/2026-12-08-dynamic-turtles/report.html).
MMD's inactive controls also vary, so retain raw subgroup results and avoid
attributing that scheduling noise to turtles.

`PlanningBudgetTest` checks exhaustion, same-turn reuse, new-turn reset, shared
assembly views, and isolated admission estimates. Bank checks also protect short
scoring jobs, reject discovery-only activation, preserve the current constructor
on retirement, wait for incoming requests, and recover from a vanished donation.

## Source provenance

The module source directories and module POMs were restored from the official
[MASSim 2022 v1.1.1 release](https://github.com/agentcontest/massim_2022/tree/v1.1.1),
commit `a213453d493c618e6a575af85a34edea5a8e9d0e`. That release declares
`javaagents:2022-1.1`, `eismassim:4.5`, and `protocol:2.5`, matching the supplied
JAR names. The root POM is a small local aggregator for these three modules.
The module POMs use Java's release-17 compiler option, and the two assembly
plugins are pinned to version 3.7.1. The scheduler registration and
`MukkiAgent` are local additions. The turtle behaviors also extend the scheduler,
agent mailbox helpers, observation parser, and local navigation; the server's
simulation rules remain in the supplied JARs.
The EIS dependency repository URL uses `raw.githubusercontent.com` in place of
the obsolete `raw.github.com` hostname from the original POM.
The existing `COPYING.txt` contains the project's AGPL license.

The [Apache Maven wrapper](https://maven.apache.org/wrapper/) scripts were
generated using wrapper plugin 3.3.2 with the `only-script` distribution.
Runtime libraries are those already declared by the official MASSim modules.
The assignment requires instructor approval before adding other external
libraries or code bases to the agent.
