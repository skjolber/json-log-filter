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
- Rare cases return a fallback status and are redone by the Java code: escaped keys which might match a path, nesting deeper than 1024, and any read
  outside the input array (where Java throws).
- Max path matches running out also falls back. That is not rare: with `maxPathMatches` set, every document which reaches the limit costs a native
  attempt plus the whole Java pass, so expect such filters to be slower than the Java filter (not measured; the benchmark uses -1).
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

### Results (2026-12-10, AMD Ryzen 9 9950X, OpenJDK 25.0.5, 3 forks, two cores)

Throughput of the assembly relative to the Java filter (JMH errors mostly ±1–2 %, at most ±8 %):

| Size | fits, compact | fits, pretty | half, compact | half, pretty |
|---|---|---|---|---|
| 2KB | +16 % | +17 % | +23 % | +10 % |
| 8KB | +11 % | +21 % | +20 % | +6 % |
| 14KB | +20 % | +28 % | +27 % | +26 % |
| 22KB | +10 % | +28 % | +20 % | +36 % |
| 30KB | +16 % | +26 % | +31 % | +40 % |
| 50KB | +23 % | +30 % | +32 % | +17 % |
| 70KB | +29 % | +40 % | +29 % | +21 % |
| 100KB | +21 % | +37 % | +37 % | +25 % |
| 200KB | +24 % | +38 % | +32 % | +24 % |

What makes the difference (vectorized scans, no bounds checks, inline copies) has not been measured.

Keep the up-front `ensureCapacity(..)` at the expected output size: asking for 64 bytes more than a document-sized buffer grew it by
`MIN_INCREMENT` (16 KB) on every call, and made the first pass 40 % slower than Java for 2KB documents.
