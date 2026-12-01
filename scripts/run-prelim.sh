#!/bin/sh
set -eu
cd "$(dirname "$0")"
exec java -jar javaagents-2022-1.1-jar-with-dependencies.jar conf/MukkiAgents
