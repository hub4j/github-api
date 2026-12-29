#!/bin/sh
# Writes the generated classes. Pass the paths of GitHub's OpenAPI descriptions, api.github.com first, to update
# openapi.json before that.
# See docs/v2/generator.md.
set -e
for description; do
    shift
    set -- "$@" "$(realpath "$description")"
done
cd "$(dirname "$0")/../.."
out=$(mktemp -d)
trap 'rm -rf "$out"' EXIT
mvn -q dependency:build-classpath -Dmdep.includeScope=test -Dmdep.outputFile="$out/classpath"
javac -proc:none -d "$out" -cp "$(cat "$out/classpath")" \
    src/test/java/org/kohsuke/github/generator/CodeGenerator.java \
    src/test/java/org/kohsuke/github/generator/Mapping.java \
    src/test/java/org/kohsuke/github/generator/OpenApi.java \
    src/test/java/org/kohsuke/github/generator/VerbGenerator.java
java -cp "$out:$(cat "$out/classpath")" org.kohsuke.github.generator.CodeGenerator "$@"
mvn -q spotless:apply
