#!/bin/bash
# Runs AsmFilterBenchmark (Java filter vs assembly filter) from the test classpath.
# Pinned to two physical cores; JMH forks inherit the affinity.
#
# Usage: impl/asm/run-benchmark.sh [JMH options], e.g. -p fileName=2KB,22KB -f 1
set -euo pipefail

cd "$(dirname "$0")/../.."
CPUS=${CPUS:-4,5,20,21}

taskset -c "$CPUS" mvn -q -o test-compile dependency:build-classpath -pl impl/asm -am --no-transfer-progress -Dmaven.build.cache.enabled=false \
	-Dmdep.includeScope=test -Dmdep.outputFile=target/test.classpath >/dev/null

cd impl/asm
mkdir -p target/jmh
RESULT=target/jmh/$(date +%Y%m%d-%H%M%S).json
taskset -c "$CPUS" java -Xmx256m -cp "target/test-classes:target/classes:$(cat target/test.classpath)" org.openjdk.jmh.Main AsmFilterBenchmark \
	-rf json -rff "$RESULT" "$@"
echo "Results in impl/asm/$RESULT"
