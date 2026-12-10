# Final-match readiness — December 8, 2026

Prof. Heflin's December 7 email changes the preparation requirements beyond the
ten-agent preliminary profile. The [complete pasted email](#complete-pasted-email)
is preserved below, including its copied header and presentation markup. The
referenced `team-mukki.json` attachment was checked in the original email on
December 8: the server team is `MG`, its username prefix is `agent`, and its
password is `foster`. The authoritative profile now matches that entry; live
authentication still needs verification from the competition network.

`javaagents/conf/MukkiAgents/` remains the authoritative local configuration.
The email supplies announced bounds, not a complete server configuration and
not evidence that the current turtle settings work throughout those bounds.

## Announced match conditions

| Item | Email announcement | Consequence |
| --- | --- | --- |
| Team identity and password | Same short team name as the preliminary test; password becomes the first word of the Guacamole password. | Verified against `team-mukki.json`: team `MG`, usernames `agentMG1` onward, password `foster`. The authoritative profile is updated; verify live authentication before the match. |
| Agents per team | 10–40; announced at match start; MASSim supports automatic discovery with `count: -1`. | Support a variable roster through both the connection layer and Java scheduler. |
| Map dimensions | 50×50 through 100×100. | Check exploration, alignment, routing and planning time on larger maps. Agent count alone does not reveal exact dimensions. |
| Match length | 400–800 steps; larger maps receive more agents and steps. | Read the actual match horizon and avoid promotions or deliveries that cannot pay back before it ends. |
| Task sizes | Minimum 1 or 2; maximum 3 or 4. | A match may have no solo tasks. Assembly must be productive without relying on one-block scoring. |
| Block types | 2–4. | Track observed types and current task demand without assuming exactly three types. |
| Dynamic-event probability | 5%–20%. | Test hazard escape, interrupted assembly, bank availability and deactivation recovery under the announced event rates. |
| Dispenser count | Not specified. | The preliminary 8–12-per-type range is not confirmed for the final. Do not infer it from team size, map size or the number of block types. |

## What we should read live

The client-side match profile keeps server-provided facts, announced
bounds, observations and unknown values distinct. Reset it between simulations.
It supports turtle decisions without inventing hidden server settings.

| Value | Available evidence in the supplied client/protocol | How to use it |
| --- | --- | --- |
| Connection capacity across scheduled simulations | The status response exposes `teamSizes`; EIS `count: -1` currently takes their maximum. | Create enough connections for the largest scheduled roster. This maximum is not the current match's active team size. |
| Current team size | `simStart` becomes the `teamSize` percept. | Establish the current active roster and staffing denominator. `Observation` already parses this field. |
| Current match horizon | `simStart` becomes the `steps` percept. | `Observation` now parses it; setup payback and scoring/assembly forecasts use the actual horizon. |
| Role capabilities | `simStart` includes role actions, speeds, vision and clearing properties. | Use the reported capabilities. Role definitions do not identify every enemy's current role or reveal clear damage. |
| Current tasks and block requirements | Action requests contain visible task definitions and deadlines. | Select feasible assembly/solo work directly from current tasks. Absence of a solo task does not establish the generator's minimum size. |
| Action time remaining | Action requests include `timestamp` and `deadline`. | Respect actual request deadlines when budgeting planning for up to 40 agents. |
| Map dimensions | Not directly announced by the supplied normal initial percept. Existing map alignment can establish periodicity from evidence. | Keep unproved dimensions unknown; use announced bounds only as bounds. |
| Dispensers and alternative supply | Visible dispensers plus verified aligned maps. | Count distinct discovered sources per type and measure traffic/access. Discovery is a lower bound, not proof that all dispensers were found. |
| Number of block types | Types seen in dispensers, blocks and task requirements; announced total lies in 2–4. | Maintain observed types without treating an unseen type as absent. |
| Event probability and hidden generator parameters | No full configuration dump in the supplied status/start/action messages. | React to actual markers/events. Any estimate needs its observation window and uncertainty; a few quiet turns do not reveal the configured probability. |

The relevant source is `eismassim/EnvironmentInterface.java`,
`eismassim/entities/ScenarioEntity.java`, and the protocol's
`StatusResponseMessage`, `InitialPercept` and `StepPercept`, under their normal
module source directories. These observations describe the supplied protocol;
the email does not establish an additional configuration-query endpoint.

## Implemented adaptation and remaining work

1. **Automatic roster sizing now works end to end.** EIS queries status for
   `count: -1`; the scheduler creates matching controllers from the discovered
   entity names. Both authoritative counts are now `-1`, with prefixes, numeric
   indices, faction identity and missing/duplicate assignments checked.
2. **Current roster and connection capacity are separate.** Automatic map
   discovery verifies exactly the current server-announced number of unique
   same-step active identities. Idle connections do not block discovery, missing
   active participants still do, and simulation boundaries invalidate old
   alignment. A local 10/40/10 status fixture and changing active rosters test
   this behavior. Map sharing is batched before action selection for 40-agent
   planning efficiency.
3. **Live match profiles and payback limits are implemented.** Direct server
   facts include size, horizon, roles, tasks and action deadlines. Discovered
   supply remains a lower bound; the configured upper bound is now zero for
   unknown. The [live turtle rules](live-turtle-policy.md) reserve more workers
   for larger tasks, preserve a known alternative source, tighten admission
   after hazards, and prevent late setup. Scoring forecasts respect both task
   and match deadlines; node allowances cannot extend real action deadlines.
   The email does not confirm the configured clear-damage/recharge assumptions
   used for help timing.
4. **Continuous bank availability remains work.** Single
   ready-bank pickup and ownership checks do not establish continuous service
   during setup, queues or refill. Queued requests now consume remaining shell
   stock before replenishment, using per-tile customer leases; the turtle still
   serializes physical donations and finishes an active refill trip. Measure
   waits, detours, unavailable sources and missed jobs,
   particularly when a type has only one source. The email supplies no reason
   to abandon the banking strategy or to declare scarce banking solved.
5. **Full-length competitive validation remains work.** The
   historical cap of one was tuned with ten agents, a 50×50 preliminary generator,
   400 steps, three block types and task sizes 1–3. It is not a validated ratio
   for 20–40 agents. The live code now permits a ceiling of one per ten active
   agents up to four, further limited by scorer reserves and risk. Smoke tests
   check that implementation; they do not establish a new competitive optimum.
   Keep the historical evidence intact and evaluate opportunity-based
   staffing against matched zero-turtle controls on the final conditions.
   Distinct useful targets, available scorers/helpers and observed collection
   costs should constrain any larger cap. Do not fill a quota from team size.

The existing 2–4-block assembly engine checks are useful functional coverage.
They do not establish competitive throughput on a final configuration whose
minimum task size is two. The solo-only adaptive benchmark also needs an
appropriate replacement or extension for those cases; a scorer unable to attempt
any available task is not a sufficient comparison opponent.

## Verification status

- Passed: a local status fixture advertising 10/40/10 and all 40 controllers.
- Passed: 10→40→10 active rosters, missing-participant rejection and stale-frame
  invalidation, with the existing scoped bank-message/assembly checks retained.
- Passed: 120-turn real-engine smoke runs advertising 50×50/400-step and
  100×100/800-step configurations, including 40-agent planning, task sizes 1–3
  and 2–4, two/four block types and 5%/20% events. Each case includes a matched
  zero-cap control, deadline counters and physical-integrity checks.
- Passed: a controlled live-policy bank forms from unknown total supply plus a
  known fallback; budget reduction preserves its confirmed engagement hold and
  subsequently retires the quiet bank.
- Pending: full-length comparative performance and sustained collection through
  setup, concurrent demand and refill,
  alongside team score, deactivation duration and unavailable-bank time.

The team attachment and final credential value are now verified from the original
email. Network regression verification used a local status fixture, rather than
the final server. See [Debian deployment](preliminary-server.md) for the configured
accounts, packaging, transfer and launch instructions.

## Complete pasted email

The following is the entire email presentation supplied in the conversation.
The relative age “18 hours ago” is retained as copied, rather than recalculated.

```markdown
|    |
| :- |

|   |
| - |

### Jeff Heflin

###

| [Attachments](https://mail.google.com/mail/u/0/images/cleardot.gif)Mon, Dec 7, 9:52 AM (18 hours ago) |    |    |
| ----------------------------------------------------------------------------------------------------: | -: | -: |
|                                                                                                       |    |    |

| to Warren, me | [image](https://mail.google.com/mail/u/0/images/cleardot.gif) |
| ------------- | ------------------------------------------------------------- |

Dear Warren and Jake,

|   |
| - |

| I've attached the line that will go in the server's "teams" block for your team. We'll be using the short name we used for the preliminary test, but your password will now be the first word from your Guacamole password. | <br> | The number of agents on a team will vary from 10 to 40. I'll call out this number when starting a match, but you might want to use the feature of having your agents ask the server. The code provided by MASSIM will do this if you config your count to -1.<br><br>Map sizes will vary from 50x50 to 100x100, with steps varying from 400 to 800 (larger maps get more agents and steps). Depending on the match, the min task size will be 1 or 2, and the max will be 3 or 4. There will be between 2 and 4 block types. The probability of a dynamic event will range from 5% to 20%. | <br> | Best wishes on your final preparations. I look forward to seeing everyone Tuesday night. | <br> | Sincerely, | Prof. Heflin |
| --------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------- | ---- | ------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------ | ---- | ---------------------------------------------------------------------------------------- | ---- | ---------- | ------------ |
```
