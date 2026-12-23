#!/bin/bash
# run.sh CHECKOUT OUT WORDS... : reads the words with the rules of CHECKOUT (a folder with this repository) and writes OUT.
# Needs the libraries of an earlier Gradle build (~/.gradle).
set -e
here=$(cd "$(dirname "$0")" && pwd); src="$1/app/src/main/java/com/receiptvault/app/data"; out=$(realpath -m "$2"); shift 2
unset JAVA_TOOL_OPTIONS _JAVA_OPTIONS
jars=~/.gradle/caches/modules-2/files-2.1
newest() { ls "$jars/$1/$2"/*/*/"$2"-[0-9.]*.jar | grep -v sources | sort -V | tail -1; }
kotlin=org.jetbrains.kotlin
stdlib=$(newest $kotlin kotlin-stdlib)
compiler=$stdlib:$(newest $kotlin kotlin-compiler-embeddable):$(newest $kotlin kotlin-script-runtime):$(newest $kotlin kotlin-reflect):$(newest $kotlin kotlin-daemon-embeddable):$(newest org.jetbrains.kotlinx kotlinx-coroutines-core-jvm):$(newest org.jetbrains annotations)
classes=$(mktemp -d); trap 'rm -rf "$classes"' EXIT
java -cp "$compiler" org.jetbrains.kotlin.cli.jvm.K2JVMCompiler -nowarn -no-stdlib -no-reflect -cp "$stdlib" -d "$classes" \
  "$here"/*.kt "$src/StoredValues.kt" "$src/LineReconstruction.kt" "$src"/extraction/*.kt
java -cp "$classes:$stdlib" BenchKt "$out" "$@"
