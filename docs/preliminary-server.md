# Running MukkiAgent through Guacamole

The assignment's `prelimtestsignup.md` specifies the competition host
`debcse431-comp`. The supplied `cse431prelim.json` specifies port `12300`,
10 agents per team, and the team `MukkiGames` with usernames
`aMukkiGames1` through `aMukkiGames10` and password `1`.
The sign-up instructions also mention credentials sent separately: use those
credentials if they differ from this supplied configuration.

The preliminary configuration runs 400 steps. The project PDF describes a
500-step preliminary demonstration, so follow the instructor's live settings.
The current MukkiAgent seeks the `worker` role and attempts independent
one-block deliveries. Check authentication and actual match logs to verify
connectivity and scoring separately.

## 1. Open the assigned Ubuntu desktop

Open <https://guacamole.cse.lehigh.edu>, sign in, and select the Ubuntu machine
assigned to your team. The [department's Guacamole guide](https://docs.cse.lehigh.edu/guacamole/)
describes login and clipboard use. This desktop is where the agent process runs;
the competition simulation runs separately on `debcse431-comp`.

Open Terminal with Ctrl+Alt+T and run:

```sh
whoami
hostname
getent hosts debcse431-comp
ip -4 -brief address
java -version
```

Record the Ubuntu username and the non-loopback IPv4 address. Java must be
version 17 or newer. `getent` should print an address for the competition host.

## 2. Package the agent on Windows

From the `agents-assemble` repository root in PowerShell:

```powershell
.\scripts\package-prelim.ps1
```

This builds the current source and creates `target/mukki-prelim.zip`, containing
the source, Maven wrapper, connection profiles, `runMukki.sh`, and a prebuilt
runnable JAR. A global Maven installation is unnecessary. Rebuilding on Debian
requires a JDK 17+ and internet access for Maven and dependencies on the first
build. Running the included JAR only requires Java 17+.

## 3. Transfer the ZIP to Ubuntu

The assignment specifies SCP/SFTP to the assigned machine's IP address. The
current Debian student account is `cseuser` (lowercase), as confirmed by `whoami`.
If off campus, connect your Windows PC to the Lehigh VPN
before attempting this transfer. Substitute the username returned by `whoami`
if the assigned account differs.

From PowerShell at the repository root, replacing `UBUNTU_IP` with that machine's
actual address:

```powershell
scp .\target\mukki-prelim.zip cseuser@UBUNTU_IP:~/
```

Enter the Ubuntu account password when SCP prompts. The Ubuntu login and the
MASSim team credentials serve different purposes.

If SSH is unavailable, upload `target/mukki-prelim.zip` through Guacamole's
file transfer panel if your assigned connection exposes one. On connections
with SFTP enabled, open the Guacamole menu with Ctrl+Alt+Shift, select the
filesystem under Devices, and upload the ZIP to the home directory. If there
is no transfer panel, ask for the assigned machine's supported upload method.
See the [Guacamole file transfer documentation](https://guacamole.apache.org/doc/gug/using-guacamole.html#transferring-files).

## 4. Extract, check credentials, and launch on Ubuntu

In the Ubuntu terminal:

```sh
cd ~
unzip mukki-prelim.zip
cd mukki-prelim
nano javaagents/conf/MukkiAgents/eismassimconfig.json
```

Check the `host`, `username-prefix`, `password`, `start-index`, and `count`
against the instructor's credentials. The included settings match the supplied
preliminary JSON; the host is `debcse431-comp` and count is `10`. Save any changes
with Ctrl+O, Enter, then Ctrl+X. Finally:

```sh
sh runMukki.sh
```

The launcher compiles all three modules, then runs the newly built JAR. It
works from any working directory and stops if compilation fails.
Use `sh run.sh` or `sh runMukki.sh --skip-build` to run the prebuilt JAR without
compiling. Use `sh runMukki.sh --build-only` to compile without connecting.

The instructor controls the competition server and match start. Launching this
agent does not start a match. Stop the agent with Ctrl+C when finished.

## Recognize a successful connection

Startup should show `MukkiAgent loaded; preferred role=worker` for 10 agents,
followed by `authentication acknowledged` for each connection. Percepts begin
when the server starts the team's simulation.

- `unknown host` means the machine cannot resolve `debcse431-comp`. If
  `getent hosts debcse431-comp` also prints nothing on the assigned machine,
  obtain the competition server's IP or corrected hostname from the instructor.
- `Connection refused` means the host was reached but the configured port is
  not accepting connections at that moment.
- `authentication denied` means the username or password does not match the
  server's configured team.
- `Unknown agent type/class` means the class name in the agent configuration
  does not match its scheduler registration, or an older JAR was launched.
