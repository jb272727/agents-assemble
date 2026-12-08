# Map-sync incoming-change audit (December 7, 2026)

**Historical audit of the incoming prototype.** The subsequent implementation
addresses the map/team prerequisites identified here. Current behavior, APIs,
remaining strategy scope, and validation are documented in
[Map teams and coordinate alignment](map-teams.md) and the
[accepted map-team policy](strategy-decisions.md#accepted-map-team-policy-december-7-2026).
Descriptions of missing behavior below refer to the original incoming changes.

Reviewed all three incoming commits from `way226`, relative to `6db0278`:
`46cfb60` (started map sync), `a1cda13` (agent pos sync), and `e079503`
(new file for map syncing). This is an audited integration of the useful
foundation, not a completed implementation of Dynamic Map Merging & Coordinate
Alignment.

## File scope

The incoming diff touches exactly seven files:

| File | Review and disposition |
| --- | --- |
| `javaagents/src/main/java/massim/javaagents/agents/MapSyncManager.java` | Retain the correct translation formulas; document their identity, timing, and alignment preconditions. Make the utility non-instantiable. |
| `javaagents/src/main/java/massim/javaagents/agents/MukkiAgent.java` | Exclude the unsafe position/survey experiment and incidental reformatting. Preserve the existing independent worker behavior. |
| `javaagents/src/main/java/massim/javaagents/agents/Observation.java` | Exclude unused survey scaffolding and its entity helper, which only served the removed experiment. `surveyResults` was never populated. Preserve the existing parser and local turtle additions. |
| `agent_error.log`, `agent_output.log`, `server_error.log`, `server_output.log` | Generated match output is outside the map-code change. Retain the pre-merge versions. These are not changes to server behavior. |

No incoming commit edits turtle controllers/tests, strategy documentation,
configuration profiles, the scheduler, the mail service, local-map storage,
dependencies, or simulation rules. There was no supplied file allowlist; the
runtime logs and role experiment were identified as scope problems from their
contents, rather than an assumed ban on a particular source file.

## Problems found in the incoming experiment

1. **Faction-wide private-coordinate broadcast.** Every worker sends
   `position(x,y,step)` through the faction mailbox, including to agents with
   unrelated map origins. The packet does not identify its map frame or
   simulation. Receiving it does not establish shared spatial knowledge or
   permission to coordinate. No subsequent code merges map contents or teams.
2. **Deployment-specific role change.** `Mukki9` is made an explorer instead of a
   worker, contrary to the existing worker strategy. The authoritative
   `conf/MukkiAgents/javaagentsconfig.json` names its ten workers `MG1` through
   `MG10`, so this experiment is inactive in that deployment while changing
   behavior in older local profiles. Role changes are not required by translation
   math and must be designed separately from this integration.
3. **Unverified identity.** The first non-self entity may be an opponent. Survey
   results are accepted without checking the surveyed kind, the visible entity's
   faction, or registered faction membership. Matching a server entity name with
   `endsWith(clientName)` is unreliable: configured client names are not server
   entity identities, and suffixes can collide. The initial `name` percept and
   an explicit, authenticated identity association are needed instead.
4. **Action/snapshot timing mismatch.** The relative target tile is saved before
   `survey` executes; server actions execute in randomized order. Another agent
   can move before the survey, so the returned identity need not belong to the
   entity originally seen on that tile. Pairing that identity with its earlier
   position broadcast does not prove the calculated offset. The result is not
   tied to a matching outstanding action's parameters either.
5. **Single-shot discovery and stale state.** The survey is marked attempted
   before success and never retried. Pending survey metadata may survive failed
   or unmatched results. Position history grows for the entire simulation, has
   no sender validation, and has no simulation identifier to reject delayed
   messages. Resetting local containers alone is insufficient for a future
   asynchronous protocol.
6. **Safety priority change.** The experimental survey branch runs ahead of the
   existing clear-event escape decision. This can spend an action surveying
   while the agent or its carried block needs to escape.
7. **No usable merging implementation.** Offsets are only recorded on one worker
   and logged. `MapSyncManager` is never called, map contents are never exchanged,
   membership is never joined transitively, and there is no team-scoped behavior
   messaging or coordinate conversion for commands. World dimensions and wrap
   handling are also absent. None of these capabilities should be reported as
   implemented by these commits.

The cumulative source diff otherwise preserves the scoring state machine,
movement reconciliation, navigation, and task selection. Removing the experiment
also removes its unused `Parameter` import, position record, history containers,
reset branches, and formatting churn.

## Accepted direction and remaining work

Each agent starts in its own private map frame and singleton map team. Sharing a
server faction or process is not evidence of alignment. Normal commands,
requests, location reports, staffing assumptions, and capability/position
assumptions must stay inside a verified map team. This applies to worker/turtle
cooperation as well as later multi-agent assembly.

Discovery is the cross-team exception needed to establish identity and a common
reference; it must not deliver ordinary work orders or interpret raw coordinates
as shared. A verified encounter should align the private frames, exchange explored
map contents, and join **all members of both map teams**, including members that
are not currently visible. Ambiguous anonymous sightings must be resolved before
joining. Agents retain local pose and attachment offsets; translating a map must
not silently shift an in-progress task or turtle target.

Before enabling this behavior, implement and validate:

- Identity verification and simultaneous observation evidence, without relying
  on a survey action identifying the entity from a previous snapshot.
- Frame IDs, simulation IDs, bounded message history, reciprocal offsets, and
  consistency checks when already connected teams meet again.
- Transitive map-team membership, typed coordinate conversion, and team-scoped
  message routing. Enforce membership both when sending and receiving; faction
  registration alone is insufficient.
- Map exchange with observation freshness and conflict rules. Cleared obstacles,
  moving goal zones, markers, entities, and carried blocks must not become stale
  permanent terrain; peers' own footprints are not free cells for another agent.
- Wrapping/dimension inference from verified evidence. Repeated generic
  dispensers or goals alone do not prove world dimensions.
- New-simulation teardown and worker/turtle integration, including bank requests,
  translated dispenser hints, and preserving emergency-action priority.

Until then, workers continue independent scoring without global position
broadcasts or experimental surveying. Optional turtle handoffs still have their
existing faction-mailbox boundary; map-team enforcement there is **not yet
implemented**. Their caller must establish alignment/identity before requesting
cooperation. No automatic worker bank collection or assistance is enabled.

## Validation

`scripts/test-strategy.ps1` includes numerical `MapSyncManagerTest` checks for
nonzero existing offsets, reciprocal transforms, confirmed movement, composing
three frames, landmark conversion, and round trips in all quadrants. The worker
suite checks worker adoption for all ten deployed `MG` names and the old `Mukki9`
name. Existing worker and turtle regressions must also pass after restoring the
local turtle work. These checks do not establish automatic discovery, map merging,
team membership, wrapping support, or competitive performance.
