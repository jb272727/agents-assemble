#!/bin/sh
set -eu

repo_dir=$(CDPATH= cd -- "$(dirname -- "$0")" && pwd)
config=MukkiAgents
skip_build=false
build_only=false

usage() {
    cat <<'EOF'
Usage: sh runMukki.sh [--config NAME] [--skip-build | --build-only]

Build the current source, then connect MukkiAgent to the competition server.
  --config NAME   Use javaagents/conf/NAME (default: MukkiAgents, automatic roster).
  --skip-build    Run the existing JAR without Maven or a JDK.
  --build-only    Compile and package without connecting to a server.
  --help         Show this help.

Requires Java 17+; compiling also requires javac and first-build internet access.
For a transferred package, use: sh runMukki.sh --skip-build
The competition server controls match start. Stop the agents with Ctrl+C.
EOF
}

while [ "$#" -gt 0 ]; do
    case "$1" in
        --config)
            if [ "$#" -lt 2 ]; then
                echo 'Missing configuration name after --config.' >&2
                exit 2
            fi
            config=$2
            shift 2
            ;;
        --skip-build) skip_build=true; shift ;;
        --build-only) build_only=true; shift ;;
        --help|-h) usage; exit 0 ;;
        *) echo "Unknown option: $1" >&2; usage >&2; exit 2 ;;
    esac
done

if [ "$skip_build" = true ] && [ "$build_only" = true ]; then
    echo '--skip-build and --build-only cannot be combined.' >&2
    exit 2
fi

case "$config" in
    ''|*[!A-Za-z0-9_-]*) echo 'Use a configuration name, such as MukkiAgents.' >&2; exit 2 ;;
esac
config_dir="$repo_dir/javaagents/conf/$config"
for file in javaagentsconfig.json eismassimconfig.json; do
    if [ ! -f "$config_dir/$file" ]; then
        echo "Missing configuration file: $config_dir/$file" >&2
        exit 1
    fi
done

if ! command -v java >/dev/null 2>&1; then
    echo 'Java 17+ is required. On Debian: sudo apt install openjdk-17-jdk' >&2
    exit 1
fi
java_major=$(java -XshowSettings:properties -version 2>&1 |
    sed -n 's/^[[:space:]]*java.specification.version = //p' | tr -d '\r')
case "$java_major" in
    ''|*[!0-9]*) echo 'Java 17+ is required. Check java -version.' >&2; exit 1 ;;
esac
if [ "$java_major" -lt 17 ]; then
    echo "Java 17+ is required; found Java $java_major." >&2
    exit 1
fi

cd "$repo_dir"
if [ "$skip_build" = false ]; then
    if ! command -v javac >/dev/null 2>&1; then
        echo 'Compiling requires a JDK 17+. On Debian: sudo apt install openjdk-17-jdk' >&2
        echo 'Use --skip-build to run the supplied prebuilt JAR with Java 17+.' >&2
        exit 1
    fi
    echo 'Building MukkiAgent from the current source...'
    sh ./mvnw -B -ntp clean package
fi

agent_jar="$repo_dir/javaagents/target/javaagents-2022-1.1-jar-with-dependencies.jar"
if [ ! -f "$agent_jar" ]; then
    echo "Agent JAR missing: $agent_jar. Run without --skip-build to compile it." >&2
    exit 1
fi
if [ "$build_only" = true ]; then
    echo "Built: $agent_jar"
    exit 0
fi

cd "$repo_dir/javaagents"
echo "Starting MukkiAgent with $config_dir/eismassimconfig.json"
echo 'The server controls match start. Stop the agents with Ctrl+C.'
exec java -jar "$agent_jar" "$config_dir"
