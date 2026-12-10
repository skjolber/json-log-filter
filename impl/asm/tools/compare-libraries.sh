#!/bin/bash
# Runs AsmFilterBenchmark.asm_bytes with library A, then with library B (built like in the pom), and prints the change per configuration.
# Usage (after run-benchmark.sh has built the classpath): tools/compare-libraries.sh a.so b.so -p fileName=2KB,22KB -f 2
set -euo pipefail
A=$(realpath "$1"); B=$(realpath "$2"); shift 2
cd "$(dirname "$0")/.."
CPUS=${CPUS:-4,5,20,21}
mkdir -p target/compare
for L in "$A" "$B"; do
	N=$(basename "$L" .so)
	taskset -c "$CPUS" java -Xmx256m -cp "target/test-classes:target/classes:$(cat target/test.classpath)" org.openjdk.jmh.Main 'AsmFilterBenchmark.asm_bytes' "$@" \
		-jvmArgsAppend "--enable-native-access=ALL-UNNAMED -Xms512m -Xmx512m -Djsonfilter.asm.library=$L" -rf json -rff "target/compare/$N.json" > "target/compare/$N.log" 2>&1
done
python3 - "target/compare/$(basename "$A" .so).json" "target/compare/$(basename "$B" .so).json" <<'PY'
import json, sys
a, b = (json.load(open(f)) for f in sys.argv[1:3])
key = lambda r: ' '.join(r['params'][p] for p in ('fileName', 'format', 'maxSize'))
ra = {key(r): r['primaryMetric'] for r in a}
for r in b:
	m = r['primaryMetric']; o = ra[key(r)]
	print(f"{key(r):24} {o['score']:10.0f} ±{float(o['scoreError'])/o['score']*100:4.1f}%  {m['score']:10.0f} ±{float(m['scoreError'])/m['score']*100:4.1f}%  {(m['score']/o['score']-1)*100:+5.1f}%")
PY
