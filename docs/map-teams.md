# Map teams and coordinate alignment

Workers and every turtle variant now discover aligned teammates and share maps.
Each physical agent retains its own initial-position origin, pose, attachments,
active task, and dispenser target. The deployed `conf/MukkiAgents/` profile now
discovers its connection roster automatically; active simulation rosters can
vary from 10 to 40 independently of that maximum connection capacity.

## Discovery and membership

`MailService` owns one `MapSyncManager`. Configured factions partition discovery;
within a faction each agent starts in a singleton map team. The scheduler calls
`prepareStep()` on every updated agent before any of them chooses an action,
batching map sharing so each resulting group is merged once before selection.
Joining components exchange their accumulated maps, including landmarks no
participant currently sees. Established groups then exchange current direct
observations, avoiding repeated copies of already shared history. Each receiver
retains its previous map and applies the same freshness and conflict rules.
Workers/turtles reconcile the previous server result, observe their private map,
and publish their current view, private position, and confirmed owned footprint.
Direct calls to `step()` also prepare the current request, once.

The server's visible entity percepts identify factions, not individual agents.
Discovery therefore waits for a **complete same-step active roster**: actual
server faction names must agree, initial server `name` identities must be unique,
and their count must equal the initial `teamSize`. For automatic configurations,
idle connections outside that simulation are excluded; fixed-count profiles
continue requiring every registered friendly. Missing current participants
still defer discovery. Client names and server identities may differ completely.
Survey actions and name-suffix matching are unnecessary.

For each visible friendly tile, compare every possible peer's simultaneous view
in the candidate translated frame. All facts in the overlap must agree, including
entities, blocks, obstacles, dispensers, markers, and zones. Empty observed cells
also constrain the match. Small toroidal worlds are considered through possible
periodic projections, so differing nearest images do not exclude the true peer.
The true peer must be among the candidates when the complete roster is present.
A single candidate establishes an encounter; zero or multiple candidates defer
joining and are reconsidered on later snapshots. Differing vision ranges can
permit a verified one-way sighting through the overlapping views.

An encounter computes the peer's local-to-team offset and joins **both complete
map teams**, including unseen members. Every member then receives explored map
observations in its own private frame. Existing members continue sharing after
they leave each other's vision. Discovery never assigns jobs to an unaligned
agent. A roster/identity change within a simulation invalidates the old session;
it cannot silently reuse the previous coordinate transform.

The current transport is the existing single Java client/mail-service process.
Separate client processes and configurations missing friendly agents cannot
establish a complete roster with this implementation. In those cases, discovery
defers and agents continue independently. No guessed map joins are made.

## Coordinate and behavior APIs

Subclasses use the protected `Agent` helpers:

| Helper | Meaning |
| --- | --- |
| `mapTeamMembers()` / `isTeammate(name)` | Verified map-team membership; configured faction membership is insufficient. |
| `mapPeers(maximumAge)` | Fresh team-only peer state: receiving-frame position, observation step, server identity, role/actions, energy, owned block count, deactivation, and implemented loaded movement speed. |
| `mapLocation(point)` | A typed `MapSyncManager.Location` in this agent's stable private frame, tagged with simulation ID and observation step. |
| `localLocation(location, maximumAge)` | Translate a team member's location into this agent's frame; reject unrelated, old-simulation, future, or stale locations. |
| `mapDimensions()` | Proven axis periods, with separate flags distinguishing certified minimal sizes from periods that may be multiples. Zero is unknown. |

Location frame IDs name a private origin rather than a temporary group leader.
An old private-frame location stays meaningful when its owner's team joins a
larger team, while the simulation ID prevents reuse in a later match. Conversion
uses a nearby proven periodic image when wrapping is known.

`sendMessage` and `broadcast` route ordinary traffic only inside the map team.
Unknown, unaligned, or other-faction recipients receive nothing. Sender identity
in `Agent` wrappers cannot be substituted. The discovery coordinator uses its
registered agent objects and view snapshots, separately from behavior messages.
It retains one current view per agent and bounded per-pair cartography metadata;
there is no simulation-long position-message history.

Turtle requests remain turtle-relative cardinal shell tiles, but require map-team
membership. Turtle inbox messages carry their simulation ID and are checked
again before use. Queued requests or active handoffs lose authorization when
alignment/session membership is invalidated. Coordinate-bearing dispenser hints
use `TurtleMessages.dispenserHint(location, type)`; legacy unframed hints are
ignored. See [Turtle dispenser behaviors](turtle-behaviors.md).

