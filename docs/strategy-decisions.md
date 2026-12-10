# MukkiAgent strategy decisions

Updated December 10, 2026. The December 1 preliminary-test proposals are preserved
below as historical context. The accepted turtle policy below is
the current policy for turtle work.

`javaagents/conf/MukkiAgents/` remains the configuration reference; its deployed
lineup follows the server-discovered `MukkiAgent` roster. Current scoring combines solo deliveries
with the temporary assembly squads described below; the older scoring decisions
remain historical context. Optional turtle behavior and
handoff support are documented in [Turtle dispenser behaviors](turtle-behaviors.md).

## Final-match readiness (December 8, 2026)

Prof. Heflin's [complete email and readiness assessment](final-match-readiness.md)
announce 10–40 agents, maps from 50×50 to 100×100, 400–800 steps, task sizes with
minimum 1 or 2 and maximum 3 or 4, 2–4 block types, and 5%–20% dynamic events.
The email does not specify dispenser counts. The authoritative live profile now
uses zero to mark that upper bound unknown and requires a known alternative
friendly source before admitting a bank.

Automatic roster sizing through EIS and the Java scheduler, verified active
membership per simulation, and live horizon/deadline handling are implemented.
The [live turtle policy](live-turtle-policy.md) reserves scorers by current task
size, allows up to one bank per ten active agents (hard ceiling four), and reacts
to observed hazards and remaining time. The supplied protocol
already reports team size, match length and role capabilities; other hidden
generator settings require announcements or observation with uncertainty.
Continuous friendly bank availability and validation at the new match sizes
remain necessary before raising turtle staffing. The ten-agent cap-one result
below remains evidence for its tested profile, not a validated cap for every
final-match configuration. Current rules and checks are documented separately
from historical performance results; full-length final-match tuning remains work.

## Accepted turtle policy (December 7, 2026)

These are accepted strategy decisions, with provisional staffing numbers to
evaluate in matches. Traffic-based target selection, distinct target claims,
map-aligned bank collection (solo and assembly), dynamic switching, ten-turn
engagement retention, distress calls, and routed combat help are implemented.
The configured roster uses automatic `MukkiAgent` instances; available workers can
temporarily run `TurtleAntic2` inside the same agent/mailbox identity. The
`turtle-policy` block in the authoritative configuration enables this behavior
and supplies planning bounds and damage settings for the supplied server profile.

The December 8 operational settings also expose the active cap, enemy-observation
threshold, affordable setup limit, scoring protection, idle/setup release timers,
and reentry cooldown. Live allocation currently permits up to one
dynamic bank per ten active agents, capped at four and reduced for local scorer
reserves and risk. The per-type staffing table below remains a provisional budget
reference; it does not require filling those slots. Dynamic caps zero through
four are compared separately in the [tuning trials](../benchmark-results/2026-12-08-dynamic-turtles/report.html).

The live policy builds on stock-aware-opportunities and uses constructor for scoring as well as banking: the current
controller implements one-cell moves for both worker and constructor, and both
provide its collection/assembly actions. Keeping this productive role avoids a
role-zone round trip at each transition. A zero-cap comparison keeps the same
prepared scoring role. Assembly work and every feasible solo delivery take
priority over a new post. Fresh aligned collection intent also protects a
friendly's source while the bank would still be under construction. Current live
admission requires another known available source of the same type. The earlier
fixed tuning profile used a minimum announced upper bound of nine; its score
results below apply to that frozen profile, not to the live scaling rules.
A bank finishes queued requests and any refill before
routine release, retains the successful defensive-rotation hold, and returns to
scoring without another role adoption. Setup must have known space for the shell.
An idle post can return to a feasible scoring job, while actual opening pressure,
attacks, and the ten-turn successful-rotation hold retain engagement. A returning
scorer keeps one shell block when it can complete a feasible solo task, instead
of dropping that stock and collecting another block.

The historical fixed December 8 settings gained 44.58 mean score-margin points versus
their matched zero-cap controls in the final 96-game confirmation on four fresh
seeds. The deterministic self-play/adaptive subset gained 18.75, positive on each
seed. Caps one through four tied in the final development sweep because only one
post at a time qualified. Earlier promising settings failed confirmation and are
preserved in the tuning report. These are sample results; MMD scheduling remains
variable, including runs where no turtle activates.

### Turtle behavior and integration

**All dedicated and dynamic turtle allocations should use TurtleAntic-style
behavior for now:** three directly attached blocks, one open bait side, and
reactive rotation. `TurtleAntic2` is the preferred solo variant, retaining its
safe leave-and-return check before stepping off D. The four-block `TurtleAnt`
controller remains available in the code, but is outside this planned allocation.

Workers identify banks, share occupancy, request donations while approaching,
collect only after confirmed detachment, and leave replenishment to the donor.
Customer leases reserve individual shell tiles. The turtle serializes physical
donations, serving queued requests from remaining stock before replenishing;
depleted-side requests wait without blocking other available sides. All deferred
donations are then replenished before routine release. Cancelled pickups reclaim
an uncollected loose donation. Assembly builders/couriers use the same collection
policy. An idle worker can answer a distress call if a traversable route, any digger adoption,
the first attack, and an ordering margin fit the survival window.

