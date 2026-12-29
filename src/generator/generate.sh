#!/bin/sh
# Writes the generated classes. Pass the path of GitHub's OpenAPI description to update openapi.json first.
# See docs/v2/generator.md.
set -e
input=${1:+$(realpath "$1")}
cd "$(dirname "$0")/../.."
out=$(mktemp -d)
trap 'rm -rf "$out"' EXIT
mvn -q dependency:build-classpath -Dmdep.includeScope=test -Dmdep.outputFile="$out/classpath"
javac -proc:none -d "$out" -cp "$(cat "$out/classpath")" \
    src/test/java/org/kohsuke/github/generator/CodeGenerator.java \
    src/test/java/org/kohsuke/github/generator/Mapping.java \
    src/test/java/org/kohsuke/github/generator/OpenApi.java \
    src/test/java/org/kohsuke/github/generator/VerbGenerator.java
java -cp "$out:$(cat "$out/classpath")" org.kohsuke.github.generator.CodeGenerator ${input:+"$input"}
mvn -q spotless:apply
