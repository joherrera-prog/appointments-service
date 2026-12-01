#!/usr/bin/env bash
set -euo pipefail

# Resolve project files relative to this script, even from another directory.
cd -- "$(dirname -- "${BASH_SOURCE[0]}")"

# Prefer the Java 21 installation already used for this project on this Mac.
scheduler_java_home="$HOME/.sdkman/candidates/java/21.0.4-tem"
if [[ -x "$scheduler_java_home/bin/java" ]]; then
    export JAVA_HOME="$scheduler_java_home"
fi
if [[ -n "${JAVA_HOME:-}" ]]; then
    export PATH="$JAVA_HOME/bin:$PATH"
fi

# Compile changed sources and let Maven locate the runtime dependencies.
./mvnw -q compile \
    org.apache.maven.plugins:maven-dependency-plugin:3.11.0:build-classpath \
    -DincludeScope=runtime \
    -Dmdep.outputFile=target/runtime-classpath.txt \
    -Dmdep.regenerateFile=true

# Forward optional arguments such as --help and preserve Java's exit status.
scheduler_classpath="target/classes:$(cat target/runtime-classpath.txt)"
exec java -cp "$scheduler_classpath" com.appointments.cli.SchedulerCommand "$@"
