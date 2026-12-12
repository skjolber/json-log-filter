# Module: support/fuzz

Differential fuzzing of the core filters (`impl/core`), and of the path module (`impl/path`) with the Jackson filters which it uses to
validate, test code only: nothing here is published.

Everything runs as JUnit tests with `mvn test`, Jazzer through `jazzer-junit`.

## In the build

- `CoreFuzzTest` (Jazzer, regression mode) runs the inputs in `src/test/resources/com/github/skjolber/jsonfilter/fuzz/CoreFuzzTestInputs/check`:
  the bugs found here, and explained differences. Each must pass. They are described in `CoreFuzzTestInputs.txt` next to the directory,
  as Jazzer runs every file in it.
- `CoreFuzzRandomTest` runs 100,000 random inputs with a fixed seed.
- `PathFuzzTest` and `PathFuzzRandomTest` (50,000 inputs) do the same for the path target, with `PathFuzzTestInputs`.

## Fuzzing

From the repository root. `-am` builds the modules which the fuzz module tests, and `-Dtest` runs one test class of it:

```bash
# coverage guided, with Jazzer, for 10 minutes (default 5)
JAZZER_FUZZ=1 mvn test -pl support/fuzz -am -Dtest=CoreFuzzTest -Dsurefire.failIfNoSpecifiedTests=false -Djazzer.max_duration=10m
# random JSON-aware inputs (CoreFuzzInputs, no coverage guidance) for 600 seconds; -Dfuzz.seed=n, and -Dfuzz.mode=baseline for the
# test documents unchanged, with random configurations
mvn test -pl support/fuzz -am -Dtest='CoreFuzzRandomTest#fuzz' -Dsurefire.failIfNoSpecifiedTests=false -Dfuzz.duration=600
```

For the path module, `PathFuzzTest` and `PathFuzzRandomTest#fuzz`. Only one Jazzer fuzz test runs at a time.

`support/fuzz/run-fuzz.sh 600` is a shorthand for both, half the time each, pinned to cores 0-3 (`run-fuzz.sh 600 jazzer`, `random` or
`baseline` for one; `TARGET=path` for the path module; `CPUS`, `SEED` and `KEEP_GOING` in the environment).

Jazzer:

- The first run seeds the corpus, `.cifuzz-corpus` (not in git), with the test documents up to 32 KB, and generated documents. That also
  sets how long an input can be (about 32 KB). Later runs go on from the corpus.
- The filters are instrumented for coverage, not the harness (`src/test/resources/junit-platform.properties`). The dictionary is
  `fuzz.dict` next to the inputs.
- An input which takes more than 30 seconds is a finding (`@Timeout`, which Jazzer gives to libFuzzer), and ends the JVM. JUnit would
  apply the timeout to the whole run, so the profile `jazzer-fuzz` in the pom, active when `JAZZER_FUZZ` is set, turns off JUnit's own.
- It stops at the first finding (`-Djazzer.keep_going=n` for more), which it writes to the inputs directory above, as `crash-<sha1>` or
  `timeout-<sha1>`. From then on, `mvn test` fails on it.
- `jazzer-junit` 0.30.0 is built against JUnit 5.9. The module imports the JUnit BOM, so that it runs on the project's JUnit 6. As it
  uses some internals of the JUnit engine, a JUnit upgrade can break it, which the build shows.

The random inputs go on after a finding. They save the first three of each signature (check and filter class) to `target/fuzz/findings`,
each with a `.txt` which describes it. An input which hangs (none done for 60 seconds) is saved, and ends the JVM.

## A finding

A finding is an input: a 24 byte header which any bytes decode to a configuration, followed by the document (`CoreFuzzTarget.decode`).
The test which fails prints the finding and the configuration. Then:

```bash
support/fuzz/run-fuzz.sh replay <files or directories>   # the signature, or ok and the rules it passed by
support/fuzz/run-fuzz.sh minimize <file>                  # writes <file>.min: chunks deleted while the signature stays
TARGET=path support/fuzz/run-fuzz.sh replay <files>       # for the path target
```

These are `mvn test -pl support/fuzz -am -Dtest='FuzzTriageTest#replay' -Dfuzz.replay=...` and `-Dtest='FuzzTriageTest#minimize'
-Dfuzz.minimize=...`, with paths relative to support/fuzz, and `-Dfuzz.target=path` for the path target.

Fix the bug, or add a rule for a documented difference (see below). Then keep the minimized input in the inputs directory, under a name
which says what it is, with a line in `CoreFuzzTestInputs.txt` (or `PathFuzzTestInputs.txt`), and delete the `crash-` file. The inputs depend on the header format:
change `decode` and they change meaning.

