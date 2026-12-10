# Module: impl/asm

Experimental: `PathMaxStringLengthMaxSizeRemoveWhitespaceJsonFilter` (path + max string length + max size + whitespace removal, the most complex core
filter) for `byte[]` input, in hand-written x86-64 assembly, called through the foreign function API.

## Key types

| Type | Description |
|---|---|
| `AsmPathMaxStringLengthMaxSizeRemoveWhitespaceJsonFilter` | Subclass of the core filter which overrides `process(byte[], ..)` for documents which fit within the max size (`jlf_process_fits`) and `processMaxSize(byte[], ..)` (`jlf_process_max_size`) |
| `NativeLibrary` | Extracts and binds `libjsonlogfilter.so` as a critical downcall (heap arrays are passed without copying) |
| `NativeConfig` | Native copy of the messages, the path tree and the any-path names, read from the filter via reflection |
| `src/main/asm/jsonlogfilter.S` | The assembly (GNU as, Intel syntax, AVX2 + BMI1) |

## Behaviour

- The assembly follows the Java code statement by statement, with Java `int` semantics, so the output and metrics are identical.
- Rare cases return a fallback status and are redone by the Java code: escaped keys which might match a path, nesting deeper than 1024, max path matches
  running out, and any read outside the input array (where Java throws).
- If the output of the first pass does not fit within the max size, the Java filter does the document from the start (as the Java filter would run both
  passes, and report metrics for both).
- char[] input, whitespace-only and non-structural documents are inherited from the Java filter.
- Without the library (other platform, no AVX2, or `-Djsonfilter.asm.disabled=true`), the filter is the Java filter.

## Build & test

Needs Java 22+, gcc and linux x86-64; the `asm` profile in the root pom adds the module automatically there.

```bash
# from repo root
mvn test -pl impl/asm -am

# every max size of every test document (slow)
mvn test -pl impl/asm -am -Dtest=AsmDifferentialTest -Dasm.sweep=full -Dsurefire.failIfNoSpecifiedTests=false
```

`AsmDifferentialTest` compares the assembly with the Java filter (result, bytes, metrics) over the support/test documents and the benchmark CVE files,
compact, pretty-printed and truncated, at nonzero input and output offsets. `AsmPathMaxStringLengthMaxSizeRemoveWhitespaceJsonFilterTest` is a copy of the
core unit test.

## Benchmark

`run-benchmark.sh [JMH options]` runs `AsmFilterBenchmark` (Java against assembly, the CVE documents and settings of the jmh module's
`CvePathMaxSizeMaxStringLengthFilterBenchmark`, compact and pretty-printed, max size half the document or the whole document), pinned with `taskset`
(`CPUS`, default `4,5,20,21`), results in `target/jmh/`. Pass `--enable-native-access=ALL-UNNAMED` to any JVM using the filter.
