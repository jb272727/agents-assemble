# Building and editing our agents

The repository now builds the Java agents and their two supporting modules
(`protocol` and `eismassim`). Run the supplied server and monitor JARs separately.

## Requirements

- A JDK version 17 or newer. Check with `java -version` and `javac -version`.
- Internet access for the first build to download Maven and dependencies.

The Maven wrapper pins Maven 3.9.9, so a global Maven installation is unnecessary.
Compilation targets Java 17, including when building with a newer JDK.

## Build

From the repository root in PowerShell:

```powershell
.\mvnw.cmd clean package
```

On Ubuntu:

```sh
sh ./mvnw clean package
```

The runnable agent JAR is:

```text
javaagents/target/javaagents-2022-1.1-jar-with-dependencies.jar
```

Always run this newly built JAR when testing source changes. The original JARs
beside `javaagents/conf/` are the prebuilt release and do not change when building.
Use the root build command so Maven builds all three modules in dependency order.

## Run locally

In one PowerShell terminal, starting at the repository root:

```powershell
cd server
java -jar server-2022-1.1-jar-with-dependencies.jar -conf conf/SimplifiedConfig.json --monitor 8000
```

In a second terminal, starting at the repository root:

```powershell
cd javaagents
java -jar target/javaagents-2022-1.1-jar-with-dependencies.jar conf/MukkiLocal
```

Once the agents connect, press Enter in the server terminal. Open
<http://localhost:8000/> to watch. This configuration runs 20 agents on team A
against the single-team `SimplifiedConfig.json`; it is for development, not a
competitive evaluation. Stop the agent process with Ctrl+C after the simulation.
The same Java commands work on Ubuntu.

## Where to implement behavior

Optional `TurtleAnt`, `TurtleAntic`, and `TurtleAntic2` behaviors are also registered with the
scheduler. See [Turtle dispenser behaviors](turtle-behaviors.md) for selection,
shared controller structure, shell-block handoffs, and regression checks.
The authoritative `javaagents/conf/MukkiAgents/` lineup still uses ten workers.

- `javaagents/src/main/java/massim/javaagents/agents/MukkiAgent.java` is our
  editable agent. `step()` answers each action request once. The strategy seeks
  a role zone, adopts `worker`, and independently attempts one-block deliveries.
- `Observation.java` reads the current EIS snapshot. `LocalMap.java` keeps each
  agent's private map and runs bounded A* over one-cell moves and block rotations.
- `getPercepts()` exposes the current observations. Persistent map and task
  memory should live in fields on the agent.
- `javaagents/src/main/java/massim/javaagents/Scheduler.java` registers
  `MukkiAgent` alongside the original `BasicAgent`.
- `javaagents/conf/MukkiLocal/javaagentsconfig.json` selects the agent class,
  team, and count.
- `javaagents/conf/MukkiLocal/eismassimconfig.json` selects the server host,
  port, and connection credentials. The legacy scenario key `assemble2020` is
  also used by the official 2022 starter configuration.

Every MukkiAgent targets only `worker` via `PREFERRED_ROLE` in
`MukkiAgent.java`. Each worker selects its own one-block task, requests and
confirms a block, attaches and confirms ownership, navigates to a goal, rotates
to the required offset, and submits. Agents may attempt the same repeatable task;
there are no shared task claims or helper agents. Progress follows actual
server action results. Server role definitions are unchanged.

Workers and turtles also participate in [map-team discovery and sharing](map-teams.md).
The scheduler prepares all updated snapshots before choosing actions. The mailbox
routes normal messages only within a verified map team; sharing a configured
faction alone does not authorize coordination. Each behavior keeps its private
pose and target coordinates, with explicit frame conversion for shared locations.

Agents avoid occupied cells, escape clear-event markers, and clear adjacent
obstacles only when trapped and energy permits. Norm compliance, task
cancellation, inventory reconstruction after deactivation, and multi-agent
assembly remain deferred according to the accepted strategy notes. Logs show
step, state, role, local position, action, previous result, score, and task.

Run the dependency-free regression checks in PowerShell:

```powershell
.\scripts\test-strategy.ps1
```

Add `-FullMatch` to run a 400-step ten-worker engine match after the regression
suites. It verifies every reported aligned peer position and inferred map period
against the engine's hidden absolute positions/dimensions. Those absolute values
are used only in the test harness; production agents do not receive them.

