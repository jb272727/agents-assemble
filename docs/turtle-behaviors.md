# Turtle dispenser behaviors

The client supports four strategy classes: the existing scoring `MukkiAgent`,
`TurtleAnt`, `TurtleAntic`, and `TurtleAntic2`. They are selected by `class` in
`javaagentsconfig.json` and registered in `Scheduler.setEnvironment()`.
These are Java behaviors, separate from the simulation's server-defined roles.

The [accepted turtle policy](strategy-decisions.md#accepted-turtle-policy-december-7-2026)
records TurtleAntic-style allocations, staffing bands, traffic-based target
selection, friendly banking, dynamic promotion with nearby map-aligned support,
ten-turn engagement retention, and counterattack/assistance policy. Automatic
strategy allocation and combat/help messages remain planned work. Verified
[map-team discovery, alignment, and sharing](map-teams.md) now support workers
and all turtle variants. The sections below describe current implemented behavior.

`javaagents/conf/MukkiAgents/` remains the configuration reference. Its ten
`MukkiAgent` workers are unchanged. To opt in later, select `TurtleAnt`,
`TurtleAntic`, or `TurtleAntic2` for the desired agent block. When splitting blocks for a mixed
team, keep their index ranges disjoint and their total count at the server's
required team size; preserve the existing team, prefixes, and EIS credentials.

## Code structure

Use the existing `Agent`/`Scheduler`/`MailService` boundary for new strategies.
Each physical agent gets its own behavior instance, map, inventory, and action
tracking. `TurtleAntic` and `TurtleAntic2` extend the shared turtle controller with
an armor size of three; `TurtleAnticGuard` supplies their reactive gap policy.
`TurtleAntic2` adds movement through the controller's guard hook. This avoids copying
the collection, movement, messaging, and lifecycle code for each variant.
`TurtleRebuildPlan` selects a refill position and orientation after a block handoff,
including a return to the original shell orientation.
For another turtle variant, reuse this controller and change the relevant policy.

`LocalMap` now supports a set of owned block offsets for movement and rotations.
The existing single-block methods still serve `MukkiAgent`. Ownership is recorded
only after successful attachment and checked against current percepts. Visible
`attached(x,y)` percepts alone do not establish ownership.

## Formation and guarding

All turtles adopt `constructor`, which supports the needed building actions and
one-cell loaded movement. This keeps the behavior independent of the supplied
server's zero-speed movement bug. They remember the first visible dispenser
(nearest first if several appear in the same snapshot), or the first trusted,
aligned dispenser hint, and keep that target. A dispenser explored by a verified
map teammate is also available through the merged map.

The turtle chooses an adjacent pickup cell, clears accessible obstructions needed
for the formation, then repeats request, confirmed attachment, and quarter-turn
rotation to free the dispenser-facing side. It takes four blocks for TurtleAnt
or three for TurtleAntic. After the last attachment it moves onto the dispenser,
keeping every attachment intact. In clear space this needs three rotations for
TurtleAnt and two for TurtleAntic. Each action is reconciled with its server
result before the next state change; failed actions do not advance the inventory
or pose. New simulations reset state; deactivation releases the recorded armor,
which the turtle subsequently rebuilds at its remembered dispenser.

TurtleAnt then waits. TurtleAntic leaves one adjacent cell open and considers
clockwise/counterclockwise rotations when an enemy could reach that opening on
its next movement action. It uses the highest advertised role speed as a
conservative bound, accounts for observed obstacles and occupants, and prefers
an opening unreachable within that bound. Otherwise it chooses the legal opening
with the greatest clearance. Friendly entities do not trigger this response.

This is best-effort denial. Random action ordering, action failures, an enemy
already in the gap, multiple enemies, or an enemy fast enough to reach every
opening can defeat it. The turtle does not rotate blocks into occupied cells.
The agent on the dispenser still blocks new requests even while a P cell is open.
Environmental clear events can destroy armor; Carry/Adopt norms are not managed
by these behaviors, consistent with the current scoring agent's deferred policy.

## Solo baiting with TurtleAntic2

`TurtleAntic2` is the preferred solo decoy variant for now. It retains three blocks
directly attached to the turtle, with no helper or block-to-block connections.
When camped on D, an incoming enemy triggers the same reactive rotation as
`TurtleAntic`. Otherwise it considers a one-cell step **opposite its opening**,
permitted only after establishing that both departure and return are safe.
This puts the opening toward D and leaves D empty, rather than replacing the
turtle with a trailing block. For example, with an east opening:

```text
On D                 After move(w)
    B                    B
  B T .                B T D
    B                    B
```

Once a departure passes the complete round-trip check, the next action is an
immediate one-cell return to D. Where that safety can be established, it
alternates off/on moves, exposing the dispenser for one snapshot per cycle.
Rotation takes priority when an enemy threatens the opening while on D.

Before departing, it checks that the whole outgoing footprint fits and that no
visible agent can reach any newly occupied outgoing cell in one movement action,
or any vacated cell needed for the return in **two** movement actions. A cell
outside current vision is a possible intruder origin too: if it is within reach
of any required cell, departure is refused even when no agents are visible. Two actions
cover an opponent moving after departure and before the following return, due
to randomized action order. The check includes D and all returning block cells,
uses the highest advertised role speed, and includes friendly agents. Unowned
blocks also count as possible moving intruders because they may be carried.
Only observed obstacles block the reachability search; unknown terrain and
temporary occupants do not establish safety. The decision to remain on D is
made before stepping away whenever any part of this check is uncertain.

With the standard constructor vision of five and an advertised maximum enemy
speed of three, an open area cannot establish this two-action return reserve.
The turtle therefore remains on D and guards it. A sufficiently observed
obstacle boundary can rule out unseen intruders; greater vision or lower
advertised speeds can also permit baiting. An empty current view alone is
insufficient.

Before returning, the footprint and one-action intrusion bound are checked
again. A failed departure or return preserves the actual pose and is retried
only if the new snapshot permits it. If the return is unsafe, the turtle waits
or attempts a legal reactive rotation; it never delegates that return to the
ordinary route planner. Handoffs and rebuilding suppress bait movement, and
hazard escape retains priority. Handoff requests while off D receive `not_ready`;
the requester can retry at D with a fresh token.

The departure decision covers visible intruders and reachable unseen origins
under the movement bound. Action failures that extend the time away, map wrapping
beyond the local view, and environmental changes can still defeat the prediction.
The ordinary `TurtleAntic` remains available for stationary guarding with reactive
rotations.

## Digger attacks between rotations

The bundled engine allows adopting `digger` in a role zone while retaining the
shell. Digger can still rotate, detach, and clear; its clear range is five cells
with role-specific success chance 1.0. Clearing an enemy spends the turtle's own
energy. One action is allowed per turn, so a necessary defensive rotation or
return must take precedence over any optional attack.

There are two costs. First, loaded diggers have configured speed zero. The
bundled server still allows one movement step because of its known zero-speed
bug, confirmed by the regression suite, but bait movement would depend on that
bug. Second, diggers cannot request or attach replacements. They must adopt
constructor again at a role zone to rebuild after a donation, armor loss, or
deactivation. Adoption cannot be done remotely at an arbitrary dispenser.

Thus a stationary armored digger is mechanically viable after constructor
assembly and a visit to a role zone. For the moving solo decoy, keep constructor
for now. Automated digger adoption and attack targeting are not implemented.

## Friendly shell-block handoffs

Each dispenser has one fixed block type. The server stores that type on the
[dispenser](https://github.com/agentcontest/massim_2022/blob/v1.1.1/server/src/main/java/massim/game/environment/positionable/Dispenser.java)
and creates every requested block using `dispenser.getBlockType()`. Multiple
dispensers can share a type. Thus the turtle's shell blocks have the same type a
friendly would obtain from its dispenser, and can be donated directly.

The protocol uses the existing local mailbox between agents in the same running
client. A verified map teammate requests one currently held block by its tile
**relative to the receiving turtle**, with a unique request token:

```java
// Ask for the block east of an aligned turtle. No completion message is needed.
if (isTeammate("MG10")) {
    sendMessage(TurtleMessages.requestBlock("pickup-17", 1, 0), "MG10", getName());
}
```

The permitted coordinates are `(0,-1)`, `(1,0)`, `(0,1)`, and `(-1,0)`.
These identify physical tiles, not block identities. If a requester sees a turtle
at `(tx,ty)` and its desired block at `(bx,by)`, send `(bx-tx, by-ty)`. The payload
stays turtle-relative, and the sender must belong to the turtle's verified map
team. Faction registration alone does not authorize the request. A TurtleAntic
opening is not an available shell block, including for TurtleAntic2.

The turtle detaches exactly that block while remaining on D. It confirms success
from its next percept and sends a status update. The friendly attaches the loose
block and moves it away. The turtle watches the released tile and waits while a
block remains there, including when the friendly has attached it without moving.
It neither rotates nor reclaims the donation during that wait. There is no
collection timeout. Once the tile is visibly clear, rebuilding begins.

| Message/status | Meaning |
| --- | --- |
| `turtleRelease(token,x,y)` | Request one held shell block at the turtle-relative tile. |
| `turtleBlockStatus(token,queued,x,y,type)` | Request accepted; earlier handoffs are served first. |
| `turtleBlockStatus(token,released,x,y,type)` | The detach succeeded; the block can be collected. |
| `turtleBlockStatus(token,rebuilt,x,y,type)` | The turtle has replenished its armor and returned to D. |
| Status `invalid_tile` / `unavailable` | The coordinates are not cardinal-adjacent, or that tile has no owned shell block. |
| Status `not_ready` | The turtle is building, travelling, or otherwise not camped and ready to accept this request. |
| Status `invalid_token` | This sender reused a token with different coordinates. |
| Status `cancelled` | Deactivation or additional armor loss interrupted the handoff. |

Status updates are informational; the requester sends no acknowledgement or
completion message. Requests are deduplicated by sender and token. Replaying a
completed token returns its recorded status instead of donating another block.
Use a fresh token for a new request or a retry after rejection. New requests for
other held sides can queue while the current donation awaits collection; the
turtle rebuilds between handoffs. It suppresses decoy rotations during a handoff.
Hazard escape still takes priority, and deactivation cancels pending donations.

The existing workers do not automatically request shell blocks; their strategy
and the ten-worker lineup remain unchanged. A cooperating behavior uses the
request above and checks its own attachment/movement results.

## Rebuilding after a handoff

In clear space, donating the east block gives this refill sequence after the
friendly moves it away:

```text
move(w)     # Step to the opposite P cell; the missing east side leaves D empty.
request(e)  # Produce a replacement on D.
attach(e)   # Attach the replacement.
move(e)     # Return to D, carrying the replacement into the east shell tile.
```

The other directions use the corresponding rotated sequence. Both turtle types
restore their pre-handoff shell, including TurtleAntic's original opening.
`TurtleRebuildPlan` checks the outgoing and returning footprints. When the direct
refill pose is blocked, it considers other orientations and pickup cells, with
quarter-turn rotations as needed. Every move, rotation, request, and attachment
advances only after a confirmed server result. If space is temporarily blocked,
the turtle waits or clears accessible obstacles and retries.

## Hearing about a dispenser

An aligned agent can send `TurtleMessages.dispenserHint(location, type)` to a
turtle. Build `location` with `mapLocation(point)`, where `point` is in the
**sender's private frame**:

```java
mapLocation(dispenserPoint).ifPresent(location ->
        sendMessage(TurtleMessages.dispenserHint(location, "b0"), "MG10", getName()));
```

The location carries its simulation ID, source frame, and observation step.
The receiving turtle checks membership and simulation lifetime, translates the
point into its private frame, and can follow known frontier cells until the
dispenser is visible. Legacy unframed coordinate hints are ignored. Normal
mailbox traffic cannot cross map-team boundaries. Queued mail is checked again
before use; losing alignment/session membership cancels pending handoffs.

## Validation

Run `scripts/test-strategy.ps1` on Windows. The turtle regression suite uses the
supplied server engine and the real EIS action/percept translation in-process;
it opens no sockets and adds no agent dependencies. It covers both formations,
failed actions, physical block handoffs from every held side, collection without
completion messages, waiting beyond 60 steps, queued and duplicate requests,
fixed dispenser types, four-action refills and blocked refill alternatives,
aligned remote hints, simulation reset, obstacle preparation, deactivation
recovery, protected armor, reactive gap rotations, safe bait movement in all four
orientations, two-action return bounds, friendly/carried-block intrusion,
refusing departures with insufficient visibility, departures protected by an
observed obstacle boundary, failed bait actions, and loaded digger adoption,
movement, rotation, and attacks. Admitted open-area bait tests use a constructor
vision of seven; the standard five-cell view is separately checked to remain on D.

On Ubuntu, build from the repository root and run:

```sh
sh ./mvnw package
java -cp 'javaagents/target/test-classes:javaagents/target/javaagents-2022-1.1-jar-with-dependencies.jar:server/server-2022-1.1-jar-with-dependencies.jar' massim.javaagents.agents.TurtleAgentTest
```

These are controlled engine checks, not a competitive performance benchmark or
verification of the professor's live server.