## Map freshness and footprints

Every observed cell carries its simulation step. A newer observation replaces
older evidence, including an explicit empty cell replacing an old obstacle.
Out-of-order shared snapshots cannot resurrect cleared terrain. Same-step
terrain disagreements block that cell until a fresh direct observation resolves
them. Occupancy and clear markers are actionable only for the current step.
Unseen goal zones remain uncertain navigation targets instead of disappearing
during a collection trip. Planning prefers more recently observed zones; a fresh
empty observation removes a moved zone, and submission still requires currently
observed goal terrain. Role zones and dispensers remain remembered. A static
obstacle last seen elsewhere remains a belief until newer evidence observes its removal.

Shared snapshots include the observer's body and owned blocks as occupied cells.
Only the receiving agent's own **confirmed current** footprint is ignored by its
planner. Imported attachment percepts cannot create ownership or turn a peer's
armor into free terrain. A* includes carried-footprint rotations and refuses
periodic poses in which two parts would occupy the same physical tile.

Each map also keeps its direct observations separately. An impossible transform
or loop quarantines the affected group into singleton teams and removes imported
evidence; private poses and directly observed memory survive revalidation.

## Wrapping and dimensions

For an already aligned named peer, a repeat encounter compares the predicted
unwrapped separation with the uniquely observed relative displacement. A
nonzero difference is a verified torus loop. Axis-period greatest common divisors
combine such loops and propagate through later team joins. Generic repeated
dispenser/goal patterns never establish a period. Periods inconsistent with
observed relative extents or an already certified exact size trigger revalidation.

A loop across a gap can be multiple laps, so its period is not automatically
reported as the minimal width/height. The coordinator can certify minimality
when it has consecutive complete views, the agents stay on the same row/column,
their relative separation grows monotonically by at most one tile per step,
and the **first possible wrapped sighting** uniquely identifies that peer. A
missing step, turn, unmatched sighting, or ambiguous earlier candidate cancels
that proof. This is opportunistic cartography; agents retain their worker/turtle
actions rather than being assigned a new surveying role.

Map keys, path costs, A*, pickup comparisons, turtle return/refill geometry, and
guard reachability use proven periodic aliases. Private poses and stored active
targets are not rebased. A period that is still a multiple gives a conservative
set of known aliases; unknown additional wrapping can still limit path optimality
and intrusion predictions until more evidence refines the period. Symmetric
scenes can defer discovery and exact dimension certification indefinitely.

## Validation and strategy scope

Run from the repository root:

```powershell
.\scripts\test-strategy.ps1 -FullMatch
```

The suites cover translation, isolated agents, ambiguous/incomplete rosters,
different vision ranges, transitive merges, scoped routing, stale/future/old-round
locations, identity changes, load-aware capabilities, map freshness, peer armor,
quarantine, small wrapped views, periodic routing, and exact-size certification.
Real engine snapshots exercise workers and turtles together, including a worker
following a remote role zone it cannot see. Existing physical turtle regression
checks also cover framed hints and refusal of unaligned/old-session requests.

`-FullMatch` additionally runs ten workers for 400 steps using the bundled cave,
roles, random failures, tasks, goals, events, and regulation settings. The test
compares every published aligned peer position and inferred period against the
engine's hidden truth, checks certified dimensions, and records the largest team,
all-agent planning/preparation time, and observed score. Production agents never
read those hidden absolute positions or dimensions. This is an in-process engine
check, not a live competitive benchmark.

On Ubuntu, build with `sh ./mvnw package`, then run the `MapSyncManagerTest`,
`MapTeamTest`, `MapTeamEngineTest`, `MapTeamMatchTest`, `MukkiAgentTest`,
`IndependentWorkerTest`, and `TurtleAgentTest` main classes with
`javaagents/target/test-classes`, the built agent JAR, and the supplied server JAR
on a colon-separated classpath.

Temporary worker builder/courier squads now use these map-team boundaries and
framed locations for multi-block assembly. See [Multi-block assembly](development.md#multi-block-assembly)
for commitments, synchronized connections, reusable courier deliveries, and
interruption recovery. `AssemblyEngineTest` runs by default with the suites above.
Automatic worker bank collection, turtle deployment/staffing, dynamic behavior
switching, combat helpers, engagement timers, and assistance/counterattack
allocation remain separate strategy work governed by the accepted turtle policy.