Maven compiles these check classes; the script explicitly runs them after the
build. On Ubuntu, build with `sh ./mvnw package`, then run:

```sh
java -cp 'javaagents/target/test-classes:javaagents/target/javaagents-2022-1.1-jar-with-dependencies.jar' massim.javaagents.agents.MukkiAgentTest
java -cp 'javaagents/target/test-classes:javaagents/target/javaagents-2022-1.1-jar-with-dependencies.jar' massim.javaagents.IndependentWorkerTest
```

## Preliminary competition server

To run the preliminary scenario locally, build from the repository root:

```powershell
.\mvnw.cmd clean package
.\scripts\build-local-server.ps1
```

In one terminal, starting at the repository root:

```powershell
cd server
java -jar target/server-2022-1.1-local-fixed.jar -conf conf/cse431prelim.json --monitor 8000
```

In a second terminal, starting at the repository root:

```powershell
cd javaagents
java -jar target/javaagents-2022-1.1-jar-with-dependencies.jar conf/MukkiPrelimLocal
```

After the 50 clients authenticate, press Enter in the server terminal and open
<http://localhost:8000/>. This runs the professor's `cse431prelim.json` unchanged.
The local client profile starts 10 `MukkiAgent` clients for `MukkiGames`, plus
10 stock `BasicAgent` clients for each other scheduled team (`007`, `BestTeam`,
`V2`, and `SwarmX`). Those local stand-ins supply actions for the scheduled
teams; they are not the other students' implementations. The server runs each
team separately for 400 steps, starting with `007`, then `MukkiGames`.

The supplied server JAR has a manual-schedule parsing bug: it uses the outer
match index instead of the inner team index, so later single-team matches are
skipped. `scripts/build-local-server.ps1` downloads `Server.java` from the
official v1.1.1 commit, changes `teamList.optString(i, "")` to
`teamList.optString(j, "")`, and compiles that class against the supplied server.
It creates a separate JAR under `server/target/`. The original server JAR and
the professor's server JSON remain unchanged. Use the fixed JAR for the full
local schedule.

All these clients connect to `localhost`. Restart the Java agent process after
editing the JSON files; client configuration changes do not require a rebuild.
The `MukkiAgents` profile for the remote competition server still creates only
your 10 agents.

See [Running MukkiAgent through Guacamole](preliminary-server.md) for the
10-agent `MukkiGames` configuration, Ubuntu transfer, and launch instructions.
`MukkiAgents` connects to `debcse431-comp`; `MukkiLocal` connects to localhost.

On Debian or Ubuntu, use the launcher from any working directory:

```sh
sh /path/to/agents-assemble/runMukki.sh
```

It builds the current source with the Maven wrapper, then starts the 10-agent
competition profile. Use `--skip-build` to run the existing JAR or `--build-only`
to compile without connecting. `--config MukkiLocal` selects the local profile;
start a compatible local simulation server separately. This launcher leaves
match start to the competition server. The existing `runMukki.ps1` starts a
local simulation server and uses the already-built agent JAR.

## Source provenance

The module source directories and module POMs were restored from the official
[MASSim 2022 v1.1.1 release](https://github.com/agentcontest/massim_2022/tree/v1.1.1),
commit `a213453d493c618e6a575af85a34edea5a8e9d0e`. That release declares
`javaagents:2022-1.1`, `eismassim:4.5`, and `protocol:2.5`, matching the supplied
JAR names. The root POM is a small local aggregator for these three modules.
The module POMs use Java's release-17 compiler option, and the two assembly
plugins are pinned to version 3.7.1. The scheduler registration and
`MukkiAgent` are local additions. The turtle behaviors also extend the scheduler,
agent mailbox helpers, observation parser, and local navigation; the server's
simulation rules remain in the supplied JARs.
The EIS dependency repository URL uses `raw.githubusercontent.com` in place of
the obsolete `raw.github.com` hostname from the original POM.
The existing `COPYING.txt` contains the project's AGPL license.

The [Apache Maven wrapper](https://maven.apache.org/wrapper/) scripts were
generated using wrapper plugin 3.3.2 with the `only-script` distribution.
Runtime libraries are those already declared by the official MASSim modules.
The assignment requires instructor approval before adding other external
libraries or code bases to the agent.
