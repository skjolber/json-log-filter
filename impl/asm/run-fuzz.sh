#!/bin/bash
# Differential fuzzing of the assembly against the original Java filter (AsmFuzzTarget), with random JSON-aware inputs
# (AsmFuzzInputs, no coverage guidance) and with Jazzer (coverage guided, by the Java code only). Stops at the first finding.
# Both by default, half the time each: the random inputs found two planted bugs (of one kind) which Jazzer did not, in 240 s (see AGENTS.md).
#
# Usage: impl/asm/run-fuzz.sh [seconds] [both | random | jazzer] [more Jazzer or libFuzzer options]
#   LIBRARY=/path/to/lib.so  fuzz another build of the library (for example one with a planted bug)
#   CPUS=0-3                 the cores to pin to
#   SEED=n                   the seed of the random inputs
#   CORPUS=dir               where Jazzer keeps the inputs it finds interesting (default target/fuzz/corpus)
#   KILL_AFTER=seconds       when to kill the JVM, which a hang in the native code needs (default the duration + 180)
#
# Findings go to impl/asm/target/fuzz/findings/: inputs, which are a 24 byte header with the filter configuration followed by
# the document (see AsmFuzzTarget.decode). A crash or hang in the native code is found through target/fuzz/inflight, the input
# which was being run, which this script reports at the end. Add fixed findings to src/test/resources/asm-fuzz/ to replay them.
set -uo pipefail

case "${2:-both}" in both|random|jazzer) ;; *) echo "Unknown mode $2"; exit 2 ;; esac
cd "$(dirname "$0")/../.."
CPUS=${CPUS:-0-3}
DURATION=${1:-600}
MODE=${2:-both}
shift $(( $# > 2 ? 2 : $# ))
JAZZER_VERSION=0.30.0

taskset -c "$CPUS" mvn -q -o test-compile dependency:build-classpath -pl impl/asm -am --no-transfer-progress -Dmaven.build.cache.enabled=false \
	-Dmdep.includeScope=test -Dmdep.outputFile=target/test.classpath >/dev/null || exit 1

cd impl/asm
F=target/fuzz
CORPUS=${CORPUS:-$F/corpus}
mkdir -p "$F/findings" "$CORPUS"
for artifact in jazzer jazzer-api; do
	if [ ! -f "$F/$artifact-$JAZZER_VERSION.jar" ]; then
		mvn -q dependency:copy -Dartifact=com.code-intelligence:$artifact:$JAZZER_VERSION -DoutputDirectory="$F" --no-transfer-progress || exit 1
	fi
done

CP="target/test-classes:target/classes:$(cat target/test.classpath)"
JVM=(-Xmx768m --enable-native-access=ALL-UNNAMED -XX:-CreateCoredumpOnCrash "-XX:ErrorFile=$PWD/$F/hs_err_%p.log" "-Dasm.fuzz.inflight=$PWD/$F/inflight")
if [ -n "${LIBRARY:-}" ]; then
	JVM+=("-Djsonfilter.asm.library=$LIBRARY")
fi
if [ ! -d "$F/seeds" ]; then
	taskset -c "$CPUS" java -Xmx512m -cp "$CP" com.github.skjolber.jsonfilter.asm.AsmFuzzInputs seeds "$F/seeds" || exit 1
fi

# a critical downcall which does not return holds off safepoints, and the JVM cannot even exit: only SIGKILL ends it
status=0
if [ "$MODE" = both ]; then
	DURATION=$((DURATION / 2))
fi
KILL_AFTER=${KILL_AFTER:-$((DURATION + 180))}
if [ "$MODE" = random ] || [ "$MODE" = both ]; then
	echo "== random inputs for $DURATION s"
	timeout -s KILL "$KILL_AFTER" taskset -c "$CPUS" java "${JVM[@]}" -cp "$CP" com.github.skjolber.jsonfilter.asm.AsmFuzzInputs random "$DURATION" \
		"${SEED:-$RANDOM}" "$F/findings" || status=$?
fi
if [ $status -eq 0 ] && { [ "$MODE" = jazzer ] || [ "$MODE" = both ]; }; then
	echo "== Jazzer for $DURATION s"
	timeout -s KILL "$KILL_AFTER" taskset -c "$CPUS" java "${JVM[@]}" -cp "$F/jazzer-$JAZZER_VERSION.jar:$F/jazzer-api-$JAZZER_VERSION.jar:$CP" \
		com.code_intelligence.jazzer.Jazzer \
		--target_class=com.github.skjolber.jsonfilter.asm.AsmFuzzTarget \
		--instrumentation_includes='com.github.skjolber.jsonfilter.**' \
		--instrumentation_excludes='com.github.skjolber.jsonfilter.asm.AsmFuzz**:com.github.skjolber.jsonfilter.asm.GuardedMemory:com.github.skjolber.jsonfilter.test.**' \
		--reproducer_path="$F/findings" \
		-artifact_prefix="$F/findings/" -dict=tools/fuzz.dict -max_len=40000 -max_total_time="$DURATION" -timeout=30 -rss_limit_mb=4096 \
		-print_final_stats=1 "$@" "$CORPUS" "$F/seeds" || status=$?
fi

python3 - "$F/inflight" "$F/findings" <<'EOF'
import os, struct, sys, time
path, findings = sys.argv[1], sys.argv[2]
if os.path.exists(path):
	with open(path, 'r+b') as f:
		header = f.read(8)
		if len(header) == 8 and struct.unpack('>ii', header)[0] == 1:
			data = f.read(struct.unpack('>ii', header)[1])
			name = os.path.join(findings, 'inflight-%d' % int(time.time()))
			with open(name, 'wb') as out:
				out.write(data)
			f.seek(0)
			f.write(struct.pack('>i', 0))
			print('FINDING: the run ended within an input (crash or hang), saved to impl/asm/' + name)
EOF
if [ $status -eq 137 ]; then
	echo "Killed after $KILL_AFTER s: hung"
fi
exit $status
