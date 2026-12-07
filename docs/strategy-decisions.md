# MukkiAgent preliminary-test design decisions

Updated December 1, 2026. Scope: the preliminary test in 48 hours.

The first sections preserve the earlier **simplified proposals**. The accepted decisions and current implementation are recorded under **ACTUAL DESIGN DECISIONS FOR NOW** below. Tournament optimization can follow the preliminary test.

The original scoring proposal for [MukkiAgent](../javaagents/src/main/java/massim/javaagents/agents/MukkiAgent.java) was:

`Explore -> adopt worker -> request and attach a matching block -> reach a goal -> rotate to the required offset -> submit -> repeat`

Check each action's result before advancing. Escape from clear-event markers takes priority over this routine.

The supplied [preliminary configuration](../server/conf/cse431prelim.json) starts 10 agents, allows 2,000 ms per action request, and runs 400 steps. Follow the instructor's live settings if they differ. It permits tasks with **one to three blocks** and only two concurrent tasks, so a one-block task is not guaranteed. Inspect task percepts or a replay from the unchanged setup first. One-block delivery is the first milestone; if it cannot provide a scoring opportunity, prioritize the smallest actual task shape and the minimum cooperation it needs. Waiting for a one-block task is not a sufficient scoring plan.

## Simple proposal for every design decision

| ID | Decision | Proposal for the preliminary test |
| --- | --- | --- |
| D01 | Coordination architecture | Let agents run independently. Share only a small table of current and pending roles for norm limits; leave out task allocation and auctions. |
| D02 | Behavior representation | Use one Java enum for the scoring states above and a `switch` to choose the next action. |
| D03 | Map and coordinate alignment | Keep a separate relative map for each agent. Do not merge maps or calculate the world's dimensions. If a required paired task needs alignment, align just that pair when they meet. |
| D04 | Motion reconciliation | Move one cell per action. Update the local position only after a confirmed successful move. Do not attach other agents during ordinary travel. |
| D05 | Exploration | Give agents different initial headings, then prefer reachable unvisited cells. Use a random legal move when stuck. Every agent explores until it can score. |
| D06 | Map freshness and navigation | Use bounded BFS on the local map and check the next move against current percepts. Check space for both the agent and its carried block, including rotations. Refresh visible obstacles and occupants each step. |
| D07 | Task complexity | Implement one-block tasks first. Check the actual preliminary tasks immediately; if necessary, add only the smallest required shape, with one fixed pair if cooperation is needed. Defer general assembly. |
| D08 | Task selection | Among supported active tasks, choose one with known required dispensers and a goal, using the shortest estimated delivery route. Reject clearly expired or unreachable attempts. |
| D09 | Assignment and ownership | Each agent keeps its chosen task until it completes or becomes invalid. Multiple agents may deliver the same repeatable task. If a pair is required, give it fixed leader/helper identities. |
| D10 | Roles and staffing | Use workers for scoring when norms permit. Use an unrestricted scoring role such as constructor when needed for compliance or the selected fallback shape. Defer specialist scouts, defenders, and saboteurs. |
| D11 | Block acquisition | Request only a block needed for the current attempt, confirm its appearance, and confirm attachment before leaving. No stockpiles or inventory manager. |
| D12 | Assembly location | Bring the block to a currently valid goal and orient it there. For a required paired shape, use one goal as the meeting place. Defer remote assembly and space reservations. |
| D13 | Connection protocol | Solo delivery needs no connection protocol. If D07 requires a pair, use matching `connect` actions between that fixed pair, verify the result, and release the helper correctly. Abandon after a short retry limit. |
| D14 | Traffic and deadlock | Avoid currently occupied agent and block cells. After three blocked steps, take a random safe sidestep and plan again. No traffic reservation system. |
| D15 | Replanning and deadlines | Keep a working plan. Retry a random action failure; change route after repeated blockage. Cancel if the task disappears, its deadline passes, or the required block is lost. Rediscover goals when they move. |
| D16 | Clear events and energy | Move the agent and carried block out of marked cells. Prefer detours to clearing; stop optional clearing when energy is low. While deactivated, `skip`; after recovery, rebuild inventory from percepts. |
| D17 | Norm policy | Comply with announced Carry limits, including dropping excess attachments before activation. Pause collection when the limit is zero. Use the role table, including pending adoptions, to respect Adopt limits; surplus agents seek a role zone to change roles. No deliberate-violation optimizer. |
| D18 | Opponent awareness and defense | Treat other agents as occupied cells and reroute. Recover from lost blocks through D15. Defer enemy tracking, escorts, and attacks. |
| D19 | Action and computation budget | Send one action per new `actionID`. Use `skip` for deliberate waiting. Bound BFS and retries so all agents respond within the server deadline. |
| D20 | Simulation lifecycle | Reset maps, tasks, states, role tracking, and action IDs for each new simulation. After reconnecting, rebuild local state from fresh percepts. |
| D21 | Evidence and observability | Log step, agent, state, action/result, and score; include task or norm details when they cause a failure. Save a replay and confirm a successful submission on the supplied setup. Defer a benchmark dashboard. |