Shared locations must use a verified merged map or known transform between the
participants' private map frames. Map alignment and teammate positions/capabilities
are prerequisites for the nearby-ally and assistance policies below; unaligned
raw coordinates cannot establish that an ally or enemy is nearby.

Verified alignment, map sharing, map-team routing, and fresh team-only peer state
are now implemented by the [map-team infrastructure](map-teams.md). Automatic
bank collection, staffing, dynamic behavior changes, and combat/help allocation
now use those verified map-team boundaries.

### Strongest dispenser targets

Favor dispensers with **high enemy traffic**, **costly alternatives**, and
**high friendly traffic**. Enemy traffic gives the turtle someone to disrupt;
costly alternatives make switching sources expensive; friendly traffic lets the
same turtle contribute to our scoring as a block bank. Friendly dependence is
a benefit when the bank can serve it efficiently.

Workers should slightly prefer ready friendly turtle banks when expected
collection-and-delivery times are otherwise comparable. Request a shell block
while approaching so detachment can overlap travel, attach it, and leave the
turtle to replenish. Include expected queue/refill waits in that preference;
avoid long detours to an unavailable bank. Coordinate distinct dispenser targets
so multiple turtles do not spend their slots trying to occupy the same D tile.

### Staffing by configured dispensers per block type

The table is for a ten-agent team. Counts are **per block type**, not total
dispensers. Dedicated turtles are included in the active total; the remaining
turtle slots are dynamic, and the rest of the team scores or explores.

| Configured dispensers per type | Active turtle budget out of 10 | Dedicated baseline | Target policy |
| --- | --- | --- | --- |
| 1-3 | Aim for 4 when useful; cap at 5 | About 2 | Slight preference for monopolizing one demanded block type; use dynamic turtles to complete coverage or staff other valuable banks. |
| 4 | Provisional: use the 5-8 policy, cap at 3 | About 1 | Transition band; this value was not explicitly settled. Favor useful individual banks unless type coverage is inexpensive. |
| 5-8 | Usually 2; cap at 3 | About 1 | Favor enemy-frequented dispensers with costly alternatives; fill extra slots dynamically. |
| 9 or more | 1-2; cap at 2 | None required | Dynamic turtles at demonstrated opportunities; keep most agents scoring. |

These are budgets, not quotas. Do not fill a slot without a useful distinct
dispenser. For example, three block types with one dispenser each provide only
three distinct targets, so the low-count budget does not justify four or five
turtles on those same dispensers. Count turtles building, guarding, replenishing,
or serving bank customers toward the active cap.

Use the announced server configuration to choose an initial band. If its bounds
span bands, provisionally start with the smaller turtle budget associated with
the upper dispenser bound, then reconsider using discoveries and observed traffic.
Thus an explicitly announced 8-12-per-type preliminary profile would start in the
1-2 dynamic turtle band. The final email announces no such bound; the current
live policy keeps total supply unknown. This boundary choice is provisional. Client connection settings do
not reveal the live dispenser count; server bounds are planning information,
and actual counts and locations are discovered through play.

Monopolizing a type is a soft preference in the low-count band. Prefer a type
needed by active tasks, with coverage feasible within the turtle budget and
friendly collection maintained through the banks. Individual high-value targets
can take priority over completing an expensive monopoly.

### Dynamic promotion and engagement retention

A scoring or exploring agent may become a dynamic turtle only when a slot is
available, a friendly with a verified merged map/alignment is nearby, and there
is evidence that the dispenser is valuable. Such evidence can be a known nearby
enemy, observed or reliably reported enemy use/frequenting of this dispenser,
or a strong target assessment from **high enemy traffic, costly alternatives,
and high friendly traffic**. Mere discovery of a dispenser is insufficient.

Check that the nearby friendly is still known to be nearby; prefer support
within the assistance travel window below. Reports should retain their source
and observation step so stale traffic or position reports are not treated as
current presence. Prefer an idle agent or one doing low-importance work whose
interruption costs little; protect imminent submissions and important deliveries.
This is a change of Java behavior, not necessarily a change of the simulation's
server-defined role.

**An agent must remain a turtle while it believes an enemy is trapped in a
navigation cycle.** Start with a simple ten-turn recency heuristic: a confirmed
successful enemy-driven defensive rotation commits the dynamic turtle for the
next ten simulation turns. Each further such rotation refreshes the window.
Assembly, refill, and unrelated rotations do not refresh it; failed rotation
attempts do not establish a new successful engagement.

