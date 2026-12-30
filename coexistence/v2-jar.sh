#!/bin/sh
# Makes a jar of only the 2.x classes and resources from target/classes. It stands in for the artifact github-api-v2.
# Usage: v2-jar.sh JAR
set -e
out=$(realpath -m "$1")
classes=$(realpath "$(dirname "$0")/../target/classes")
manifest=$(mktemp)
trap 'rm -f "$manifest"' EXIT
echo "Automatic-Module-Name: org.kohsuke.github.api.v2" > "$manifest"
set -- -C "$classes" org/kohsuke/github/v2
native=META-INF/native-image/org.kohsuke/github-api-v2
if [ -d "$classes/$native" ]; then
    set -- "$@" -C "$classes" "$native"
fi
"${JAVA_HOME:+$JAVA_HOME/bin/}jar" --create --file "$out" --manifest "$manifest" "$@"