For D10, worker and constructor have the same building actions, vision, and clearing capability in the [supplied roles](../server/conf/sim/roles/standard.json). Worker is configured to move two cells while empty, one with one or two attached things, and zero with three or more; constructor is configured for one cell at any permitted load. The supplied server JAR has a movement bug, verified in its bytecode: it attempts the first legal movement step before checking the speed limit, so even configured zero speed permits one step. The same behavior appears in the [pinned movement code](https://github.com/agentcontest/massim_2022/blob/v1.1.1/server/src/main/java/massim/game/GameState.java#L391). Verify the competition server before relying on constructor's intended advantage with larger loads.

All attachment handling must follow the [assignment scenario](../final_project_artifacts/scenario.md): Carry limits count all attachable things. Verify adoption and attachment through percepts rather than assuming the command succeeded.

## Simple proposal for every saboteur choice

Keep sabotage disabled for this preliminary test. The supplied local preliminary profile runs one team, so it cannot evaluate disruption of an opponent.

| ID | Choice | Proposal for the preliminary test |
| --- | --- | --- |
| S01 | Staffing | Zero saboteurs. |
| S02 | Deployment | No sabotage deployment trigger. Available agents explore or score. |
| S03 | Patrol location | No enemy patrol route. |
| S04 | Target selection | No attack targets. |
| S05 | Attack distance | No attack policy. |
| S06 | Movement prediction | No opponent movement prediction. |
| S07 | Engagement limits | No engagement or pursuit states. |
| S08 | Recovery and reassignment | Use the ordinary scoring recovery routine. No sabotage reassignment logic. |

Also defer flexible defenders, multiple production groups, remote assembly, cached inventory, auctions, learned policies, and comparative sabotage experiments. None is needed to demonstrate a working scorer.

## Work order for the next 48 hours

1. **Hours 0-4:** Run the supplied setup, confirm team connectivity, and inspect available task shapes. Decide the smallest scoring shape to support before spending time on optional behavior.
2. **Hours 4-24:** Complete the scoring routine and obtain a confirmed submission. If the task check requires a pair, spend this time on that one shape rather than additional strategies.
3. **Hours 24-36:** Run full preliminary matches. Fix failed-action handling, blocked movement, moved goals, clear events, norm handling, and simulation reset where they prevent scoring or continued play.
4. **Hours 36-48:** Use the existing [packaging and Ubuntu launch instructions](preliminary-server.md), verify the packaged agent on the assigned machine when the server is available, and reserve the remaining time for fixes.

The completion check is concrete: all configured agents connect, the team records a nonzero score in a full run on the supplied preliminary setup, and it continues responding through the end. A custom one-block-only practice setup is useful for debugging but does not establish readiness for the supplied test. Record the configuration, revision, and replay for the successful run. Proposals remain unimplemented until verified in the client.




ACTUAL DESIGN DECISIONS FOR NOW:

Implementation: all MukkiAgents seek a role zone and adopt **worker** only,
overriding the worker/digger staffing suggestion below. Each agent keeps its own
map, confirms successful one-cell movement, uses bounded A* with a Manhattan
heuristic, prefers unvisited cells, sidesteps repeated blockage, and escapes
clear-event markers. Deactivated agents skip. Only basic per-step logs are added.

Each worker independently attempts the one-block
request/confirm/attach/goal/rotate/submit loop, confirming progress from server
action results. Multiple agents may select the same repeatable task. Shared
task claims are disabled; no helper roles are used.
Cooperation, norm handling, task cancellation, and inventory reconstruction
after deactivation are deferred. No server role settings are changed.

| Decision | Simple solution | Your notes and responses |
| --- | --- | --- |
| D01 Coordination | Independent agents; share only role counts for norms. | fine |
| D02 Behavior | One small Java state machine. | fine: go to get role -> go  to do task (go to get resource -> go to goal) |
| D03 Mapping | Separate local maps; align only a required cooperating pair. | fine. fuck coordination |
| D04 Movement | Move one cell; update position after confirmed success. | sure |
| D05 Exploration | Different starting headings; prefer unvisited cells. | fine |
| D06 Navigation | Basic BFS; check the agent’s and block’s next cells. | do A*? **Response:** Yes, A* is a reasonable choice. For our one-cell moves, use Manhattan distance to guide the search toward the destination. Each candidate move must fit the agent and its attached blocks; a route that fits only the agent can fail. Keep the search within the current turn's time budget. |
| D07 Task complexity | One-block delivery first; add only the smallest necessary fallback shape. | fine |
| D08 Task selection | Choose the supported task with the shortest known delivery route. | sure |
| D09 Ownership | Keep the current task until completion or cancellation. | ok. can we just do first come first serve bid on a task. **Response:** Yes, we could use a shared first-come claim for one delivery attempt. That needs no bidding calculation; an auction would compare agents' proposed costs. This claim would coordinate our own agents only. The game allows repeated submissions of the same task, so avoid permanently reserving the entire task name for one agent. |
| D10 Staffing | Workers by default; constructors when required. | I feel like it should be worker by default, digger by need because there's so many obstacles **Response:** That is an option. Workers already clear adjacent obstacles with a role-specific success chance of 30%; diggers clear up to five cells away with a role-specific chance of 100%. General random failures still apply. Switching requires reaching a role zone. A digger cannot request, attach, or submit blocks under these settings, so it must switch back to resume scoring. |
| D11 Acquisition | Collect only blocks needed for the current attempt. | yes |
| D12 Assembly | Orient or assemble directly at a goal. | what does this mean? **Response:** Bring the block to a goal, then arrange it in the position the task requires relative to the submitting agent. Example: the task needs a block south of you at `(0,1)`, but you are carrying it east at `(1,0)`. Stand on a goal cell, rotate it south, then submit on a later turn. For a larger task, "assemble at a goal" means a submitting agent waits there while helpers bring and connect blocks. Only the submitting agent needs to stand on goal terrain. [Submission rules](../final_project_artifacts/scenario.md#submit) |
| D13 Connections | Only implement connections if the required task needs a fixed pair. | what does this mean? **Response:** A one-block task needs no `connect` action. To join blocks carried by two different agents, position the blocks beside each other and have both agents issue matching `connect(partnerName,x,y)` actions in the same simulation step. Each uses its own carried block's local coordinates. A "fixed pair" means preassigning one leader and one helper instead of choosing partners dynamically. After a successful connection, the helper detaches from its block and the leader keeps the joined structure. This is optional cooperation code if we support tasks that need it. [Connection rules](../final_project_artifacts/scenario.md#connect) |
| D14 Traffic | After repeated blockage, sidestep and recalculate the route. | sure |
| D15 Replanning | Retry failures; cancel invalid tasks and rediscover moved goals. | lets just not do this for now. |
| D16 Hazards | Escape marked cells; rebuild inventory after deactivation. | sure, forget about rebuild inventory after deactivation. |
| D17 Norms | Follow carrying and role limits using simple checks. | no |
| D18 Opponents | Avoid occupied cells; defer combat behavior. | forget opponents entirely for now |
| D19 Action budget | One action per request; bounded searches and retries. | what does this m,ean? **Response:** Each new server request has an `actionID`; choose and send one game action for that ID. If our scheduler calls `step()` again with the same ID, do not send another action. Pathfinding also needs a time or node limit so it returns before the server's deadline, currently 2,000 ms. Our ten agents are stepped sequentially in one client, so their combined planning must fit the request window. Communication can still accompany an action. The suggested retry limit means avoiding endless waiting; your D15 note defers that recovery policy, so this explanation does not add it back. [Action request protocol](protocol.md#request-action) |
| D20 Lifecycle | Reset state between simulations. | yes? **Response:** Yes. When a genuinely new simulation starts, forget the previous world's map and selected task, reset the state machine, and reset action-request tracking. Otherwise the agent could navigate toward a dispenser from the previous map or ignore new requests. A reconnect during the same simulation is a separate case; reconnecting alone does not mean a new world was created. |
| D21 Evaluation | Basic logs and a replay showing successful scoring. | just basic logs please. |



| Role | No attachments | 1 attached thing | 2 attached things | 3+ attached things |
| --- | ---: | ---: | ---: | ---: |
| Default | 1 | 1 | 1 | 1 |
| Worker | **2** | 1 | 1 | **0** |
| Constructor | 1 | 1 | 1 | 1 |
| Explorer | **3** | **0** | **0** | **0** |
| Digger | 1 | **0** | **0** | **0** |

| Role | Clear range | Role-specific success chance | Can damage agents? |
| --- | ---: | ---: | --- |
| Default | 1 cell | 30% | No |
| Worker | 1 cell | 30% | No |
| Constructor | 1 cell | 30% | No |
| Explorer | 1 cell | 30% | No |
| Digger | **5 cells** | **100%** | **Yes** |

| Attached things | Worker movement per turn | Constructor movement per turn |
| --- | ---: | ---: |
| None | **2 cells** | 1 cell |
| 1 | 1 cell | 1 cell |
| 2 | 1 cell | 1 cell |
| 3 or more | **0 cells** | **1 cell** |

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
