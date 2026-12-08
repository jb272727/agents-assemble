# Document MukkiAgents config source

> write somewhere, our MukkiAgents/ conf is the ground truth conf info for now.

<details><summary>2 previous messages</summary>

> I’ll find the repo’s guidance files and record that `MukkiAgents/` is the ground truth for configuration for now.
>
> <details><summary>Created a file</summary>
>
> - Wrote `./AGENTS.md` (+5 -0)
>
> </details>
</details>

Recorded in [AGENTS.md](/C:/Users/jpber/Documents/Games-Repo/Intelligent-Agents/AGENTS.md): `agents-assemble/javaagents/conf/MukkiAgents/` is the ground truth for configuration information for now.

> for agents-assemble/ what kind of patterns could be tasks? Give me some examples of patterns needed to be submitted for tasks. Also, we dont need to build the pattern that way from the get-go, right? Or if we attach blocks in a specific way can we unattach them - can we unattach them one at a time? - or are we forced to unattach all at once?

<details><summary>4 previous messages</summary>

> I’ll check the task rules and attachment actions in `agents-assemble/` to show concrete patterns and explain how blocks can be rearranged.
>
> <details><summary>Searched the web</summary>
>
> Searched the web for `MASSim 2022 detach disconnect submit task requirements attached blocks`
>
> Searched the web for `https://raw.githubusercontent.com/agentcontest/massim_2022/v1.1.1/docs/scenario.md`
>
> Searched the web for `https://raw.githubusercontent.com/agentcontest/massim_2022/v1.1.1/server/src/main/java/massim/game/environment/positionable/Attachable.java`
>
> </details>
>
> You can release individual connections. The key distinction is that `detach` releases an agent’s grip, while `disconnect` cuts a connection between blocks. I also found that the standard task generator starts with a block directly south of the submitting agent, so the examples should reflect that.
>
> <details><summary>Searched the web</summary>
>
> Searched the web for `'submit'`
>
> </details>
</details>

**Right—you can collect blocks first and rearrange them later. And you can release individual connections; you aren’t forced to drop everything.**

A task specifies **block types at coordinates relative to the submitting agent**. Here `A` is the agent at `(0,0)`, east is `+x`, and south is `+y`. Examples the bundled server’s standard generator can produce:

```text
One block    Two blocks    Three-block line    Three-block L

    A            A               A                  A
    b0           b0 b1           b0                 b0
                                 b1                 b1 b2
                                 b2
```

For that L, the requirements would be:

```text
req(0,1,b0)
req(0,2,b1)
req(1,2,b2)
```

