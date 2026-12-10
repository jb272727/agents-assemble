MASSim 2022: Agents Assemble III
================================

[![Build](https://github.com/agentcontest/massim_2022/workflows/Build/badge.svg)](https://github.com/agentcontest/massim_2022/actions?query=workflow%3A%22Build%22)

_MASSim_ (Multi-Agent Systems Simulation Platform), the simulation (server)
software used in the
[Multi-Agent Programming Contest](https://multiagentcontest.org/),
where participants program agents to compete with each other in a
predefined game.

_MASSim_ simulations run in discrete steps. Agents connect remotely to the
contest server, receive percepts and send their actions, which are in turn
executed by _MASSim_.

<p align="center">
  <img src="https://multiagentcontest.org/2019/banner.png">
</p>

Download
--------

We upload **binary releases** to GitHub: https://github.com/agentcontest/massim_2022/releases

There also are (potentially unstable) [development snapshots](https://github.com/agentcontest/massim_2022/actions?query=workflow%3A%22Continuous+Integration%22) attached as artifacts to each commit.

Building MASSim
---------------

For this checkout, see [Building and editing our agents](docs/development.md).
The agent framework can be built from the repository root with
`./mvnw.cmd clean package` on Windows or `sh ./mvnw clean package` on Ubuntu.

The build requires Maven and some JDK >= 17.

Run `mvn package` in the main directory. Maven should automatically
fetch all necessary dependencies.

Watch MukkiAgents self-play
--------------------------

From this directory in PowerShell, run one game at a time:

```powershell
.\runSelfPlay.ps1 -Game 1
.\runSelfPlay.ps1 -Game 2
.\runSelfPlay.ps1 -Game 3
```

Each command builds current source, connects two isolated copies of the live
MukkiAgents profile to a local server, and opens the browser monitor. Press Enter
when the browser is ready. The three practice presets range from 10 agents per
team on a 50x50 map for 400 steps to 40 per team on a 100x100 map for 800 steps.
See [self-play settings and controls](docs/development.md#watch-three-local-self-play-games).

Documentation
-------------

[server.md](docs/server.md) describes how the _MASSim_ server can be configured and started.

[scenario.md](docs/scenario.md) contains the description of the current scenario.

[MukkiAgent strategy design decisions](docs/strategy-decisions.md) reviews strong
2022 teams and tracks our architecture, scoring, coordination, and saboteur choices.

[Final-match readiness](docs/final-match-readiness.md) preserves Prof. Heflin's
complete email and records the variable-roster, live-profile and validation work.

[Live turtle policy](docs/live-turtle-policy.md) documents the implemented
match-dependent staffing, scorer reserves, hazard response and automatic rosters.

[Turtle dispenser behaviors](docs/turtle-behaviors.md) explains the optional
TurtleAnt, TurtleAntic, and TurtleAntic2 classes, safe solo baiting, configuration,
and shell-block handoffs.

[Map teams and coordinate alignment](docs/map-teams.md) describes verified
encounters, transitive map/team merging, scoped messaging, and wrapping inference.

[protocol.md](docs/protocol.md) describes the _MASSim_ protocol, i.e. message formats for communicating with the _MASSim_ server.

[eismassim.md](docs/eismassim.md) explains _EISMASSim_, a Java library using the Environment Interface Standard (EIS) to communicate with the _MASSim_ server, that can be used with platforms which support the EIS.

[javaagents.md](docs/javaagents.md) gives a short introduction to the java agents framework, which holds skeletons that can already communicate with the MASSim server and have basic agent capabilities.

[monitor.md](docs/monitor.md) describes how to view live matches and replays in the browser.

License
-------

_MASSim_ is licensed under the AGPLv3+. See COPYING.txt for the full
license text.
