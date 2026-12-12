#!/bin/bash
# Fuzzing of support/fuzz (see AGENTS.md there): a shorthand for the mvn test commands, pinned to cores. Each builds the modules which the
# fuzz module tests (-am) and runs one test class of it.
#
#   support/fuzz/run-fuzz.sh [seconds] [both | jazzer | random | baseline]   default 600 both: random inputs, then Jazzer, half the time each
#   support/fuzz/run-fuzz.sh replay <files or directories>                   the signature of each input, or ok and the rules it passed by
#   support/fuzz/run-fuzz.sh minimize <file>                                 writes <file>.min, keeping the signature
#
#   TARGET=core    core: the core filters (CoreFuzzTest, CoreFuzzRandomTest), path: the path module (PathFuzzTest, PathFuzzRandomTest)
#   CPUS=0-3       the cores to pin to, if taskset is there
#   SEED=n         the seed of the random inputs
#   KEEP_GOING=n   how many distinct findings Jazzer goes on to (default 1)
#
# Jazzer writes a finding to src/test/resources/com/github/skjolber/jsonfilter/fuzz/CoreFuzzTestInputs/check (or PathFuzzTestInputs),
# the random inputs to target/fuzz/findings.
set -uo pipefail

# paths relative to where the script is run from, as the tests run in support/fuzz
FILES=()
if [ "${1:-}" = replay ] || [ "${1:-}" = minimize ]; then
	for f in "${@:2}"; do
		FILES+=("$(realpath "$f")") || exit 2
	done
fi
cd "$(dirname "$0")/../.."
case "${TARGET:=core}" in
core) CLASS=Core ;;
path) CLASS=Path ;;
*) echo "Unknown TARGET $TARGET"; exit 2 ;;
esac
PIN=()
if command -v taskset >/dev/null; then
	PIN=(taskset -c "${CPUS:-0-3}")
fi

# test class or method, then more options
mvn_test() {
	local test=$1
	shift
	"${PIN[@]}" mvn test -pl support/fuzz -am --no-transfer-progress -Dtest="$test" -Dsurefire.failIfNoSpecifiedTests=false "$@"
}

case "${1:-}" in
replay)
	mvn_test 'FuzzTriageTest#replay' -Dfuzz.target="$TARGET" -Dfuzz.replay="$(IFS=,; echo "${FILES[*]}")"
	exit
	;;
minimize)
	mvn_test 'FuzzTriageTest#minimize' -Dfuzz.target="$TARGET" -Dfuzz.minimize="${FILES[0]}"
	exit
	;;
esac

DURATION=${1:-600}
MODE=${2:-both}
case "$MODE" in both|jazzer|random|baseline) ;; *) echo "Unknown mode $MODE"; exit 2 ;; esac
if [ "$MODE" = both ]; then
	DURATION=$((DURATION / 2))
fi

status=0
if [ "$MODE" != jazzer ]; then
	echo "== $TARGET: $([ "$MODE" = baseline ] && echo baseline || echo random) inputs for $DURATION s"
	mvn_test "${CLASS}FuzzRandomTest#fuzz" -Dfuzz.duration="$DURATION" -Dfuzz.mode="$([ "$MODE" = baseline ] && echo baseline || echo random)" \
		${SEED:+-Dfuzz.seed=$SEED} || status=$?
fi
if [ "$MODE" = jazzer ] || [ "$MODE" = both ]; then
	echo "== $TARGET: Jazzer for $DURATION s"
	JAZZER_FUZZ=1 mvn_test "${CLASS}FuzzTest" -Djazzer.max_duration="${DURATION}s" ${KEEP_GOING:+-Djazzer.keep_going=$KEEP_GOING} || status=$?
fi
exit $status
