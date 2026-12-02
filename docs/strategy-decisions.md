# MukkiAgent preliminary-test design decisions

Updated December 1, 2026. Scope: the preliminary test in 48 hours.

These are **simplified proposals**, not accepted decisions or implemented behavior. The target is to connect the team, complete a task on the supplied preliminary setup, and keep running through the match. Tournament optimization can follow the preliminary test.

The current [MukkiAgent](../javaagents/src/main/java/massim/javaagents/agents/MukkiAgent.java) only chooses random moves. Use the existing Java client and add one small scoring routine:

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
| Decision | Simple solution |
|---|---|
| D01 Coordination | Independent agents; share only role counts for norms. |
| D02 Behavior | One small Java state machine. |
| D03 Mapping | Separate local maps; align only a required cooperating pair. |
| D04 Movement | Move one cell; update position after confirmed success. |
| D05 Exploration | Different starting headings; prefer unvisited cells. |
| D06 Navigation | Basic BFS; check the agent’s and block’s next cells. |
| D07 Task complexity | One-block delivery first; add only the smallest necessary fallback shape. |
| D08 Task selection | Choose the supported task with the shortest known delivery route. |
| D09 Ownership | Keep the current task until completion or cancellation. |
| D10 Staffing | Workers by default; constructors when required. |
| D11 Acquisition | Collect only blocks needed for the current attempt. |
| D12 Assembly | Orient or assemble directly at a goal. |
| D13 Connections | Only implement connections if the required task needs a fixed pair. |
| D14 Traffic | After repeated blockage, sidestep and recalculate the route. |
| D15 Replanning | Retry failures; cancel invalid tasks and rediscover moved goals. |
| D16 Hazards | Escape marked cells; rebuild inventory after deactivation. |
| D17 Norms | Follow carrying and role limits using simple checks. |
| D18 Opponents | Avoid occupied cells; defer combat behavior. |
| D19 Action budget | One action per request; bounded searches and retries. |
| D20 Lifecycle | Reset state between simulations. |
| D21 Evaluation | Basic logs and a replay showing successful scoring. |