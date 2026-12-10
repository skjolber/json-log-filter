#!/bin/bash
# Differential fuzzing of the core filters (CoreFuzzTarget): against each other, byte[] against char[] input, with and without
# max size, against the Jackson filters, and with pretty-printed documents. With random JSON-aware inputs (CoreFuzzInputs,
# no coverage guidance) and with Jazzer (coverage guided). Both by default, half the time each.
#
# Usage: support/fuzz/run-fuzz.sh [seconds] [both | random | baseline | jazzer] [more Jazzer or libFuzzer options]
#   baseline                 the test documents unchanged, with random configurations
#   CPUS=0-3                 the cores to pin to
#   SEED=n                   the seed of the random inputs
#   CORPUS=dir               where Jazzer keeps the inputs it finds interesting (default target/fuzz/corpus)
#   KEEP_GOING=n             how many findings Jazzer goes on to (default 10); the random inputs go on to the end
#   FINDINGS=dir             where findings go (default target/fuzz/findings)
#
# Findings go to support/fuzz/target/fuzz/findings/: inputs, which are a 24 byte header with the filter configuration followed
# by the document (see CoreFuzzTarget.decode), and for the random inputs a .txt which describes them. See AGENTS.md for what
# to do with them.
set -uo pipefail

case "${2:-both}" in both|random|baseline|jazzer) ;; *) echo "Unknown mode $2"; exit 2 ;; esac
cd "$(dirname "$0")/../.."
CPUS=${CPUS:-0-3}
DURATION=${1:-600}
MODE=${2:-both}
shift $(( $# > 2 ? 2 : $# ))
JAZZER_VERSION=0.30.0

taskset -c "$CPUS" mvn -q -o test-compile dependency:build-classpath -pl support/fuzz -am --no-transfer-progress -Dmaven.build.cache.enabled=false \
	-Dmdep.includeScope=test -Dmdep.outputFile=target/test.classpath >/dev/null || exit 1

cd support/fuzz
F=target/fuzz
CORPUS=${CORPUS:-$F/corpus}
FINDINGS=${FINDINGS:-$F/findings}
mkdir -p "$FINDINGS" "$CORPUS"
if [ "$MODE" = jazzer ] || [ "$MODE" = both ]; then
	for artifact in jazzer jazzer-api; do
		if [ ! -f "$F/$artifact-$JAZZER_VERSION.jar" ]; then
			mvn -q dependency:copy -Dartifact=com.code-intelligence:$artifact:$JAZZER_VERSION -DoutputDirectory="$F" --no-transfer-progress || exit 1
		fi
	done
fi

CP="target/test-classes:$(cat target/test.classpath)"
JVM=(-Xmx768m -XX:-CreateCoredumpOnCrash "-XX:ErrorFile=$PWD/$F/hs_err_%p.log")
if [ ! -d "$F/seeds" ]; then
	taskset -c "$CPUS" java -Xmx512m -cp "$CP" com.github.skjolber.jsonfilter.fuzz.CoreFuzzInputs seeds "$F/seeds" || exit 1
fi

status=0
if [ "$MODE" = both ]; then
	DURATION=$((DURATION / 2))
fi
if [ "$MODE" = random ] || [ "$MODE" = baseline ] || [ "$MODE" = both ]; then
	RANDOM_MODE=$MODE
	[ "$MODE" = both ] && RANDOM_MODE=random
	echo "== $RANDOM_MODE inputs for $DURATION s"
	# the watchdog in CoreFuzzInputs saves an input which hangs, and stops the JVM
	timeout -s KILL $((DURATION + 180)) taskset -c "$CPUS" java "${JVM[@]}" -cp "$CP" com.github.skjolber.jsonfilter.fuzz.CoreFuzzInputs "$RANDOM_MODE" \
		"$DURATION" "${SEED:-$RANDOM}" "$FINDINGS" || status=$?
fi
if [ "$MODE" = jazzer ] || [ "$MODE" = both ]; then
	echo "== Jazzer for $DURATION s"
	timeout -s KILL $((DURATION + 180)) taskset -c "$CPUS" java "${JVM[@]}" -cp "$F/jazzer-$JAZZER_VERSION.jar:$F/jazzer-api-$JAZZER_VERSION.jar:$CP" \
		com.code_intelligence.jazzer.Jazzer \
		--target_class=com.github.skjolber.jsonfilter.fuzz.CoreFuzzTarget \
		--instrumentation_includes='com.github.skjolber.jsonfilter.**' \
		--instrumentation_excludes='com.github.skjolber.jsonfilter.fuzz.**:com.github.skjolber.jsonfilter.test.**' \
		--reproducer_path="$FINDINGS" --keep_going="${KEEP_GOING:-10}" \
		-artifact_prefix="$FINDINGS/" -dict=tools/fuzz.dict -max_len=40000 -max_total_time="$DURATION" -timeout=30 -rss_limit_mb=4096 \
		-print_final_stats=1 "$@" "$CORPUS" "$F/seeds" || status=$?
fi
if [ $status -eq 137 ]; then
	echo "Killed: hung"
fi
exit $status