## What it compares

`CoreFuzzTarget.check` builds the filter with `DefaultJsonLogFilterBuilder`, so the choice of class is fuzzed too: max string length,
max size (relative to the document), max path matches, anonymize and prune paths (from a list, or keys of the document), the three
messages, remove whitespace. The document is passed within a larger array (offset and padding), the output appended to existing content.

| Check | Input | Compares |
|---|---|---|
| `bytes-throws`, `chars-throws` | any | `process` does not throw |
| `bytes-false-wrote`, `chars-false-wrote` | any | after `false`, the output is unchanged |
| `valid-rejected` | valid | valid JSON is not rejected |
| `encoding` | valid | `byte[]` output is UTF-8, `char[]` output has no unpaired surrogate (README: a cut never splits a character) |
| `invalid-output` | valid | the output without max size is a single JSON value |
| `bytes-chars` | valid | `byte[]` and `char[]` input give the same output: exactly for ASCII, else see the rules |
| `general-class` | valid, no max size | the same as the most general class (`PathMaxSizeMaxStringLength…`), byte for byte |
| `max-size` | valid, max size | the rules of the directory tests (`MaxSizeRules`): a token prefix of the output without max size |
| `whitespace` | valid, no max size | the same tokens with and without remove whitespace (different code) |
| `pretty-printer`, `pretty-printed` | valid, no max size | the pretty printer keeps the tokens, and the filter gives the same tokens for the pretty-printed document |
| `jackson` | valid, no max size, no max path matches | the same tokens as `JacksonJsonLogFilterBuilder` |

Valid means: a single value which both of Jackson's parsers read with the same tokens, in valid UTF-8.

## Rules

A difference which a rule allows is counted, not reported (`tolerated` in the statistics). Documented behaviour:

- `bytes-chars`: `byte[]` input counts the max string length and the max size in bytes, `char[]` input in chars (README). With max size,
  no comparison (each is checked against its own output without max size); without, the strings may be cut at other points, and the
  count after the truncate message differs.
- `jackson`: the Jackson filters ignore max path matches (`JacksonJsonLogFilterBuilder`), and count the max string length in decoded
  characters (README). For a document with escapes or non-ASCII, or a non-ASCII truncate message, strings may be cut at other points and
  the counts are masked. Not run for a document with an unpaired surrogate escape: Jackson writes a replacement character.
- Not valid: Jackson's byte parser accepts NUL in some places (`3<NUL>`), which its char parser rejects, and JSON does not allow.

Bugs of the core filters found this way, all fixed (their inputs are in the inputs directory above):

1. **The last string was not truncated** with max size (`PathMaxSizeMaxStringLengthJsonFilter`), #346.
2. **Max string length 0 rejected a document which is a single string starting with a hex digit**, such as `"asd"`, #345.
3. **An invalid `\u` escape threw** with max string length, for example `{",n\uD8D\u"\"00e"}`, #345.
4. **Invalid UTF-8 or a lone low surrogate moved a cut out of the string**: the opening quote was cut away, and at an offset
   `process` threw, #348.

## The path target

`PathFuzzTarget.check` reads the same inputs. The header bytes which the core target does not read (19 to 23) give the path
configuration: request or response, validate or not, the whitespace strategy (none, `NEVER`, `ON_DEMAND`, `ALWAYS`), where the max size
is set (on the entry, on the processing, or on both, where the entry wins), and, from a generator seeded with them, one to three entries
with their matchers (none, empty, or prefixes) and states (none, disabled or enabled), and the path which is looked up; half end with an
entry for all paths. The entry which should be chosen gets the configuration of the core case, the other entries and the other direction
a decoy (prune `/*`, max string length 1). The messages are plain strings with quotes, backslashes, control and non-ASCII characters,
which the module escapes. The size passed to the module is the length of the document in bytes.

| Check | Input | Compares |
|---|---|---|
| `selection` | any | a filter only if an enabled entry for the direction matches the path; validating if asked to; removing whitespace when the strategy says so (`ALWAYS`, or `ON_DEMAND` over the max size) |
| `configuration` | any | the same result and output as the filter which the builder makes for the entry, with the messages escaped by Jackson, byte for byte |
| `bytes-throws`, `chars-throws`, `bytes-false-wrote`, `chars-false-wrote` | any | as for the core target, for the Jackson filters too |
| `validated-output` | any, validating | after `true`, the output is a single JSON value, in valid UTF-8 for `byte[]` |
| `validated-invalid` | any, validating, below the max size | a document which is not a single JSON value is rejected |
| `valid-rejected`, `encoding`, `invalid-output`, `bytes-chars` | valid | as for the core target (`bytes-chars` for ASCII only, without max size) |
| `max-size` | valid, over the max size | the max size rules, against the filter for a size below the max size: the Jackson filters with max size too |
| `validating-nonvalidating` | valid, below the max size, no max path matches | the same tokens from the validating (Jackson) and the non-validating (core) filter, with the rules of the `jackson` check |

