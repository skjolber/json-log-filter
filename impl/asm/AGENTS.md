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

## Fuzzing

```bash
# from repo root: random inputs, then Jazzer, half the time each; stops at the first finding
impl/asm/run-fuzz.sh 600
impl/asm/run-fuzz.sh 600 jazzer        # or random; LIBRARY=/path/to/lib.so to fuzz another build of the library
```

- `AsmFuzzTarget` compares the assembly with the original Java filter (the impl/core class itself; inputs which force the max size pass
  use the subclasses of `AsmDifferentialTest`): result, output bytes and metrics. An input is a 24 byte header, which any bytes decode to
  a configuration (max string length, max size relative to the document, max path matches, paths from a list or keys of the document,
  messages, first pass or max size pass), followed by the document.
- It also calls the assembly directly, with the document just before an inaccessible page and just after one, and the output just before
  one (`GuardedMemory`): a read or write outside the arrays crashes, where on the Java heap it would go unnoticed. Reads were tested
  with planted bugs; writes are covered by construction only.
- Before each input it writes it to a memory-mapped file (target/fuzz/inflight). When the JVM dies within an input (a crash, or a hang
  which the script kills), the script saves the input to the findings.
- `random`: `AsmFuzzInputs`, JSON-aware mutations of the test documents and generated ones (whitespace runs, long strings across 32/64 byte
  boundaries, keys which the paths name, sometimes escaped, splices, truncation), without coverage guidance.
- `jazzer`: Jazzer 0.30.0 standalone (`jazzer-junit` needs JUnit 5; Maven fetches the jars into target/fuzz), seeded with the test documents
  up to 32 KB, compact and pretty-printed, and generated ones, with `tools/fuzz.dict`. Its coverage guidance comes from the Java code only:
  the assembly is not instrumented. Its `-timeout` (30 s) works within a critical downcall; the random mode depends on the script's kill.
- Findings: target/fuzz/findings/ (`crash-*`, `timeout-*`, `inflight-*` and `random-*` are inputs: `AsmFuzzTarget.decode` shows them).
  `AsmFuzzRegressionTest`, part of `mvn test`, replays the inputs in src/test/resources/asm-fuzz and runs 50,000 random inputs.
- The script turns off core dumps (`-XX:-CreateCoredumpOnCrash`): a crash in the native code is a finding, and the dumps are large.
  The first run fetches Jazzer from Maven Central.
- Not covered: documents over 40 KB (Jazzer, `-max_len`) or 64 KB (random), filters other than this one, and coverage of the assembly itself.

### Results (2026-12-10)

Bugs planted in the assembly (`tools/plant-bug.py`), one or two instructions each, run with `LIBRARY`, at most 240 s per mode, Jazzer
from the seeds alone. Time to the first finding:

| Planted bug | Tests before fuzzing | Jazzer | Random |
|---|---|---|---|
| `q_cache`: a quote found in the cached mask skips the backslash check | caught | 0.6 s | 0.0 s |
| `class_parity`: opening and closing brackets swapped in the max size skip loop | caught | 0.7 s | 0.1 s |
| `ws_run`: off by one after a whitespace run in the skip loops | caught | 0.5 s | 0.0 s |
| `oob_vector`: the 32-byte quote loop reads up to 16 bytes past the end | not run | crash, 0.4 s | crash, 0.0 s |
| `oob_tail`: the byte-wise whitespace loop without its bounds check | not run | crash, 0.3 s | crash, 0.0 s |
| `hang`: the whitespace vector loop does not advance | not run | timeout, 32 s | killed, 300 s |
| `enc_any`: the escape check of keys against any-path names skips the first byte | missed | none (2.06 M inputs) | 0.4 s (8,392 inputs) |
| `mp_enc`: the same for path names | missed | none (2.09 M inputs) | 0.6 s (15,898 inputs) |

Each crash and hang left its input in the findings, and a Jazzer crash file replayed through `AsmFuzzRegressionTest` fails as it should.
The last two are one kind of bug (a key whose first character is escaped): the random inputs found them and Jazzer did not, in 240 s.
The random mutations write keys which the paths name with an escape at any position, and the dictionary has one such key, escaped at the
second position. So what the mutations can write matters here; why Jazzer missed them is not shown. Its coverage comes from the Java
code only, which may not tell these inputs apart, and it spent more of its inputs on documents which fall back to Java early (47 %,
against 27 % of the random inputs). Their inputs are now in src/test/resources/asm-fuzz.

On the real library, `run-fuzz.sh 1800` (pinned to four cores) found nothing: no difference from the Java filter, no crash and no hang.

| Mode, 15 minutes each | Inputs | Per second | Filtered by the assembly | Fell back to Java | Also in guarded memory |
|---|---|---|---|---|---|
| random | 76.5 M | 85,000 | 72.6 % | 26.9 % | 69.7 M |
| Jazzer (11,296 new coverage units) | 7.5 M | 8,400 | 46.2 % | 51.5 % | 5.3 M |

The rest were rejected by both filters (0.5 % and 1.9 %) or had configurations which neither accepts. The random inputs are smaller on average
(mostly test documents up to 4 KB) and not instrumented, hence the rate.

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
