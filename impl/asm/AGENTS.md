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

- The assembly follows the Java code statement by statement, with Java `int` semantics, so the output and metrics are identical. The
  exceptions are shortcuts which give the same results (see Optimizations): the quotes of the last 64 bytes compared are kept in `scanq`,
  and the skip loops step over runs of bytes <= 0x20 at once and tell bytes apart with a table.
- Rare cases return a fallback status and are redone by the Java code: escaped keys which might match a path, nesting deeper than 1024, and any read
  outside the input array (where Java throws).
- Max path matches running out also falls back. That is not rare: with `maxPathMatches` set, every document which reaches the limit costs a native
  attempt plus the whole Java pass, so expect such filters to be slower than the Java filter (not measured; the benchmark uses -1).
- If the output of the first pass does not fit within the max size, the Java filter does the document from the start (as the Java filter would run both
  passes, and report metrics for both).
- char[] input, whitespace-only and non-structural documents are inherited from the Java filter.
- Without the library (other platform, no AVX2, or `-Djsonfilter.asm.disabled=true`), the filter is the Java filter.
  `-Djsonfilter.asm.library=<path>` loads a library from a file instead of the bundled one (for profiling and comparing builds).
- A loop which does not end in the assembly hangs the calling thread for good: a critical downcall holds off safepoints, so the JVM can
  not even exit on SIGTERM (SIGKILL works). This happened with a deliberately broken skip loop during mutation testing.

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

Throughput of the assembly relative to the Java filter, at commit f6e10f86 (JMH errors mostly ±1–3 %, up to ±10 %). The Java scores of some
cells moved more than 5 % against earlier runs: 22KB compact (−7 to −8 %) and 14KB pretty half (−6 %), which inflates those cells, and 30KB
pretty half (+7 %), which deflates it. The optimizations were chosen on these documents and this filter configuration; other document
shapes have not been measured.

| Size | fits, compact | fits, pretty | half, compact | half, pretty |
|---|---|---|---|---|
| 2KB | +40 % | +67 % | +51 % | +86 % |
| 8KB | +36 % | +71 % | +43 % | +69 % |
| 14KB | +44 % | +79 % | +31 % | +103 % |
| 22KB | +47 % | +75 % | +55 % | +105 % |
| 30KB | +29 % | +65 % | +52 % | +77 % |
| 50KB | +31 % | +64 % | +47 % | +50 % |
| 70KB | +44 % | +79 % | +40 % | +70 % |
| 100KB | +39 % | +78 % | +49 % | +76 % |
| 200KB | +43 % | +78 % | +48 % | +76 % |

Before the optimizations below (commit 51a12152) the assembly was +10 to +29 % (fits, compact), +17 to +40 % (fits, pretty), +19 to +37 %
(half, compact) and +6 to +40 % (half, pretty) faster than Java.

Keep the up-front `ensureCapacity(..)` at the expected output size: asking for 64 bytes more than a document-sized buffer grew it by
`MIN_INCREMENT` (16 KB) on every call, and made the first pass 40 % slower than Java for 2KB documents.

### Optimizations

Profiled with `tools/profile.sh` (`perf record -e cycles:u` on the benchmark, with `-Djsonfilter.asm.library=<path>` pointing at a copy of
the library with a function symbol at each subroutine label, since `.L` labels are not symbols), and compared with
`tools/compare-libraries.sh` (the same benchmark with two builds of the library). The work
is a serial walk over tokens; at about 3 instructions per cycle and few branch misses, the time per string is mostly the latency of
finding its closing quote.

Kept (each measured against the previous step, with 2 forks: the smaller figures are near the noise, only the total above is solid):

- Skip loops (pruned subtrees): runs of bytes <= 0x20 with the vector whitespace scan (pretty-printed +24 to +49 %), and a 256-byte
  class table instead of a chain of compares (+1 to +7 %).
- `scanq`: the quote mask of the last 64 bytes compared is kept, so that the closing quote of the next string is often found with a
  shift instead of a vector load and compare (compact +10 to +22 %).
- `skipws`: the next byte is checked before the vector compare (+0 to +4 %).

Tried and dropped:

- A fully vectorized skip loop (64-byte masks of quotes, brackets and t/n/f): pretty-printed +50 to +96 %, but compact −8 to −18 %,
  since interesting bytes are close together there.
- Caching the aligned 64-byte block of quotes, filled on a miss: compact +13 to +18 %, but pretty-printed 200KB −5 %.
- The same mask cache for whitespace in `skipws`, and a vector backslash check in the path matching: no gain.
