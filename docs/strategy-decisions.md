# MukkiAgent strategy design decisions

Updated December 1, 2026. Scope: MukkiGames in the CSE 431 tournament using MASSim 2022 Agents Assemble III.

Our proposed direction is to build reliable task delivery first, coordinate small groups for larger patterns, and then evaluate a configurable saboteur assignment. The decisions below separate the choices we must make from optional strategies we can test. Recommendations are **proposed**, not accepted decisions or implemented behavior.

## Competition model and current baseline

**Both teams play simultaneously on the same board.** The course assignment specifies 1v1 matches under the 2022 rules. Teams share physical space, dispensers, goal zones, and the active task pool. Actions are collected each step and generally execute in random order; sending an action earlier does not guarantee it executes first. Agents can obstruct or damage opponents through game actions. See the [course assignment](../final_project_artifacts/project3.pdf), [assignment scenario](../final_project_artifacts/scenario.md#introduction), and [server configuration guide](server.md#server-block).

The supplied preliminary setup is different: [cse431prelim.json](../server/conf/cse431prelim.json) uses `teamsPerMatch: 1` and schedules each team separately. [MukkiPrelimLocal.json](../server/conf/MukkiPrelimLocal.json) also runs one team. Neither configuration can establish whether sabotage works against an opponent. Keep them as connectivity and scoring checks; create a separate two-team profile for competitive evaluation.

| Current fact | Implication for our design |
| --- | --- |
| [MukkiAgent.step()](../javaagents/src/main/java/massim/javaagents/agents/MukkiAgent.java) sends `move(n)` for each new `actionID`. Its random-direction helper is unused. | Connectivity works, but task solving, persistent mapping, recovery, and coordination still need implementation. |
| [MukkiAgents](../javaagents/conf/MukkiAgents/javaagentsconfig.json) starts 10 agents. The preliminary server allows 2,000 ms for actions and runs 400 steps. | Budget the whole team's work on the assigned machine. Read team size and simulation length from initial percepts; final tournament settings may differ. |
| The default role cannot request, attach, connect, or submit blocks. | A scorer must find a role zone and successfully adopt a capable role before attempting a task. |
| Agents observe relative positions on an initially unknown wrapping grid. | Shared Java memory alone does not put agents in the same coordinate frame. |
| Tasks can be submitted repeatedly until their shared completion quota or deadline ends them. Goal zones can relocate following submissions. | Recheck task availability and goal terrain throughout delivery; opponents can invalidate our plans. |

The assignment's scenario describes Carry norms as counting **all attachable things**, including entities and obstacles. The older [repository scenario](scenario.md#carrying-blocks) describes blocks. Use the supplied assignment specification when designing norm handling, and verify the running server's behavior before relying on an edge case.

### Available game roles

These are the supplied [standard role settings](../server/conf/sim/roles/standard.json), not permanent assumptions about tournament configuration. Other roles inherit default actions and unspecified default attributes.

| Game role | Relevant capabilities | Strategic use and constraint |
| --- | --- | --- |
| default | Vision 5; speed 1; clear chance 0.3, range 1. | Initial exploration and escape. Cannot score or damage other entities. |
| worker | Adds request, attach, connect, disconnect, submit; speed `[2,1,1,0]`. | Fast empty travel and one-block deliveries. Three attached things stop movement. |
| constructor | Adds the same block-handling actions; speed `[1]`. | Assembly and movement with larger structures, subject to attachment limits. |
| explorer | Vision 7; survey and attach; speed `[3,0]`. | Fast scouting while empty. An attachment prevents movement; cannot submit. |
| digger | Clear chance 1, range 5; speed `[1,0]`. | Route clearance, defense, or sabotage. Keep it unattached; cannot submit. Global random action failure still applies. |

A **team assignment** such as scout, courier, assembly leader, defender, or saboteur is our policy. A **game role** such as worker or digger determines permitted actions. They are separate decisions.

## Lessons from strong teams

The official [2022 results](https://multiagentcontest.org/2022/#results) rank MMD first with 30 tournament points, GOALdigger second with 22, FIT BUT third with 19, and GOAL-DTU and LI(A)RA tied fourth with 9. These are results for the same scenario generation we use; earlier Agents Assemble strategies need adaptation for roles, norms, and moving goals.

| Team | Relevant design and evidence | Proposed lesson for MukkiAgent |
| --- | --- | --- |
| **FIT BUT** | Its 2022 design has three levels: central strategic planning, mission coordination, and situated agents executing goals. [Team paper abstract](https://www.fit.vut.cz/research/result/c185135/.en) | Separate team allocation, task coordination, and local execution. Start with ordinary Java components inside our existing client. |
| **MMD** | The published code separates global option generation from local agent intentions. It assigns solo or cooperative tasks, selects providers through bids, reserves assembly space and roles, and considers deadlines, congestion, and norms. [Intention generator](https://raw.githubusercontent.com/agentcontest/mapc2022-MMD/main/src/agent/server/intentionGenerator.py) | Make assignments explicit, reserve scarce space, and release commitments when plans fail. |
| **GOALdigger** | Its 2022 paper describes submitter leaders, supporting carriers, and digger saboteurs. Saboteurs targeted carriers near goals, favoring close attacks. The authors also identify delivery capacity sacrificed to sabotage and difficulty reaching useful goals. [Team chapter, sections 2.8, 2.9, and 3.3](https://dokumen.pub/the-multi-agent-programming-contest-2022-coordinating-agents-in-a-dynamic-world-agents-follow-the-rules-or-not-lecture-notes-in-computer-science-13997-3031387112-9783031387111.html) | Treat sabotage as an allocation experiment whose benefit depends on travel time and the opponent. |
| **GOAL-DTU** | Its agents align coordinate systems, elect a task master, estimate delivery times, and use local A*. Plans have time limits and can be abandoned when infeasible. Fixed assembly positions create rigidity when blocked. [Author manuscript, sections 2.1–2.3](https://backend.orbit.dtu.dk/ws/files/331985474/main.pdf) | Put deadlines on cooperation and provide a way to relocate an assembly site. |

MMD's [paper](https://link.springer.com/chapter/10.1007/978-3-031-38712-8_3) also emphasizes explainable intentions and testing. Its notes report repeated A* searches and an elaborate task evaluation whose benefit was uncertain with only two active tasks. Our inference: clear state, useful logs, and reliable execution deserve priority over a sophisticated task optimizer.

## Required design decisions

All entries begin **Open**. The proposed defaults provide an implementation direction while leaving alternatives visible. Record accepted choices and evidence in the decision log below.

### Architecture and world knowledge

| ID and decision | Alternatives and tradeoffs | Proposed default and evidence needed |
| --- | --- | --- |
| D01 Coordination architecture | Independent agents are simple but duplicate work. A central allocator sees team commitments but can stall the team. A distributed auction adds messaging and conflict handling. | Shared team state and a bounded allocator, with local execution and fallback. Verify that a failed assignment cannot leave every agent waiting. |
| D02 Behavior representation | A priority rule list starts quickly; a state machine makes long actions explicit; a full BDI framework adds infrastructure. | Java state machines with named intentions, entry conditions, completion checks, and cancellation. Log why each action was selected. |
| D03 Map and coordinate alignment | Separate maps avoid incorrect merges but limit teamwork. Premature merging spreads localization errors. Absolute coordinates are unavailable in the supplied configuration. | Maintain local maps with frame IDs; merge only after a verified encounter. Update intentions and reservations with every frame change. Test ambiguous sightings and map wrapping. |
| D04 Motion reconciliation | Assuming commanded moves succeeded causes map drift. Reconstructing partial multi-cell movement needs more evidence. | Update position from confirmed action outcomes. Start with single-cell movement; enable faster moves after partial-success reconciliation works. Test random failures, blocked moves, and external movement of attached groups. |
| D05 Exploration | Random walking is cheap but repeats coverage. Frontier exploration spreads coverage but needs memory. Specialized explorers require role-zone travel. | Spread initial headings and prefer unvisited frontiers. Begin scoring as soon as a feasible local task exists. Measure discovery time for role zones, required dispensers, and goals. |
| D06 Map freshness and navigation | Treating old occupancy as certain blocks useful paths; treating it as empty causes collisions. Position-only search ignores carried structures. | Timestamp observations; separate terrain from occupancy. Use bounded A* with attachment-aware move and rotation checks, followed by immediate local validation. Measure stuck time and planning cost. |

### Scoring and cooperation

| ID and decision | Alternatives and tradeoffs | Proposed default and evidence needed |
| --- | --- | --- |
| D07 Task complexity | One-block tasks need little coordination but may be absent. Larger patterns increase reward and expose more failure points. | Implement one-block delivery first, then two-block assembly, then other supported shapes. Keep scouting useful when no solvable task exists. Demonstrate each supported shape before enabling it. |
| D08 Task selection | Highest reward can ignore travel and deadlines. Shortest task can waste a valuable coalition. | Rank feasible plans by expected reward per committed agent-step, including acquisition, travel, assembly, and retry margin. Compare with a simple nearest-feasible baseline. |
| D09 Assignment and ownership | Fixed teams simplify coordination but strand capacity. Dynamic allocation can repeatedly change everyone's job. | Assign agents to a particular submission attempt with an expiry. Permit multiple attempts at the same repeatable task if space and quota uncertainty allow. Test duplicate assignment and task disappearance. |
| D10 Roles and staffing | All workers maximize simple throughput; scouts accelerate discovery; constructors enable larger structures; diggers offer clearance and disruption. | Allocate by current needs and actual capabilities. Switch roles at role zones only when travel and adoption costs are justified. Compare staffing variants without hardcoding team size. |
| D11 Block acquisition | Just-in-time requests minimize clutter. Stockpiles save repeated journeys but can become obsolete or obstruct traffic. | Request blocks for committed plans. Track type, owner, and intended use; reconsider inventory only after measuring dispenser travel as a bottleneck. |
| D12 Assembly location | Building at a goal reduces final travel but creates congestion and exposure. Building elsewhere needs transport of the completed shape. | Reserve a goal cell plus the required block and approach space for a short interval. Relocate if blocked. Compare nearby assembly only when a constructor can transport the shape. |
| D13 Connection protocol | Trying possible partners avoids messages but wastes actions. Explicit handshakes require synchronized state and recovery. | Identify partners and block coordinates, agree on an execution step, issue matching `connect` actions, verify success, and release helpers by detaching the right connection. Use bounded retries. |
| D14 Traffic and deadlock | Pure shortest paths can make agents block each other indefinitely. Permanent reservations waste scarce cells. | Short-lived reservations, deterministic yielding, and a no-progress timeout. Reserve carried-block footprints as well as agent cells. Verify two loaded agents can pass or back out. |

### Resilience and evaluation

| ID and decision | Alternatives and tradeoffs | Proposed default and evidence needed |
| --- | --- | --- |
| D15 Replanning and deadlines | Replanning every step can cause oscillation. Keeping a failed plan strands agents. | Preserve a feasible intention; replan on blocked progress, changed tasks or goals, lost blocks, partner failure, or expired commitments. Compare completion rate and abandoned agent-steps. |
| D16 Clear events and energy | Completing a nearly finished task may be valuable, but deactivation loses attachments and time. | Treat imminent clear markers as an escape priority and consider the entire attached footprint. Keep an energy reserve and recover from deactivation without assuming inventory survives. |
| D17 Norm policy | Automatic compliance costs travel and role changes. Violating a norm consumes energy and may disable a whole working group. | Parse announcements and plan compliance first. Permit exceptions only with an energy forecast. Count team roles and reservations together; evaluate Carry with all attached things under the assignment rules. |
| D18 Opponent awareness and defense | Ignoring opponents leaves production exposed. Permanent escorts reduce scoring capacity. | Publish recent enemy sightings and incoming hit events. Reroute or change assembly sites; dispatch a flexible digger only when the expected protection warrants it. Measure our lost deliveries. |
| D19 Action and computation budget | Heavy search or synchronous waiting can miss deadlines. Returning no action can stall progress. | Send one action per request; use `skip` when intentionally waiting. Bound search, retries, and logs; reserve time for action delivery. Measure total team processing on Ubuntu against the live deadline. |
| D20 Simulation lifecycle | Reusing memory can speed reconnects but leak old maps, tasks, or action IDs into a new match. | Scope state to the simulation; reset request tracking, maps, assignments, and reservations on a new simulation. Reconcile surviving state on a mid-match reconnect. Test consecutive simulations. |
| D21 Evidence and observability | Final score alone hides why we lose. Full percept logs can be expensive. | Log step, assignment, role, action/result, energy, task, planning time, and cancellation reason. Save seeds, configurations, revisions, and replays. Use the experiments below to accept decisions. |

For D08, a starting estimate is `reward × P(completion before deadline) / total committed agent-steps`. Treat this as our proposed heuristic. Travel by parallel carriers overlaps in elapsed time but still consumes each carrier's agent-steps; deadline feasibility must use elapsed completion time separately.

## Additional strategy choices

These extend the baseline and should each be enabled independently for comparison.

| Strategy | Additional decisions it introduces | Gate for adoption |
| --- | --- | --- |
| Saboteur | How many, which opponents, where to patrol, when to attack or retreat, and when to return to useful team work. | Improve competitive results after accounting for our lost production; see the detailed proposal below. |
| Flexible defender and route digger | Escort a carrier, guard assembly, clear routes, or attack opportunistically? How quickly must it respond? | Fewer lost tasks and lower travel time than assigning the same agent to production. |
| Several production groups | Split by goal zone, dispenser cluster, or task? How do groups borrow agents and resolve overlapping reservations? | Higher completed reward without increased deadlock or persistent underused groups. |
| Assembly away from goals | Which safe site, constructor, shape, route width, and entry window? | Successful transport and submission of completed structures under realistic congestion. |
| Repeated delivery routes and inventory | Which blocks to cache, where, how many, who owns them, and when to discard or repurpose them? | Saved travel exceeds wasted collection, clearing, and blockage. Revalidate task and goal availability each cycle. |
| Auctions or joint allocation optimization | What bids include, when to rebid, how to avoid assignment churn, and what to do when computation expires. | A measurable improvement over the bounded greedy allocator within the action deadline. |
| Learned task selection or opponent models | Training data, useful features, evaluation opponents, generalization across maps, and deterministic fallback. | Outperform a transparent heuristic on held-out seeds. Defer until baseline behavior and measurements are stable. |

## Saboteur role proposal

### Mechanics that constrain the role

The assignment allows strategies within the 2022 game rules. A saboteur is an agent using those normal game actions. We do not need a new server role: assign a teammate to sabotage and have it adopt **digger** at a role zone.

In the pinned [v1.1.1 server implementation](https://raw.githubusercontent.com/agentcontest/massim_2022/v1.1.1/server/src/main/java/massim/game/GameState.java), `handleClearAction` targets one cell. Normal clearing leaves blocks attached to an entity intact; deactivation releases attachments, after which dropped blocks can be cleared. Damage targets the entity's cell and requires a role with maximum clear distance greater than one. A target may move before the attack executes. The implementation also consumes clear energy before discovering that the target cell is empty. These details rule out a policy that repeatedly shoots a carried block.

The preliminary configuration has clear cost 2, recharge 1, maximum energy 100, and deactivation duration 10. Damage by Manhattan distance is:

| Distance | 0 | 1 | 2 | 3 | 4 | 5 |
| --- | --- | --- | --- | --- | --- | --- |
| Damage per successful hit | 32 | 16 | 8 | 4 | 2 | 1 |

Distance zero is the self-cell case, not our intended attack position. At distance five, damage equals the configured recharge, so repeated hits alone do not drain a fully recharging target to zero. Against a stationary target starting at 100 energy, uninterrupted adjacent hits require approximately seven successful attacks; distance-two hits require approximately fifteen. These estimates assume recharge 1 between hits and no other energy changes or failures. Travel and missed attacks make actual disruption slower.

Opponent identities, attachment ownership, and energy are not all directly available in ordinary sightings. The server exposes visible attached positions without assigning each to an owner; use conservative spatial association and confidence. An explorer can survey a visible agent, but a digger cannot assume it has that capability. See the [percept and survey definitions](../final_project_artifacts/scenario.md#survey).

### Choices for the first experiment

| ID and choice | Alternatives | Proposed starting policy |
| --- | --- | --- |
| S01 Staffing | Zero, one, or two saboteurs; permanent or flexible assignment. | Keep zero as the scoring baseline. Test one after scoring works. Test two only if one produces a repeatable competitive gain. |
| S02 Deployment | Attack from the start; wait for discovery; attack only when idle. | Deploy after finding a role zone and recent enemy delivery activity. Include adoption and travel in its cost. Avoid taking a carrier out of a nearly finished task. |
| S03 Patrol location | Goals, dispensers, bottlenecks, or pursuit across the map. | Use recent teammate reports to patrol one active enemy delivery area. Leave friendly assembly and approach cells free; expire stale reports. |
| S04 Target selection | Nearest enemy; likely carrier; likely assembly leader; weak target. | Prefer a high-confidence loaded or stationary opponent whose interruption is valuable. Keep a target commitment while it remains useful; avoid switching attacks among healthy targets. |
| S05 Attack distance | Maximum range; always close in; opportunistic attack. | Prefer distance one, allow distance two when approaching is blocked or too costly. Require a plausible benefit before longer-range fire. |
| S06 Movement prediction | Shoot the current cell; predict motion; wait for a stationary target. | Start with stationary or predictably constrained targets. Record observed attack success and sightings rather than treating a command as a confirmed hit. |
| S07 Engagement limits | Pursue indefinitely; fixed timeout; expected-value threshold. | Stop when the target is lost, the area is no longer useful, energy reaches its reserve, or a clear event threatens. Make pursuit and patrol time limits configurable and tune them from replays. |
| S08 Recovery and reassignment | Always remain a saboteur; return to defense, clearance, or scoring. | Use idle time for useful clearance or defense. Returning to scoring requires travel to a role zone and adoption of a scoring role; include that delay. |

Proposed state sequence: **Acquire digger role → travel to reported delivery area → observe → select target → approach or attack → reassess → patrol, retreat, or reassign**. Clear dropped blocks only after confirming they are unattached and that clearing is more valuable than the next attack or team job. Exclude friendly target cells and revalidate sightings every step.

Use this allocation criterion over the same remaining time horizon:

`estimated opponent reward prevented > our production opportunity cost + our added congestion and recovery cost`

A visible hit is an intermediate signal. The outcome is improved match performance. Our agents should not assume they can read the opponent's live score: the normal score percept is the observing team's score. Use local sightings for the policy and both final scores for evaluation.

### Initial staffing comparisons

For the currently configured team of ten, compare these proposed assignment targets after discovery. Scouts can become producers as exploration becomes less valuable; producers include any assembly leaders needed for the chosen tasks.

| Variant | Producers | Scouts | Saboteurs | Purpose |
| --- | --- | --- | --- | --- |
| A | 8 | 2 | 0 | Production baseline. |
| B | 8 | 1 | 1 | Exchange a scout for disruption; watch discovery and relocation delays. |
| C | 7 | 1 | 2 | Measure whether further disruption justifies losing a producer. |

Keep the rest of the policy fixed. These are experiment settings, not accepted staffing decisions; norms and the final team size can require different allocations.

## Implementation order and acceptance evidence

1. **Reliable solo score:** parse percepts, reconcile motion, discover a role zone, adopt worker, request and attach a matching block, orient it correctly, reach a current goal, and submit. Verify repeated scoring and recovery from failed actions.
2. **Shared knowledge and cooperation:** align maps, allocate agents, implement one two-block pattern with a connection handshake, and release every participant on success or cancellation. Expand supported patterns after this works.
3. **Competitive resilience:** run two teams, handle occupied goals, resolve deadlocks, react to hits and clear events, and exercise norms and goal relocation.
4. **Saboteur comparison:** implement the configurable digger assignment and compare A, B, and C against identical opponent policies across paired seeds and swapped sides.
5. **Selected extensions:** optimize the bottleneck shown by the results, then validate the packaged agent on the assigned Ubuntu machine.

The assignment permits contest GitHub code and Java SDK libraries, and requires instructor preapproval for other external libraries or code bases. The proposed baseline uses the existing Java framework. Record provenance for reused code; do not add a solver or agent framework merely to reproduce a reference team's architecture.

### Evaluation protocol

Create a separate manual match with both teams in the **same** schedule entry and `teamsPerMatch: 2`; give each team its own matching client credentials. Do not interpret separately scheduled single-team scores as a sabotage experiment. Keep the professor's preliminary file intact.

Run focused cases for role adoption, one-block submission, paired connections, partial movement, map alignment, occupied goals, dropped blocks, attack targeting, and simulation reset. Then compare complete matches against stock dummy agents, a frozen scoring baseline, and an active competing policy or self-play. Dummy agents alone are insufficient evidence of tournament strength.

Start with ten paired seeds per variant and swap team sides. Reusing a seed controls the setup but does not guarantee identical random trajectories after policies take different actions. Increase the sample when variability obscures the result. Reserve additional seeds for validating the selected policy.

Record:

- Both final scores, score difference, wins/draws/losses, and variation across seeds.
- Our first submission time, completed tasks by size, cancellations, wasted collection, and blocked or waiting agent-steps.
- Role adoption delay, norm penalties, deactivations, block loss, and goal relocation recovery time.
- Saboteur travel and idle time, confirmed attack outcomes, observed enemy deactivations, and our own production changes.
- Team processing time, missed action deadlines, revision, configuration, seed, opponent version, and replay location.

Adopt sabotage only when the combined outcome improves across relevant opponents and map conditions. Lowering the opponent's score while losing more of our own score is grounds to reject or narrow the policy.

## Decision log

Use **Open**, **Proposed**, **Accepted**, **Rejected**, and **Superseded**. Acceptance records an owner, date, rationale, and evidence. When a choice changes, preserve the previous record and link its replacement. Track implementation separately from acceptance.

| Record | Decision | Status | Proposed choice | Owner | Evidence or next step |
| --- | --- | --- | --- | --- | --- |
| ADR 001 | D01 and D02 | Proposed | Shared allocation with local Java state machines. | Unassigned | Verify bounded decisions and useful local fallback. |
| ADR 002 | D07 and D13 | Proposed | Solo delivery, then explicit two-agent assembly. | Unassigned | Record successful deliveries and cancellation recovery. |
| ADR 003 | S01 through S08 | Proposed | Configurable digger saboteur; compare zero, one, and two. | Unassigned | Paired two-team evaluation after scoring baseline. |

### Decision record template

Copy this section for each accepted or contested choice.

- **Record and decision IDs:**
- **Status and date:**
- **Owner and contributors:**
- **Problem and relevant constraints:**
- **Alternatives considered:**
- **Choice and rationale:**
- **Expected benefit and costs:**
- **Implementation status and revision:**
- **Experiment settings and results:**
- **Conditions that would change the decision:**
- **Related or superseded records:**

### Experiment record template

- **Question and decision IDs:**
- **Hypothesis and comparison variants:**
- **Our revision and opponent revision:**
- **Configuration, seeds, and side swaps:**
- **Outcome metrics and observed failure cases:**
- **Results and replay links:**
- **Decision and follow-up:**

## Reference material

- [Course project assignment](../final_project_artifacts/project3.pdf) and [supplied scenario](../final_project_artifacts/scenario.md): course rules, grading, deliverables, and game mechanics.
- [Official MAPC 2022 results and replays](https://multiagentcontest.org/2022/): placement and competitive matches.
- [FIT BUT 2022 paper abstract](https://www.fit.vut.cz/research/result/c185135/.en) and [deSouches source](https://github.com/zborilf/deSouches): hierarchical strategy and implementation reference.
- [MMD paper](https://link.springer.com/chapter/10.1007/978-3-031-38712-8_3), [published code](https://github.com/agentcontest/mapc2022-MMD), and [scheduler](https://raw.githubusercontent.com/agentcontest/mapc2022-MMD/main/src/agent/server/agentSchedulerServer.py): intentions, team state, and scheduling.
- [GOALdigger source](https://github.com/BenPapple/ai-GOALdigger) and [team chapter DOI](https://doi.org/10.1007/978-3-031-38712-8_4): delivery organization and sabotage. The chapter text reviewed above is available in the linked proceedings transcription.
- [GOAL-DTU author manuscript](https://backend.orbit.dtu.dk/ws/files/331985474/main.pdf): map alignment, task planning, and recovery.
- [Pinned MASSim server source](https://raw.githubusercontent.com/agentcontest/massim_2022/v1.1.1/server/src/main/java/massim/game/GameState.java): clear, attachment, submit, and percept behavior.