After ten full turns without an enemy-driven rotation, reassess whether the
enemy cycle continues and whether the bank still warrants the slot. Continued
observed enemy attempts also justify staying beyond the timer; the timer is a
proxy, not proof that a cycle has ended. An ongoing attack/blocked-rotation
engagement also prevents routine release merely because no rotation succeeded.
A temporary scoring opportunity or a lower staffing budget must not evict a
turtle believed to be actively trapping
an enemy. Apply budget reductions by limiting new promotions and releasing
unengaged turtles. Finish any outstanding bank handoff/refill before a routine
return to scoring. Hazard escape and deactivation retain their existing priority.

### Blocked rotations, counterattacks, and assistance

When an enemy threatens the bait side and no safe defensive rotation is legal,
or when the turtle is attacked, call for help from nearby map-aligned friendlies.
An actual attack triggers the call even if rotation remains possible: the armor
and rotation deny dispenser access but do not shield the turtle agent from
ranged clear damage. A failed rotation alone is not proof of an enemy attack;
inspect the blocking cells and attack evidence. Friendly traffic, obstacles,
loose blocks, and random failures can also prevent a rotation.

When a blocking/attacking enemy is confirmed, prefer holding the dispenser,
counterattacking when capable, and calling for assistance over routinely
abandoning the bank. Keep the turtle engaged while relief can arrive and the
position remains defensible. Do not spend turns trying the same physically
blocked rotation without responding to the threat. Target the confirmed enemy
agent rather than its protected attached blocks. A blocked rotation without a
hostile target calls for coordination or obstruction handling, not blind attacks.

Send the turtle/dispenser location, attacker location when known, observation
step, current energy, coordinate frame, and urgency/estimated survival window.
Helpers need fresh aligned positions and should coordinate commitments so the
team sends useful assistance without unnecessarily abandoning scoring jobs.
Update or cancel the call when the attacker leaves, is disabled, or the turtle
escapes/is deactivated. If timely capable help is unavailable and defeat is
imminent, a feasible safe escape remains a survival fallback; blocked rotation
by itself is not a reason to leave.

Use a **nominal seven-turn assistance window** as the initial heuristic. The
coarse distance screen is `distance <= 7 * effective movement speed`: seven
tiles at one tile/turn, fourteen at two, twenty-one at three, and so on. Use the
helper's actual movement capability with its current role, attachments, and
implemented move actions, rather than its unloaded role maximum. The distance
screen alone does not qualify a responder: estimate the traversable route to a
position from which it can attack, include any role-zone trip/adoption and the
first attack action, and allow a margin for action order and failures. Prefer a
helper that can damage or finish the attacker before the turtle is disabled.
Shorten the window when current energy, multiple attackers, or observed damage
indicates less time remains.

