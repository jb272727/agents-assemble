# Running MukkiAgent through Guacamole on Debian

Updated December 8, 2026 for the final match. The authoritative client profile is
`javaagents/conf/MukkiAgents/`. The original `team-mukki.json` attachment in Prof.
Heflin's December 7 email confirms the current team entry; older preliminary
profiles and supplied preliminary server JSON describe different credentials.

## Accounts and configuration

| Purpose | Account or setting |
| --- | --- |
| Guacamole login | `431team02`; use the Guacamole account password. |
| Guacamole connection | `cse431-02`. |
| Debian login / SCP | `cseuser`; use the Debian student account password. |
| Assigned Debian machine | Verified hostname `debcse431tmpl`, IP `128.180.120.123`. |
| MASSim server | `cse431-comp.cse.lehigh.edu`, port `12300`. |
| MASSim team | `MG`. |
| MASSim usernames | `agentMG1`, `agentMG2`, and so on. |
| MASSim password | `foster`, verified from the instructor's attachment. |

`eismassimconfig.json` uses `name-prefix: connectionMG`,
`username-prefix: agentMG`, `start-index: 1`, and `count: -1`.
`javaagentsconfig.json` uses `agent-prefix: MG`, `entity-prefix: connectionMG`,
`team: MG`, `class: MukkiAgent`, `start-index: 1`, and `count: -1`.
Both counts must remain `-1`: EIS discovers connection capacity and the scheduler
creates the matching Java controllers. Current active team size comes from the
simulation's initial percept. Do not substitute the Guacamole login for the
MASSim team or username prefix. The older supplied `debcse431-comp` hostname
does not resolve on the assigned Debian machine. The FQDN above was recovered
from the previous deployment and resolves to `128.180.120.127`.

Map size, match length, tasks, block types and event frequency are controlled by
the competition server. The implemented live profile reads the exposed facts;
the client JSON does not need those announced ranges entered manually.

## Build a current package on Windows

From the `agents-assemble` repository root in PowerShell:

```powershell
.\scripts\package-prelim.ps1 -PackageName mukki-final
```

This performs a clean build and creates `target/mukki-final.zip`, containing the
current source, Maven wrapper, connection profiles, documentation, launcher and
a runnable JAR with dependencies. Each package uses fresh staging, so removed
source files from an older package cannot leak into the new archive.

## Transfer to Debian

Connect this Windows PC to Lehigh VPN if needed, then run from the repository root:

```powershell
scp .\target\mukki-final.zip cseuser@128.180.120.123:~/
```

Enter the Debian student account password when prompted. A working Guacamole
session alone does not prove direct SSH access from this Windows PC. Direct SSH
to the assigned IP worked after connecting Lehigh VPN on December 8.

If this Guacamole connection supports file transfer, its sidebar also supports
uploads. Availability depends on the connection's configuration. See the
[Guacamole file transfer documentation](https://guacamole.apache.org/doc/gug/using-guacamole.html#transferring-files)
and [Lehigh Guacamole guide](https://docs.cse.lehigh.edu/guacamole/).

## Launch the transferred package

In the Debian terminal, check:

```sh
whoami
hostname
java -version
getent hosts cse431-comp.cse.lehigh.edu
```

Java must be 17 or newer; the assigned machine was verified to have Java 21.
Extract into a fresh directory to keep earlier copies intact, then run the
newly packaged JAR:

```sh
release_dir="$HOME/mukki-run-$(date +%Y%m%d-%H%M%S)"
unzip "$HOME/mukki-final.zip" -d "$release_dir"
cd "$release_dir/mukki-final"
sh runMukki.sh --skip-build
```

`sh run.sh` is a shortcut for the same prebuilt launch. Java 17+ is sufficient;
this route needs neither Maven downloads nor a JDK on Debian. The launcher works
from any directory, checks the Java version and uses the selected profile's
absolute path. Packaged shell scripts have Linux line endings.

To rebuild after editing Java source on Debian, use `sh runMukki.sh` instead.
That requires a JDK 17+ and internet access on the first Maven build.
`sh runMukki.sh --build-only` builds without connecting. Editing the JSON files
requires restarting the client, but no Java rebuild.

The instructor controls match start. Stop a running older copy with Ctrl+C before
launching the new one; only one client process should use these agent usernames.
Check for `authentication acknowledged` for the discovered roster, then percepts
and agent actions when the server starts the simulation. Live authentication has
not been established merely by checking the attachment or building this ZIP.

## Connection troubleshooting

- `unknown host`: check `getent hosts cse431-comp.cse.lehigh.edu` on Debian.
- `Connection refused`: the configured server port is not accepting connections.
- `authentication denied`: check `agentMG` plus the numeric index and the final
  password against the instructor's current team entry.
- `Unknown agent type/class`: verify `class: MukkiAgent` and launch the JAR from
  the newly extracted package.
- Java version error: install/select Java 17+ before launching.