The types matter: swapping `b0` and `b1` would fail. The standard generator starts at `(0,1)` and extends west, east, or south. These are examples; each offered task supplies its own requirements. [Server implementation](https://github.com/agentcontest/massim_2022/blob/v1.1.1/server/src/main/java/massim/game/GameState.java#L573-L593).

You only need the required arrangement **when you submit**: the blocks must have the correct types and offsets, be connected directly or indirectly to the submitting agent, and that agent must stand on a goal cell before the task expires. Assembly order doesn’t matter. [Submission checks](https://github.com/agentcontest/massim_2022/blob/v1.1.1/server/src/main/java/massim/game/GameState.java#L481-L505).

There are two different ways to release connections:

| Action | What it releases |
|---|---|
| `detach(direction)` | One direct connection between your agent and an adjacent thing. |
| `disconnect(x1,y1,x2,y2)` | One direct connection between two things in your attached structure, using coordinates relative to you. |

For example, suppose these connections exist:

```text
A — b0 — b1 — b2
    (1,0) (2,0) (3,0)
```

Starting from that chain, these are **alternative** actions:

| Action | Result |
|---|---|
| `disconnect(2,0,3,0)` | Releases only `b2`; you retain `b0—b1`. |
| `disconnect(1,0,2,0)` | Releases the intact `b1—b2` section; you retain `b0`. |
| `detach(e)` | Releases the whole intact block chain from your agent. |

**Each action cuts one connection.** Anything that loses its last connection to you stays on the ground. Cutting a link doesn’t destroy the blocks or their other connections. [Attachment implementation](https://github.com/agentcontest/massim_2022/blob/v1.1.1/server/src/main/java/massim/game/environment/positionable/Attachable.java).

Rearranging does require work: **connected assemblies are rigid**. `rotate(cw)` rotates the entire attached assembly by 90°; blocks don’t swivel individually at their joints. Turning a straight chain into an L requires disconnecting a section, repositioning it, and reconnecting. Connecting two blocks requires two agents holding the respective pieces and issuing matching `connect` actions in the same step. See our [action rules](/C:/Users/jpber/Documents/Games-Repo/Intelligent-Agents/agents-assemble/docs/scenario.md:224).

Our current agent implementation handles only one-block tasks; assembling these larger patterns would require additional coordination logic.

> do you think my prof will run confs with variable number of agents per team?

<details><summary>2 previous messages</summary>

> I’ll check the assignment notes and server configs for evidence of whether team sizes might vary.
>
> The supplied preliminary config uses 10 agents per team, matching `MukkiAgents/`. The platform supports different team sizes between simulations; I’m checking the project brief to see whether the professor says they’ll vary them.
</details>

**I’d plan around 10 agents for now, but keep the strategy able to handle other team sizes.** There’s no clear evidence in the supplied materials that your professor intends to vary them.

- Our authoritative [MukkiAgents config](/C:/Users/jpber/Documents/Games-Repo/Intelligent-Agents/agents-assemble/javaagents/conf/MukkiAgents/javaagentsconfig.json) launches **10 agents**.
- The professor’s supplied [preliminary server config](/C:/Users/jpber/Documents/Games-Repo/Intelligent-Agents/agents-assemble/final_project_artifacts/cse431prelim.json:30) also specifies **10 per team**.
- The [project brief](/C:/Users/jpber/Documents/Games-Repo/Intelligent-Agents/agents-assemble/final_project_artifacts/project3.pdf) says configuration changes will be announced in advance and precise tournament configs provided at least two weeks beforehand. It doesn’t specifically promise variable team sizes.

The platform supports different counts between simulations and exposes the current count through [`teamSize(n)`](/C:/Users/jpber/Documents/Games-Repo/Intelligent-Agents/agents-assemble/docs/eismassim.md:231).

My recommendation: **leave the connection count at 10 unless the tournament config changes**, and avoid assumptions like “agents 1–5 always build, agents 6–10 always collect.” Allocate jobs using the actual team size and available teammates. That gives us flexibility without needing a major redesign.

> so the 'digger' role can clear from many tiles away?

<details><summary>2 previous messages</summary>

> I’ll check the digger’s clear range and how the server applies it.
>
> <details><summary>Searched the web</summary>
>
> Searched the web for `https://raw.githubusercontent.com/agentcontest/massim_2022/v1.1.1/server/conf/sim/roles/standard.json`
>
> </details>
</details>

**Yes—under the standard role settings, a digger can clear a cell up to 5 tiles away**, measured by Manhattan distance: `|x| + |y| ≤ 5`. Its role-specific clear success chance is **100%**, though the server’s general random failure still applies. [Role settings](https://github.com/agentcontest/massim_2022/blob/v1.1.1/server/conf/sim/roles/standard.json).

For example, relative to the digger:

| Action | Distance | In range? |
|---|---:|---|
| `clear(5,0)` | 5 east | Yes |
| `clear(3,2)` | 3 east + 2 south | Yes |
| `clear(3,3)` | 6 total | No |

**Each action targets one cell.** It can remove obstacles or loose blocks there, or damage an agent occupying that cell. Agent damage decreases with distance. [Server implementation](https://github.com/agentcontest/massim_2022/blob/v1.1.1/server/src/main/java/massim/game/GameState.java#L521-L557).

Our current agents adopt **worker**, whose standard clear range is only **1 tile**. They’d need to adopt `digger` at a role zone to gain that longer range.

> so if a digger does the clear action on a block attached to an enemy agent, that block disappears and it needs to go get a new block?

<details><summary>2 previous messages</summary>

> I’ll check whether clearing treats carried blocks differently from loose blocks.
>
> <details><summary>Searched the web</summary>
>
> Searched the web for `https://raw.githubusercontent.com/agentcontest/massim_2022/v1.1.1/server/src/main/java/massim/game/GameState.java`
>
> </details>
</details>

**No—blocks attached to an agent are protected from ordinary `clear` actions**, including blocks connected indirectly through other blocks. Clearing an enemy’s carried block won’t destroy it. [Server code](https://github.com/agentcontest/massim_2022/blob/v1.1.1/server/src/main/java/massim/game/GameState.java#L559-L571).

A digger can instead:

1. **Target the enemy agent’s cell** to drain its energy.
2. Reduce its energy to **zero**, which deactivates it and releases its attachments.
3. **Clear the dropped blocks** once they’re no longer connected to any agent.

Deactivation leaves the blocks on the ground, so the enemy could recover the same blocks afterward. It needs replacements only if those blocks are subsequently destroyed or otherwise lost. [Deactivation code](https://github.com/agentcontest/massim_2022/blob/v1.1.1/server/src/main/java/massim/game/environment/positionable/Entity.java#L111-L131).

> is there any other way for a disruptor to work, stopping another agent in 1 turn, with no additional context or planning - just see->disrupt (stop from submitting via any means). I understand we can block 1-wide paths, but this requires observation of enemies and planning, so I think I dont care. Is there any other way to disrupt? what happens when you try to pick up a block attached to someone else, what happens when we sit at a dispenser and try to block all grabs or immediately clear all dispensed blocks or steal all dispensed blocks? If an enemy agent truly cant 'clear' blocks attached to my agent, is a turtle ant strategy viable, where a turtle ant agent builds a wall using the blocks at the dispenser and then uses this wall to create an inpenetrable barrier at the goal to block enemy agents from submitting?

<details><summary>4 previous messages</summary>

> I’ll check the rules for stealing blocks, camping dispensers, and blocking goal cells to see which disruptions can work in one action.
>
> <details><summary>Searched the web</summary>
>
> Searched the web for `https://raw.githubusercontent.com/agentcontest/massim_2022/v1.1.1/server/src/main/java/massim/game/GameState.java`
>
> Searched the web for `https://raw.githubusercontent.com/agentcontest/massim_2022/v1.1.1/server/src/main/java/massim/game/environment/positionable/Attachable.java`
>
> </details>
>
> Standing on the dispenser’s actual tile prevents new blocks from spawning there. Clearing or stealing fresh blocks is less reliable because you race the enemy’s `attach` action. Your protected-wall idea also has merit for small goals; I’m checking the size limits and how an opponent could break it.
>
> <details><summary>Searched the web</summary>
>
> Searched the web for `https://raw.githubusercontent.com/agentcontest/massim_2022/v1.1.1/server/src/main/java/massim/game/environment/zones/ZoneList.java`
>
> </details>
</details>

**There’s no reliable “see enemy → cancel its submission” action. But dispenser camping is simple, and your turtle barricade idea is mechanically viable.**

A digger’s hit causes energy damage; it doesn’t stun an agent that survives. In the supplied preliminary settings, an adjacent hit does **16 damage**, against **100 maximum energy**. A one-hit shutdown therefore requires an already weakened enemy. Actions execute in random order, so the enemy could submit before your hit resolves. [Damage settings](/C:/Users/jpber/Documents/Games-Repo/Intelligent-Agents/agents-assemble/final_project_artifacts/cse431prelim.json:37), [action processing](https://github.com/agentcontest/massim_2022/blob/v1.1.1/server/src/main/java/massim/game/Simulation.java#L94-L125).

For the [attachment and dispenser rules](/C:/Users/jpber/Documents/Games-Repo/Intelligent-Agents/agents-assemble/final_project_artifacts/scenario.md:231):

| Attempt | What happens |
|---|---|
| Attach a block already connected to an enemy | Fails with `failed_blocked`. |
| Attach directly to the enemy agent | Fails. You cannot grab it to immobilize it. |
| Stand **on the dispenser’s tile** | New requests fail while you occupy its spawning cell. Standing beside it leaves other sides available. |
| Clear a fresh, loose dispenser block | Destroys it if your clear executes before the enemy attaches it. |
| Attach that loose block first | You gain possession; enemy attachment then fails. |

Clearing or stealing fresh blocks is a **race**: if the enemy attaches first, the block becomes protected. [Server checks](https://github.com/agentcontest/massim_2022/blob/v1.1.1/server/src/main/java/massim/game/GameState.java#L420-L479).

**A particularly simple tactic is to attach one dispenser block and hold it in place on the dispenser.** It blocks further spawning, and its attachment protects it from theft and ordinary clearing. You don’t need to keep collecting every new block. This needs an attach-capable role such as worker or constructor; digger lacks `attach`. [Standard roles](https://github.com/agentcontest/massim_2022/blob/v1.1.1/server/conf/sim/roles/standard.json).

**Your turtle could occupy an entire small goal.** For example, a constructor carrying four blocks directly attached on its four sides:

```text
    B
  B T B
    B
```

`T` is your agent; every `B` remains attached to it. A radius-1 goal has exactly these five cells. Placing this formation over it would occupy every submission position, preventing opponents from entering that goal. A worker that stays a worker cannot damage the anchor or clear its protected blocks. [Goal geometry](https://github.com/agentcontest/massim_2022/blob/v1.1.1/server/src/main/java/massim/game/environment/zones/ZoneList.java#L11-L15), [block protection](https://github.com/agentcontest/massim_2022/blob/v1.1.1/server/src/main/java/massim/game/GameState.java#L559-L571).

The limits matter:

- **Use a constructor to transport it.** Workers become immobile with three or more attached things; constructors retain movement.
- **Structure size is bounded.** The supplied `attachLimit: 10` counts agents too: one anchor permits at most nine blocks in that connected structure. [Size check](https://github.com/agentcontest/massim_2022/blob/v1.1.1/server/src/main/java/massim/game/environment/Grid.java#L117-L126).
- **The anchor remains vulnerable.** Digger attacks check distance without a line-of-sight test, so your wall doesn’t shield its agent from ranged hits. Deactivation releases its attachments.
- **Other goals remain usable.** The preliminary config has four goal zones, with radii 1–3. Environmental clear events can also destroy protected blocks. [Supplied scenario settings](/C:/Users/jpber/Documents/Games-Repo/Intelligent-Agents/agents-assemble/final_project_artifacts/cse431prelim.json:50), [clear events](/C:/Users/jpber/Documents/Games-Repo/Intelligent-Agents/agents-assemble/final_project_artifacts/scenario.md:91).

I’d test **dispenser occupation or holding one block on its spawning tile** first for your preference. Both need little enemy tracking. The turtle offers stronger local denial after construction and placement, but it cannot interrupt an enemy that already has a valid submission ready on another goal cell.

> what is the shape of the area available to pick up blocks from a dispenser?

<details><summary>1 previous message</summary>

> I’ll check which cells allow an agent to request and attach a dispenser block.
</details>

**Four adjacent tiles, arranged in a plus shape around the dispenser:**

```text
    P
  P D P
    P
```

- `D`: dispenser tile, where the block spawns.
- `P`: a position from which an agent can request and attach the block.
- Diagonal positions cannot request or attach it.

All four positions access **the same central spawning cell**. An agent uses `request(direction toward D)`, then `attach(direction toward D)` on a later turn. [Rules](/C:/Users/jpber/Documents/Games-Repo/Intelligent-Agents/agents-assemble/final_project_artifacts/scenario.md:308).

For your blocking idea, **occupying `D` prevents spawning from all four approaches**. Occupying one `P` leaves the other three potential pickup positions available.

> can we stand on D, can we pick up from D? If we pick up, can we move the block? Or do we have to reorient ourselves and then reattach the block?

<details><summary>2 previous messages</summary>

> I’ll check whether an agent can occupy the dispenser tile and how an attached block moves away from it.
>
> <details><summary>Searched the web</summary>
>
> Searched the web for `https://raw.githubusercontent.com/agentcontest/massim_2022/v1.1.1/server/src/main/java/massim/game/environment/Grid.java`
>
> </details>
</details>

**Yes, you can stand on `D` when its tile is empty. But you collect its blocks while standing beside it.**

- **Standing on `D`:** your agent occupies the spawning cell, preventing a block from spawning there.
- **Picking up:** stand north, south, east, or west of `D`, then `request` and `attach` toward it on separate turns. The block remains in its own adjacent cell. [Pickup rules](/C:/Users/jpber/Documents/Games-Repo/Intelligent-Agents/agents-assemble/final_project_artifacts/scenario.md:308).
- **Moving afterward:** the attached block moves with you, preserving its position relative to you. **You don’t need to detach or reattach it.** Both destination cells must be clear, and your role must permit carrying. [Movement implementation](https://github.com/agentcontest/massim_2022/blob/v1.1.1/server/src/main/java/massim/game/environment/Grid.java#L138-L143).

For example, starting immediately west of the dispenser:

```text
request(e) → block appears on D
attach(e)  → block is attached east of you
move(w)    → you AND the block move west; D becomes empty
```

You can also move sideways while carrying it. Use `rotate(cw)` or `rotate(ccw)` when you want to change which side of your agent the block occupies; the attachment stays intact.

> can any agent rotate with any number of blocks attached to it?

<details><summary>2 previous messages</summary>

> I’ll check whether rotation has a block limit or depends on the agent’s role.
>
> <details><summary>Searched the web</summary>
>
> Searched the web for `https://raw.githubusercontent.com/agentcontest/massim_2022/v1.1.1/server/src/main/java/massim/game/environment/Grid.java`
>
> </details>
</details>

**Yes—all standard roles can rotate their attached blocks, with no separate block-count limit for rotation.** Even a worker immobilized by carrying three or more blocks can still rotate. [Role settings](/C:/Users/jpber/Documents/Games-Repo/Intelligent-Agents/agents-assemble/server/conf/sim/roles/standard.json).

The conditions are:

- **The whole connected assembly rotates together**, 90° clockwise or counterclockwise, in one action.
- Every rotated destination must be clear of objects outside that assembly.
- **No other agent can be connected to the assembly**, directly or through blocks.
- The assembly must fit the server’s attachment limit. In the supplied preliminary config, that’s **10 things total: one agent plus at most nine blocks**.

The attachments remain intact throughout the rotation. [Server implementation](https://github.com/agentcontest/massim_2022/blob/v1.1.1/server/src/main/java/massim/game/environment/Grid.java#L148-L168).

> We found a bug earlier, than any agent can actually move 1 tile still even while "immobilized", is this bug still true?

<details><summary>1 previous message</summary>

> I’ll check whether the movement handler still lets an agent move one tile when its configured speed is zero.
</details>

**Yes—the bug is still present in all three local server JARs**, including `server-2022-1.1-local-fixed.jar`. I rechecked their bytecode: the server attempts the first movement step **before checking whether the speed limit has been reached**.

Consequently, an active agent with configured speed `0` can still move **one tile per move action**, provided its whole attached structure has a clear path. That includes heavily loaded workers and loaded explorers.

**My earlier statements about actual immobilization—and needing a constructor to transport the turtle formation—were incorrect for these binaries.** A loaded worker can transport it one tile at a time. This caveat was already recorded in our [strategy notes](/C:/Users/jpber/Documents/Games-Repo/Intelligent-Agents/agents-assemble/docs/strategy-decisions.md:41).

I haven’t verified whether the professor’s live server has the same bug or a fix.

> Okay whats the best way to add "subagent" kind of code for this codebase? Once you figure that out, I want you to code the TurtleAnt role, this role will go to the first dispenser it finds/hears about and then will turtle it. I think the fastest way to turtle will be to go to one of the P tiles, then request and pickup, then rotate 90, then request and pickup, and so on.  until it has a block on each of its 4 sides, then it will move once onto the D tile. then sit there. TurtleAnt can recieve requests from friendly agents to move, and also recieve OK follow up messages after requests to move for friendlies to say they're done grabbing a block. Then, create a TurtleAntic role which is exactly the same except it leaves a hole in its armor, in other words it only covers 3 of its directions before moving onto the D tile. This way, moderately smart agents will discover that the dispenser is blocked off, but not in one direction and continuously try to navigate to that one direction (that one P tile) thats not blocked off, except the TurtleAntic agent will simply rotate whenever an enemy agent gets close enough to the exposed P tiles such that on the next turn the enemy agent cannot be in a P tile.

<details><summary>10 previous messages</summary>

> I’ll inspect the agent structure and messaging support, then add TurtleAnt and TurtleAntic as selectable behaviors. I’ll also check the pickup-and-rotation sequence and define how friendly agents request access to the dispenser.
>
> How should the current 10-agent MukkiAgents team use these behaviors? I’ll make both selectable and keep the current lineup while implementing them.
> - Keep 10 workers; add selectable behaviors
> - Use 8 workers + 1 TurtleAnt + 1 TurtleAntic
> - Use 9 workers + 1 TurtleAnt
>
> **How should the current 10-agent MukkiAgents team use these behaviors? I’ll make both selectable and keep the current lineup while implementing them.**
>
> Keep 10 workers; add selectable behaviors
>
> I’ll keep the current lineup at 10 workers and register both turtles as selectable agent classes, sharing one turtle state machine and the existing mailbox. They’ll adopt the server’s `worker` role.
>
> TurtleAntic can choose the safest legal opening, but it can’t guarantee exclusion when an enemy is already in the gap or can reach every available opening in one turn. I’ll make that case explicit in the behavior and tests.
>
> <details><summary>Created 4 files, edited 5 files</summary>
>
> - Wrote `./agents-assemble/javaagents/src/main/java/massim/javaagents/MailService.java` (+6 -1)
> - Wrote `./agents-assemble/javaagents/src/main/java/massim/javaagents/agents/Agent.java` (+4 -0)
> - Wrote `./agents-assemble/javaagents/src/main/java/massim/javaagents/agents/LocalMap.java` (+58 -18)
> - Wrote `./agents-assemble/javaagents/src/main/java/massim/javaagents/agents/Observation.java` (+16 -2)
> - Wrote `./agents-assemble/javaagents/src/main/java/massim/javaagents/Scheduler.java` (+8 -0)
> - Wrote `./agents-assemble/javaagents/src/main/java/massim/javaagents/agents/TurtleAnt.java` (+336 -0)
> - Wrote `./agents-assemble/javaagents/src/main/java/massim/javaagents/agents/TurtleAntic.java` (+10 -0)
> - Wrote `./agents-assemble/javaagents/src/main/java/massim/javaagents/agents/TurtleAnticGuard.java` (+74 -0)
> - Wrote `./agents-assemble/javaagents/src/main/java/massim/javaagents/agents/TurtleMessages.java` (+27 -0)
>
> </details>
>
> The shared turtle controller and multi-block navigation are in place. Friendly access will use a request token: the turtle clears the dispenser and all four pickup cells, sends `turtleReady(token)`, then returns after a matching `turtleOK(token)`.
>
> I chose `constructor` for the turtles so loaded movement works even if the server’s zero-speed bug is fixed. Dispenser hints will require coordinates in the receiving turtle’s map frame; the current private maps don’t provide automatic coordinate alignment.
>
> <details><summary>Created a file, edited 4 files</summary>
>
> - Wrote `./agents-assemble/javaagents/src/main/java/massim/javaagents/agents/LocalMap.java` (+14 -0)
> - Wrote `./agents-assemble/javaagents/src/main/java/massim/javaagents/agents/TurtleAnt.java` (+4 -1)
> - Wrote `./agents-assemble/javaagents/src/test/java/massim/javaagents/agents/TurtleAgentTest.java` (+310 -0)
> - Wrote `./agents-assemble/scripts/test-strategy.ps1` (+2 -2)
> - Wrote `./agents-assemble/javaagents/src/test/java/massim/javaagents/agents/TurtleAgentTest.java` (+1 -0)
> - Wrote `./agents-assemble/javaagents/src/test/java/massim/javaagents/agents/TurtleAgentTest.java` (+1 -1)
> - Wrote `./agents-assemble/javaagents/src/test/java/massim/javaagents/agents/TurtleAgentTest.java` (+1 -0)
>
> </details>
>
> Both turtles are forming their armor and camping successfully against the bundled server engine. The checks also cover failed actions and friendly access, including a real block request and pickup while the turtle waits aside.
>
> I’m working through obstacle preparation now, then I’ll verify the decoy’s gap rotation, simulation resets, and the behavior documentation.
>
> <details><summary>Created a file, edited 5 files</summary>
>
> - Wrote `./agents-assemble/javaagents/src/main/java/massim/javaagents/agents/Observation.java` (+1 -0)
> - Wrote `./agents-assemble/javaagents/src/test/java/massim/javaagents/agents/TurtleAgentTest.java` (+1 -2)
> - Wrote `./agents-assemble/javaagents/src/main/java/massim/javaagents/agents/TurtleAnt.java` (+3 -1)
> - Wrote `./agents-assemble/javaagents/src/test/java/massim/javaagents/agents/TurtleAgentTest.java` (+14 -3)
> - Wrote `./agents-assemble/README.md` (+3 -0)
> - Wrote `./agents-assemble/docs/development.md` (+8 -1)
> - Wrote `./agents-assemble/docs/turtle-behaviors.md` (+120 -0)
> - Wrote `./agents-assemble/javaagents/src/test/java/massim/javaagents/agents/TurtleAgentTest.java` (+11 -0)
>
> </details>
>
> The server-engine checks now pass for obstacle clearing, rebuilding armor after deactivation, dispenser hints, and TurtleAntic’s response to approaching enemies. The formation checks also confirm the requested sequence: four blocks with three rotations, or three blocks with two rotations, followed by a move onto the dispenser.
>
> I’m running the full regression script and reviewing the changes. The `MukkiAgents/` lineup remains unchanged.
</details>

Implemented as selectable `Agent` classes using the existing scheduler and mailbox, with one shared turtle controller.

- **TurtleAnt:** targets the first known dispenser, collects four blocks using your rotate-and-pickup sequence, moves onto `D`, then waits.
- **TurtleAntic:** collects three blocks and reactively rotates the opening away from approaching enemies.
- Both yield for friendly requests, acknowledge when the area is clear, and return after a matching OK. Queued requests and timeouts are supported.

They adopt **constructor** so loaded movement works independently of the server bug. Your **10-worker MukkiAgents configuration is unchanged**.

The full build and regression script passed, including checks against the actual bundled server engine.

[Usage and messaging documentation](/C:/Users/jpber/Documents/Games-Repo/Intelligent-Agents/agents-assemble/docs/turtle-behaviors.md) covers selection and dispenser hints. Hints require aligned coordinates; TurtleAntic’s exclusion remains best effort under random action ordering and fast enemies.

> the turtles actually do not need to move out of the way when requested. Remove that old code. Instead, friendly agents should request a tile position to be released, this tile coordinate should be the coordinate at which the turtle agent is holding a block. Since turtles make up their shell from the dispenser it blocks, those blocks can be given to the requesting friendly agent rather than agent moving 2+ tiles out of the way for the other agent to grab a new one itself. We should prepare a 'rebuild' series of moves for a turtle agent to take to re-request and re-attach a new block where it let one go for its friendly agent. Communication via the good to go OK messages we planned for before are now also not needed anymore as the turtle agent can just observe when its dropped block gets moved away, then do the rebuilding sequence once thats true. This only works actually if only one type of block comes from one type of dispenser, but if all dispensers can dispense any type of block we should go with the old move-out-the-way! communication code.

<details><summary>6 previous messages</summary>

> I’ll verify whether each dispenser has a fixed block type, then replace the move-and-OK protocol with shell-block handoffs and rebuilding once the released block moves away.
>
> <details><summary>Searched the web</summary>
>
> Searched the web for `https://raw.githubusercontent.com/agentcontest/massim_2022/v1.1.1/server/src/main/java/massim/game/environment/positionable/Dispenser.java`
>
> </details>
>
> Each dispenser has one fixed block type, and every request produces that type. That makes your handoff approach valid here, so I’ll remove the old retreat and OK-message code.
>
> The turtle will detach the requested shell block, wait until it leaves that tile, then rebuild. In clear space, rebuilding needs four actions: step to the opposite pickup tile, request, attach, and step back onto the dispenser.
>
> <details><summary>Created a file, edited 3 files</summary>
>
> - Wrote `./agents-assemble/javaagents/src/main/java/massim/javaagents/agents/TurtleAnt.java` (+111 -63)
> - Wrote `./agents-assemble/javaagents/src/main/java/massim/javaagents/agents/TurtleMessages.java` (+7 -9)
> - Wrote `./agents-assemble/javaagents/src/main/java/massim/javaagents/agents/TurtleRebuildPlan.java` (+55 -0)
> - Wrote `./agents-assemble/javaagents/src/test/java/massim/javaagents/agents/TurtleAgentTest.java` (+117 -42)
>
> </details>
>
> The handoff and rebuild checks are passing against the bundled server. Both turtles stay on `D` while releasing a block and waiting for collection. A friendly attaching it in place doesn’t trigger rebuilding; the block must leave that tile first.
>
> The tests also cover rebuilding from different sides, using another refill position when one is blocked, failed actions, and queued requests.
>
> <details><summary>Edited 5 files</summary>
>
> - Wrote `./agents-assemble/README.md` (+1 -1)
> - Wrote `./agents-assemble/docs/development.md` (+1 -1)
> - Wrote `./agents-assemble/docs/turtle-behaviors.md` (+71 -26)
> - Wrote `./agents-assemble/javaagents/src/main/java/massim/javaagents/agents/TurtleRebuildPlan.java` (+2 -2)
> - Wrote `./agents-assemble/javaagents/src/test/java/massim/javaagents/agents/TurtleAgentTest.java` (+25 -3)
>
> </details>
</details>

Confirmed: **each dispenser produces one fixed block type**, so donating shell blocks works. [Server definition](https://github.com/agentcontest/massim_2022/blob/v1.1.1/server/src/main/java/massim/game/environment/positionable/Dispenser.java).

Updated both turtles:

- Removed the retreat, OK-message, and timeout code.
- Friendlies call `requestBlock(token, dx, dy)` using coordinates relative to the turtle.
- The turtle detaches that block while staying on `D`.
- It waits until the block actually leaves its tile, then automatically rebuilds.
- TurtleAntic restores its original opening.

In clear space, an east-side donation rebuilds with `move(w) → request(e) → attach(e) → move(e)`.

Clean build and all regression checks passed, including real server-engine handoffs and blocked refill alternatives.

[Updated protocol documentation](/C:/Users/jpber/Documents/Games-Repo/Intelligent-Agents/agents-assemble/docs/turtle-behaviors.md:62).

> So other agents would likely test if D + one P is unblocked in order to think the dispenser is usuable, correct? If thats the case, TurtleAntic should probably create a 4-block U-shape with itself at the  bottom of the U instead of a 3 block T shape with itself at the cross of the T (current)

<details><summary>4 previous messages</summary>

> I’ll check how our agents decide whether a dispenser is usable, and whether the U-shape needs block-to-block connections. That will show whether it works as a stronger decoy and what support the code would need.
>
> I’m interpreting the U as `P / B D B / B T B`, with D empty and the turtle below it. The two upper blocks need block-to-block connections, which require a second agent’s matching connect action. How should I handle assembly?
> - Implement U using a temporary worker helper
> - Keep solo TurtleAntic; document the U design
>
> <details><summary>Searched the web</summary>
>
> Searched the web for `https://raw.githubusercontent.com/agentcontest/massim_2022/v1.1.1/docs/scenario.md`
>
> </details>
>
> Checking `D` plus a reachable `P` is a reasonable heuristic, though opponents may use different checks. Our current worker selector checks pickup positions without explicitly requiring `D` to be empty.
>
> The U passes a server-engine check: `D` and the north `P` start free, and one quarter-turn can put a block onto `D` even with an enemy already on that `P`. The cost is helper assembly: the two upper blocks are diagonal to the turtle and need block-to-block connections. Replacing those tips would need a helper again.
>
> A simpler solo option is to keep three directly attached blocks, sit beside `D`, and face the opening toward it. That also leaves `D` apparently usable until the turtle rotates a block onto it.
</details>

**Yes—a free `D` plus a reachable `P` is a reasonable usability check, and your U is better bait for agents using it.** Opponents may use different checks.

The arrangement would be:

```text
    P
  B D B
  B T B
```

Here `D` is empty, `P` is the open pickup position, and `T` is the turtle. I verified with the bundled server that **one quarter-turn can put a block onto `D`**, even when an enemy already occupies `P`. Action ordering still determines whether its request happens first.

The implementation catch is that the upper blocks are diagonal to `T`. **A single agent cannot build that connected shape using `attach` and `rotate` alone:** a helper must participate in matching `connect` actions. Replacing donated upper blocks would also require helper connections. [Connection rules](https://github.com/agentcontest/massim_2022/blob/v1.1.1/docs/scenario.md#connect).

There’s also a simpler solo variant: keep three directly attached blocks, **stand beside `D` with the opening facing it**, then rotate a block onto `D` when an enemy approaches.

Before replacing the current behavior, the remaining choice is **helper-built U or solo turtle beside `D`**.