Rules of the path target (see `PathFuzzTestInputs.txt` for examples):

- `validated-invalid`, `validated-output`: an empty document is accepted, with an empty output (an empty body). With max size, a
  validating filter reads the document only up to the max size: what follows is not validated, and the output may be empty when the
  max size is below the minimum.
- `validated-invalid`, `validated-output`: Jackson's byte parser accepts NUL in some places, and does not check all of UTF-8 (overlong
  encodings); the filter which passes the document through (`DefaultJacksonJsonFilter`) keeps them in the output.
- `encoding`, `bytes-chars`: Jackson's char generator writes an unpaired surrogate (which an escape gives) as it is, its byte generator
  escapes it.
- `selection`: the Jackson filters which write with a generator remove whitespace, also when the strategy does not ask for it.
- `configuration`: both filters get the same output buffer. On invalid input (an unterminated string), the core filters, which are for
  trusted JSON, can read beyond the document and copy what follows into the output, and then the size of the buffer decides whether
  they fail.

Bugs of the Jackson filters found this way:

5. **A truncated string with an unpaired surrogate** (from an escape such as `\uD83D`) was written as a raw value which the UTF-8
   generator rejected: a valid document was rejected as `byte[]`, #350. As `char[]` the surrogate stays unescaped, as the character
   generator writes it (the `encoding` rule). Until #350 is merged, a rule tolerates it (`valid-rejected: known bug`).

## Results

### The path target (2026-12-11)

| Run | Inputs | Valid | Findings |
|---|---|---|---|
| random 60 s, without #350 | 1.1 M | 29.1 % | bug 5 only |
| random 60 s and Jazzer 60 s, with #350 | 1.4 M and 0.25 M | 21.7 % and 21.3 % | none |

The two rows used different versions of `PathFuzzTarget.decode`: the second is the earlier run, before the entry for all paths was
added, so their shares of valid documents differ. Every check ran, and every filter class was chosen, the three Jackson classes with max size included, but
`JacksonMaxSizeJsonFilter` (max size without other options, validating) only about 500 times in the random inputs. Before that, the findings
were bugs of this harness (now fixed), and what the rules above now tolerate.

With jazzer-junit (2026-12-12), random 30 s and Jazzer 30 s from an empty corpus (seeded): 0.56 M and 0.13 M inputs, 29.1 % and
21.5 % valid, no findings.

### Baseline and clean runs of the core target (2026-12-10)

The test documents unchanged, with random configurations, gave many differences at first; all were explained by the rules above, by
bugs in this harness (now fixed), or by the bugs above. Then, with the rules, four cores:

| Run | Inputs | Valid | Findings |
|---|---|---|---|
| random, 300 s | 15.8 M | 36.7 % | bugs 1 to 3 only, then tolerated by rules |
| Jazzer, 120 s | 0.7 M | 27.7 % | bugs 1 to 3 only, then tolerated by rules |
| random 60 s and Jazzer 60 s, with #345 and #346 | 3.1 M and 0.3 M | 36.7 % and 29.0 % | bug 4 (Jazzer) |
| random 60 s and Jazzer 60 s, with #345, #346 and #348 | 3.1 M and 0.3 M | 36.7 % | none |

### The core target with jazzer-junit (2026-12-12)

| Run | Inputs | Valid | Findings |
|---|---|---|---|
| random, 60 s | 3.1 M | 36.7 % | none |
| Jazzer, 60 s, from an empty corpus (seeded) | 0.54 M | 21.3 % | none |
| Jazzer, 60 s, from that corpus | 0.41 M | 25.7 % | none |

## Not covered

- Max path matches has no reference: the Jackson filters ignore it, and the core classes share how they count matches.
- With escapes or non-ASCII in the document, the Jackson comparison allows a string to be cut anywhere, for the whole document.
- `complete` (the output with a max size larger than the output) is checked for `byte[]` only.
- `char[]` input is the `byte[]` input decoded, so it never has an unpaired surrogate as it is (only escaped), which a Java `String`
  can have.
- The metrics, documents over about 32 KB (Jazzer, the longest seed) or 64 KB (random), and messages other than the few in the targets.
- The path module's `ON_DEMAND` strategy removes whitespace only over the max size, and without a max size never (documented in #352),
  as the `selection` check expects. Matchers are prefixes only (`DefaultJsonFilterPathMatcherFactory`).
