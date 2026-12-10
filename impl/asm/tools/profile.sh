#!/bin/bash
# Profiles the assembly in AsmFilterBenchmark.asm_bytes with perf (cycles, user space), and prints the time per subroutine.
# Usage (after run-benchmark.sh has built the classpath): tools/profile.sh -p fileName=22KB -p format=compact -p maxSize=fits
# Then for instructions: perf annotate -i target/profiling/perf.data --stdio -s p_scanq --dsos libprofiling.so
set -euo pipefail
cd "$(dirname "$0")/.."
CPUS=${CPUS:-4,5,20,21}
mkdir -p target/profiling
python3 tools/profiling-source.py src/main/asm/jsonlogfilter.S target/profiling/profiling.S
gcc -shared -nostdlib -Wl,-z,noexecstack -Wl,--build-id=none -o target/profiling/libprofiling.so target/profiling/profiling.S
taskset -c "$CPUS" perf record -q -e cycles:u -F 4999 -o target/profiling/perf.data -- java -Xmx256m \
	-cp "target/test-classes:target/classes:$(cat target/test.classpath)" org.openjdk.jmh.Main 'AsmFilterBenchmark.asm_bytes' "$@" -f 1 -wi 4 -i 5 \
	-jvmArgsAppend "--enable-native-access=ALL-UNNAMED -Xms512m -Xmx512m -Djsonfilter.asm.library=$PWD/target/profiling/libprofiling.so" 2>&1 \
	| grep -E '^AsmFilterBenchmark'
perf report -i target/profiling/perf.data --no-children --sort dso -q 2>/dev/null | head -6
echo "-- within the library"
perf report -i target/profiling/perf.data --no-children --dsos libprofiling.so --sort sym -q 2>/dev/null | head -30