The seven-turn rationale is approximate. In the supplied preliminary settings,
a full-energy agent has 100 energy, an adjacent damaging clear removes 16,
and recharge is one per turn. One attacker landing an adjacent hit every turn
can therefore disable a non-counterattacking turtle in seven successful hits.
Existing damage, the turtle's own attack energy cost, attack distance, attacker
count, misses, and action order change the available response time. Values must
come from the applicable server settings/observations rather than become
unconditional constants. See the [damage settings](../final_project_artifacts/cse431prelim.json),
[clear damage rules](scenario.md#clear), and
[recharge implementation](https://github.com/agentcontest/massim_2022/blob/v1.1.1/server/src/main/java/massim/game/environment/positionable/Entity.java#L60-L65).

**Combat capability must be checked before assigning help.** Under the
supplied standard roles, constructor, worker, and explorer have clear range one
and cannot damage agents; digger has damaging clear range five. The current
constructor turtle cannot retaliate merely by issuing `clear`, and an empty
speed-two worker is not immediately a combat helper. Adopting digger requires a role
zone, so include that delay rather than assuming an instant combat switch.
Constructor remains the turtle default. Help calls now select an available
unloaded worker only when its actual one-cell route, digger adoption where
needed, and first attack fit the window. One helper commits to a call at a time.
Only a role with damaging clear range may counterattack a confirmed visible
enemy; constructor turtles request help and retain their bank. A low-energy
turtle without timely combat support may attempt a feasible retreat.
See the [role settings](../server/conf/sim/roles/standard.json) and
[damage capability check](https://github.com/agentcontest/massim_2022/blob/v1.1.1/server/src/main/java/massim/game/GameState.java#L521-L545).

### Solo formation and safety

Use the TurtleAntic family for every planned turtle; keep the simpler solo
`TurtleAntic2` direction: three directly attached blocks, reactive rotation,
and movement off D to bait enemies only when the complete leave-and-return
footprint is established safe **before departure**. Constructor remains the
implemented server role; routed digger help supplies the combat capability
described above. Details
and current visibility limits are in the [behavior guide](turtle-behaviors.md#solo-baiting-with-turtleantic2).

## Accepted map-team policy (December 7, 2026)

**Goal 1 is Dynamic Map Merging & Coordinate Alignment.** This policy supersedes
the older D01/D03 limits on coordination and map sharing below. The
`javaagents/conf/MukkiAgents/` configuration remains authoritative.

Each agent begins with a private local map and a singleton **map team**. Agents
with verified aligned/shared maps act as one team. A shared server faction or
mailbox registration does not establish that relationship. Agents must make no
position, availability, staffing, or capability assumptions about agents outside
their map team, and must not direct ordinary commands or requests to them. A
coordinate from one private frame has no meaning in an unaligned agent's frame.

When friendly agents encounter each other, use their verified identities and a
common observation reference to align coordinates, merge explored maps, and join
the **entire two map teams** transitively. Resolve ambiguous anonymous sightings
before joining; do not guess an identity from a name suffix or assume a survey
result identifies the agent seen before that action executed. Discovery may
cross team boundaries to establish the reference, without authorizing work
orders or interpreting the discovery coordinates as shared locations.

Keep each agent's pose, attachments, active task locations, and turtle target
consistent in its private frame, with explicit transforms for shared locations.
Location-bearing messages need the relevant frame and observation step, and
discovery/coordination state must be scoped to the simulation. Merge observations
with freshness/conflict rules rather than preserving moving occupants, clear
markers, vanished obstacles, or moving goals indefinitely. Repeated encounters
must agree with the existing transform or trigger revalidation; wrapping and
world dimensions require verified evidence.

Worker/turtle banking, nearby support, and later multi-agent work must obey the
same map-team boundary. Within a team, use fresh actual positions/capabilities
before assigning location-dependent work. Identity and alignment remain required
even for a relative shell-block request.

**Implementation status:** workers and turtles now publish reconciled snapshots
before action selection. Unique same-step encounters establish alignment, merge
explored observations, and join map teams transitively. Normal mailbox traffic,
including shell-block handoffs, is restricted to verified map teams. Typed
dispenser hints include their simulation, private frame, and observation step;
the receiving turtle translates them. Fresh peer position/capability reports are
available only inside the team. A new simulation invalidates all old membership
and locations. Ambiguous or incomplete discovery evidence defers joining.

Repeat encounters infer proven wrapping periods; continuous straight relative
motion and the first uniquely identified wrapped sighting can certify an exact
axis size. A period inferred across an observation gap may be a multiple of the
minimal dimension and is reported accordingly. Pathfinding and footprint checks
use proven aliases without changing private poses or active targets. See
[Map teams and coordinate alignment](map-teams.md) for the protocol, freshness
rules, APIs, limitations, and validation. The [incoming-change audit](map-sync-review.md)
preserves the findings about the original unsafe position/survey prototype.

Scoring now includes temporary builder/courier assembly inside verified map teams.
Bank collection, turtle deployment/staffing, dynamic scoring/turtle switching,
engagement timers, and routed combat assistance now use those map/team prerequisites.

## Implemented assembly policy (December 7, 2026)

Updated December 10, 2026 following the self-play diagnosis. Goal #2 uses complete
builder/courier task agreements. Each feasible proposal names an owner and a
source, pickup, staging pose, delivery pose and estimate for every required block.
Every assigned courier accepts the same manifest revision before the builder
commits and anyone collects. A smaller crew may reserve several explicitly
planned trips. Protect active solo deliveries and verified map-team boundaries.

Build the connected shape at a current goal in the required final orientation.
Couriers collect in parallel and stage outside the structure; connections remain
ordered, with matching future-turn actions, confirmed detachment and a fresh
unloaded peer report before advancing. Feasible site proposals replace the
goal-distance election, permitting independent concurrent squads. Missing helpers
and delayed deliveries repair the remaining schedule with renewed agreement.
Warnings attempt loaded escape, and cancelled work checks inventory reuse before
discarding blocks. These changes preserve the accepted turtle policy above;
fresh collection intent protects an assigned source throughout the approach.
Check the full typed structure and current goal terrain before submission.

The engine regression suite demonstrates two-agent two-block scoring and larger
two-agent tasks, including four blocks with three courier deliveries, full-task
acceptance barriers, parallel squads, retained-root repair and loaded escape. See
[development details and validation](development.md#multi-block-assembly). These
in-process tests establish behavior, not competitive throughput.

The assembly ordering needed for #2 is included. Goal #3 is not a prerequisite:
bounded A* remains in place, and reusable route/plan caching is deferred and may
be dropped. The historical planning/caching proposal below does not authorize a
separate caching implementation.

## Earlier preliminary-test proposals

The original scoring proposal for [MukkiAgent](../javaagents/src/main/java/massim/javaagents/agents/MukkiAgent.java) was:

`Explore -> adopt worker -> request and attach a matching block -> reach a goal -> rotate to the required offset -> submit -> repeat`

Check each action's result before advancing. Escape from clear-event markers takes priority over this routine.

The supplied [preliminary configuration](../server/conf/cse431prelim.json) starts 10 agents, allows 2,000 ms per action request, and runs 400 steps. Follow the instructor's live settings if they differ. It permits tasks with **one to three blocks** and only two concurrent tasks, so a one-block task is not guaranteed. Inspect task percepts or a replay from the unchanged setup first. One-block delivery is the first milestone; if it cannot provide a scoring opportunity, prioritize the smallest actual task shape and the minimum cooperation it needs. Waiting for a one-block task is not a sufficient scoring plan.

## Simple proposal for every design decision

| ID  | Decision                       | Proposal for the preliminary test                                                                                                                                                                                                                                                                   |
| --- | ------------------------------ | --------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------- |
| D01 | Coordination architecture      | Let agents run independently. Share only a small table of current and pending roles for norm limits; leave out task allocation and auctions.                                                                                                                                                        |
| D02 | Behavior representation        | Use one Java enum for the scoring states above and a `switch` to choose the next action.                                                                                                                                                                                                            |
| D03 | Map and coordinate alignment   | Keep a separate relative map for each agent. Do not merge maps or calculate the world's dimensions. If a required paired task needs alignment, align just that pair when they meet.                                                                                                                 |
| D04 | Motion reconciliation          | Move one cell per action. Update the local position only after a confirmed successful move. Do not attach other agents during ordinary travel.                                                                                                                                                      |
| D05 | Exploration                    | Give agents different initial headings, then prefer reachable unvisited cells. Use a random legal move when stuck. Every agent explores until it can score.                                                                                                                                         |
| D06 | Map freshness and navigation   | Use bounded BFS on the local map and check the next move against current percepts. Check space for both the agent and its carried block, including rotations. Refresh visible obstacles and occupants each step.                                                                                    |
| D07 | Task complexity                | Implement one-block tasks first. Check the actual preliminary tasks immediately; if necessary, add only the smallest required shape, with one fixed pair if cooperation is needed. Defer general assembly.                                                                                          |
| D08 | Task selection                 | Among supported active tasks, choose one with known required dispensers and a goal, using the shortest estimated delivery route. Reject clearly expired or unreachable attempts.                                                                                                                    |
| D09 | Assignment and ownership       | Each agent keeps its chosen task until it completes or becomes invalid. Multiple agents may deliver the same repeatable task. If a pair is required, give it fixed leader/helper identities.                                                                                                        |
| D10 | Roles and staffing             | Use workers for scoring when norms permit. Use an unrestricted scoring role such as constructor when needed for compliance or the selected fallback shape. Defer specialist scouts, defenders, and saboteurs.                                                                                       |
| D11 | Block acquisition              | Request only a block needed for the current attempt, confirm its appearance, and confirm attachment before leaving. No stockpiles or inventory manager.                                                                                                                                             |
| D12 | Assembly location              | Bring the block to a currently valid goal and orient it there. For a required paired shape, use one goal as the meeting place. Defer remote assembly and space reservations.                                                                                                                        |
| D13 | Connection protocol            | Solo delivery needs no connection protocol. If D07 requires a pair, use matching `connect` actions between that fixed pair, verify the result, and release the helper correctly. Abandon after a short retry limit.                                                                                 |
| D14 | Traffic and deadlock           | Avoid currently occupied agent and block cells. After three blocked steps, take a random safe sidestep and plan again. No traffic reservation system.                                                                                                                                               |
| D15 | Replanning and deadlines       | Keep a working plan. Retry a random action failure; change route after repeated blockage. Cancel if the task disappears, its deadline passes, or the required block is lost. Rediscover goals when they move.                                                                                       |
| D16 | Clear events and energy        | Move the agent and carried block out of marked cells. Prefer detours to clearing; stop optional clearing when energy is low. While deactivated, `skip`; after recovery, rebuild inventory from percepts.                                                                                            |
| D17 | Norm policy                    | Comply with announced Carry limits, including dropping excess attachments before activation. Pause collection when the limit is zero. Use the role table, including pending adoptions, to respect Adopt limits; surplus agents seek a role zone to change roles. No deliberate-violation optimizer. |
| D18 | Opponent awareness and defense | Treat other agents as occupied cells and reroute. Recover from lost blocks through D15. Defer enemy tracking, escorts, and attacks.                                                                                                                                                                 |
| D19 | Action and computation budget  | Send one action per new `actionID`. Use `skip` for deliberate waiting. Bound BFS and retries so all agents respond within the server deadline.                                                                                                                                                      |
| D20 | Simulation lifecycle           | Reset maps, tasks, states, role tracking, and action IDs for each new simulation. After reconnecting, rebuild local state from fresh percepts.                                                                                                                                                      |
| D21 | Evidence and observability     | Log step, agent, state, action/result, and score; include task or norm details when they cause a failure. Save a replay and confirm a successful submission on the supplied setup. Defer a benchmark dashboard.                                                                                     |

For D10, worker and constructor have the same building actions, vision, and clearing capability in the [supplied roles](../server/conf/sim/roles/standard.json). Worker is configured to move two cells while empty, one with one or two attached things, and zero with three or more; constructor is configured for one cell at any permitted load. The supplied server JAR has a movement bug, verified in its bytecode: it attempts the first legal movement step before checking the speed limit, so even configured zero speed permits one step. The same behavior appears in the [pinned movement code](https://github.com/agentcontest/massim_2022/blob/v1.1.1/server/src/main/java/massim/game/GameState.java#L391). Verify the competition server before relying on constructor's intended advantage with larger loads.

All attachment handling must follow the [assignment scenario](../final_project_artifacts/scenario.md): Carry limits count all attachable things. Verify adoption and attachment through percepts rather than assuming the command succeeded.

## Simple proposal for every saboteur choice

Keep sabotage disabled for this preliminary test. The supplied local preliminary profile runs one team, so it cannot evaluate disruption of an opponent.

| ID  | Choice                    | Proposal for the preliminary test                                          |
| --- | ------------------------- | -------------------------------------------------------------------------- |
| S01 | Staffing                  | Zero saboteurs.                                                            |
| S02 | Deployment                | No sabotage deployment trigger. Available agents explore or score.         |
| S03 | Patrol location           | No enemy patrol route.                                                     |
| S04 | Target selection          | No attack targets.                                                         |
| S05 | Attack distance           | No attack policy.                                                          |
| S06 | Movement prediction       | No opponent movement prediction.                                           |
| S07 | Engagement limits         | No engagement or pursuit states.                                           |
| S08 | Recovery and reassignment | Use the ordinary scoring recovery routine. No sabotage reassignment logic. |

Also defer flexible defenders, multiple production groups, remote assembly, cached inventory, auctions, learned policies, and comparative sabotage experiments. None is needed to demonstrate a working scorer.

## Work order for the next 48 hours

1. **Hours 0-4:** Run the supplied setup, confirm team connectivity, and inspect available task shapes. Decide the smallest scoring shape to support before spending time on optional behavior.
2. **Hours 4-24:** Complete the scoring routine and obtain a confirmed submission. If the task check requires a pair, spend this time on that one shape rather than additional strategies.
3. **Hours 24-36:** Run full preliminary matches. Fix failed-action handling, blocked movement, moved goals, clear events, norm handling, and simulation reset where they prevent scoring or continued play.
4. **Hours 36-48:** Use the existing [packaging and Ubuntu launch instructions](preliminary-server.md), verify the packaged agent on the assigned machine when the server is available, and reserve the remaining time for fixes.

The completion check is concrete: all configured agents connect, the team records a nonzero score in a full run on the supplied preliminary setup, and it continues responding through the end. A custom one-block-only practice setup is useful for debugging but does not establish readiness for the supplied test. Record the configuration, revision, and replay for the successful run. Proposals remain unimplemented until verified in the client.

Earlier scoring implementation (superseded by the implemented assembly policy above):

Implementation: all MukkiAgents seek a role zone and adopt **worker** only,
overriding the worker/digger staffing suggestion below. Each agent keeps its own
map, confirms successful one-cell movement, uses bounded A\* with a Manhattan
heuristic, prefers unvisited cells, sidesteps repeated blockage, and escapes
clear-event markers. Deactivated agents skip. Only basic per-step logs are added.

Each worker independently attempts the one-block
request/confirm/attach/goal/rotate/submit loop, confirming progress from server
action results. Multiple agents may select the same repeatable task. Shared
task claims are disabled; no helper roles are used.
Cooperation, norm handling, task cancellation, and inventory reconstruction
after deactivation are deferred. No server role settings are changed.

| Decision            | Simple solution                                                           | Your notes and responses                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                     |
| ------------------- | ------------------------------------------------------------------------- | -------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------- |
| D01 Coordination    | Independent agents; share only role counts for norms.                     | fine                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                         |
| D02 Behavior        | One small Java state machine.                                             | fine: go to get role -> go to do task (go to get resource -> go to goal)                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                     |
| D03 Mapping         | Separate local maps; align only a required cooperating pair.              | fine. fuck coordination                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                      |
| D04 Movement        | Move one cell; update position after confirmed success.                   | sure                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                         |
| D05 Exploration     | Different starting headings; prefer unvisited cells.                      | fine                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                         |
| D06 Navigation      | Basic BFS; check the agent’s and block’s next cells.                      | do A*? **Response:** Yes, A* is a reasonable choice. For our one-cell moves, use Manhattan distance to guide the search toward the destination. Each candidate move must fit the agent and its attached blocks; a route that fits only the agent can fail. Keep the search within the current turn's time budget.                                                                                                                                                                                                                                                                                                                                                                            |
| D07 Task complexity | One-block delivery first; add only the smallest necessary fallback shape. | fine                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                         |
| D08 Task selection  | Choose the supported task with the shortest known delivery route.         | sure                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                         |
| D09 Ownership       | Keep the current task until completion or cancellation.                   | ok. can we just do first come first serve bid on a task. **Response:** Yes, we could use a shared first-come claim for one delivery attempt. That needs no bidding calculation; an auction would compare agents' proposed costs. This claim would coordinate our own agents only. The game allows repeated submissions of the same task, so avoid permanently reserving the entire task name for one agent.                                                                                                                                                                                                                                                                                  |
| D10 Staffing        | Workers by default; constructors when required.                           | I feel like it should be worker by default, digger by need because there's so many obstacles **Response:** That is an option. Workers already clear adjacent obstacles with a role-specific success chance of 30%; diggers clear up to five cells away with a role-specific chance of 100%. General random failures still apply. Switching requires reaching a role zone. A digger cannot request, attach, or submit blocks under these settings, so it must switch back to resume scoring.                                                                                                                                                                                                  |
| D11 Acquisition     | Collect only blocks needed for the current attempt.                       | yes                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                          |
| D12 Assembly        | Orient or assemble directly at a goal.                                    | what does this mean? **Response:** Bring the block to a goal, then arrange it in the position the task requires relative to the submitting agent. Example: the task needs a block south of you at `(0,1)`, but you are carrying it east at `(1,0)`. Stand on a goal cell, rotate it south, then submit on a later turn. For a larger task, "assemble at a goal" means a submitting agent waits there while helpers bring and connect blocks. Only the submitting agent needs to stand on goal terrain. [Submission rules](../final_project_artifacts/scenario.md#submit)                                                                                                                     |
| D13 Connections     | Only implement connections if the required task needs a fixed pair.       | what does this mean? **Response:** A one-block task needs no `connect` action. To join blocks carried by two different agents, position the blocks beside each other and have both agents issue matching `connect(partnerName,x,y)` actions in the same simulation step. Each uses its own carried block's local coordinates. A "fixed pair" means preassigning one leader and one helper instead of choosing partners dynamically. After a successful connection, the helper detaches from its block and the leader keeps the joined structure. This is optional cooperation code if we support tasks that need it. [Connection rules](../final_project_artifacts/scenario.md#connect)      |
| D14 Traffic         | After repeated blockage, sidestep and recalculate the route.              | sure                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                         |
| D15 Replanning      | Retry failures; cancel invalid tasks and rediscover moved goals.          | lets just not do this for now.                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                               |
| D16 Hazards         | Escape marked cells; rebuild inventory after deactivation.                | sure, forget about rebuild inventory after deactivation.                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                     |
| D17 Norms           | Follow carrying and role limits using simple checks.                      | no                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                           |
| D18 Opponents       | Avoid occupied cells; defer combat behavior.                              | forget opponents entirely for now                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                            |
| D19 Action budget   | One action per request; bounded searches and retries.                     | what does this m,ean? **Response:** Each new server request has an `actionID`; choose and send one game action for that ID. If our scheduler calls `step()` again with the same ID, do not send another action. Pathfinding also needs a time or node limit so it returns before the server's deadline, currently 2,000 ms. Our ten agents are stepped sequentially in one client, so their combined planning must fit the request window. Communication can still accompany an action. The suggested retry limit means avoiding endless waiting; your D15 note defers that recovery policy, so this explanation does not add it back. [Action request protocol](protocol.md#request-action) |
| D20 Lifecycle       | Reset state between simulations.                                          | yes? **Response:** Yes. When a genuinely new simulation starts, forget the previous world's map and selected task, reset the state machine, and reset action-request tracking. Otherwise the agent could navigate toward a dispenser from the previous map or ignore new requests. A reconnect during the same simulation is a separate case; reconnecting alone does not mean a new world was created.                                                                                                                                                                                                                                                                                      |
| D21 Evaluation      | Basic logs and a replay showing successful scoring.                       | just basic logs please.                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                      |

| Role        | No attachments | 1 attached thing | 2 attached things | 3+ attached things |
| ----------- | -------------: | ---------------: | ----------------: | -----------------: |
| Default     |              1 |                1 |                 1 |                  1 |
| Worker      |          **2** |                1 |                 1 |              **0** |
| Constructor |              1 |                1 |                 1 |                  1 |
| Explorer    |          **3** |            **0** |             **0** |              **0** |
| Digger      |              1 |            **0** |             **0** |              **0** |

If the bug is still in place, 0 actually still means 1. (But I think 0 still means they cannot pick up any new blocks?)

All roles can see 5 except Explorer can see 7

| Role        | Clear range | Role-specific success chance | Can damage agents? |
| ----------- | ----------: | ---------------------------: | ------------------ |
| Default     |      1 cell |                          30% | No                 |
| Worker      |      1 cell |                          30% | No                 |
| Constructor |      1 cell |                          30% | No                 |
| Explorer    |      1 cell |                          30% | No                 |
| Digger      | **5 cells** |                     **100%** | **Yes**            |

| Attached things | Worker movement per turn | Constructor movement per turn |
| --------------- | -----------------------: | ----------------------------: |
| None            |              **2 cells** |                        1 cell |
| 1               |                   1 cell |                        1 cell |
| 2               |                   1 cell |                        1 cell |
| 3 or more       |              **0 cells** |                    **1 cell** |

bv

Across the three editions of the Agents Assemble scenario in the Multi-Agent Programming Contest (https://www.google.com/search?kgmid=%2Fm%2F0gg6vrn&q=Look+at+the+winning+teams.+What+did+they+do%3F+multi-agent+programming+contest) (2019, 2020/21, and 2022), top-performing teams like LFC / MLFC (University of Liverpool), MMD (ELTE Hungary, 2022 champions), and Blup relied on shared spatial awareness, dynamic assembly lines, and aggressive disruption rather than static role splits. [1] (https://www.researchgate.net/publication/408797185_Optimization-Based_Agents_in_the_16th_Multi-agent_Programming_Contest), [2] (https://cdn-cms.f-static.net/uploads/4661384/normal_61b17e28bb5c9.pdf), [3] (https://research.lancaster-university.uk/en/publications/mlfc-from-10-to-50-planners-in-the-multi-agent-programming-contes/), [4] (https://multiagentcontest.org/)

1. Dynamic Map Merging & Coordinate Alignment

• No Global Coordinates at Spawn. Every agent starts at its own relative (0, 0) with only a local vision radius. [1] (https://livrepository.liverpool.ac.uk/3089755/), [2] (https://cdn-cms.f-static.net/uploads/4661384/normal_61b17e28bb5c9.pdf)
• Pairwise Map Merging. When two teammates spot each other within vision range, they calculate the coordinate offset between their local grids and merge their explored maps into a shared team coordinate system. [1] (https://research.lancaster-university.uk/en/publications/mlfc-from-10-to-50-planners-in-the-multi-agent-programming-contes/), [2] (https://cdn-cms.f-static.net/uploads/4661384/normal_61b17e28bb5c9.pdf)
• Map Size Detection. Top teams like MLFC implemented cartography protocols that watched for wrap-around landmarks (identical dispenser or goal clusters appearing at regular intervals) to deduce the exact width and height of the grid early in the match. [1] (https://research.lancaster-university.uk/en/publications/mlfc-from-10-to-50-planners-in-the-multi-agent-programming-contes/)

2. Decentralized "Master–Helper" Assembly Pipelines

• Dynamic Group Formation. Instead of hardcoding permanent roles, winning teams dynamically formed small ad-hoc squads whenever a high-value 3- or 4-block task appeared. [1] (https://research.lancaster-university.uk/en/publications/mlfc-from-10-to-50-planners-in-the-multi-agent-programming-contes/)
• Master Builder & Couriers. One agent closest to a goal zone acted as the Master (responsible for holding the base block, orienting the structure, and calling submit), while 2 or 3 nearby teammates acted as Helpers that fetched specific block types from dispensers, delivered them to the Master's rendezvous point, executed a synchronized connect, and immediately called detach to go fetch the next piece. [1] (https://research.lancaster-university.uk/en/publications/mlfc-from-10-to-50-planners-in-the-multi-agent-programming-contes/)
• Fallback to Solo Farming. Whenever agents were isolated—or before teammates merged their maps—they defaulted to solo 1-block tasks (just like your current codebase) so no turns were wasted.

3. Automated Planning & Plan Caching

• Search-Based Pathing. Teams like LFC paired a multi-agent framework (such as JaCaMo) with classical automated planners (such as Fast Downward) or joint optimization solvers (like Blup (https://www.google.com/search?kgmid=%2Fg%2F11thd5jn5n&q=Look+at+the+winning+teams.+What+did+they+do%3F+blup)) to plan joint movement and 90-degree rotations around obstacles.
• Plan Caching. Because planning 10 to 50 agents within a strict millisecond budget (like your 35_000_000 nanosecond limit) causes timeouts, winning teams cached computed paths between dispensers and goal zones and only replanned when dynamic clear events or enemy agents blocked the path. [1] (https://ui.adsabs.harvard.edu/abs/arXiv:2006.02736), [2] (https://www.researchgate.net/publication/408797185_Optimization-Based_Agents_in_the_16th_Multi-agent_Programming_Contest), [3] (https://research.lancaster-university.uk/en/publications/mlfc-from-10-to-50-planners-in-the-multi-agent-programming-contes/)

4. Dedicated "Bullies" & Goal-Zone Disruption

• Offensive Sabotage. Winning teams explicitly assigned a small subset of agents—often called "bullies" by MLFC—to camp enemy goal zones and dispensers rather than build blocks.
• How Bullies Won Matches. Bullies used the clear action to destroy blocks attached to opposing agents right before they could submit, physically blocked narrow corridors, and forced enemy builders into deadlocks. Because multi-block tasks require exact synchronization, disrupting just one helper agent frequently caused the opposing team to miss the task's deadline. [1] (https://research.lancaster-university.uk/en/publications/mlfc-from-10-to-50-planners-in-the-multi-agent-programming-contes/), [2] (https://cdn-cms.f-static.net/uploads/4661384/normal_61b17e28bb5c9.pdf)

5. Fast Dispenser Clearing & Tunneling

• Dynamic Role Switching. Rather than keeping dedicated diggers the whole game, agents temporarily adopted high-clear roles only when terrain blocked a dispenser or a direct route to a goal zone, then switched back to worker roles to maximize block throughput.
Which of these winning mechanics would you like to add to your Java agent first: multi-agent map merging, a 2-agent connect protocol, or goal-zone disruption (clear)?
