# Module: support/fuzz

Differential fuzzing of the core filters (`impl/core`), test code only: nothing here is published.

Everything runs as JUnit tests with `mvn test`, Jazzer through `jazzer-junit`.

## In the build

- `CoreFuzzTest` (Jazzer, regression mode) runs the inputs in `src/test/resources/com/github/skjolber/jsonfilter/fuzz/CoreFuzzTestInputs/check`:
  the bugs found here, and explained differences. Each must pass. They are described in `CoreFuzzTestInputs.txt` next to the directory,
  as Jazzer runs every file in it.
- `CoreFuzzRandomTest` runs 100,000 random inputs with a fixed seed.

## Fuzzing

From the repository root. `-am` builds the modules which the fuzz module tests, and `-Dtest` runs one test class of it:

```bash
# coverage guided, with Jazzer, for 10 minutes (default 5)
JAZZER_FUZZ=1 mvn test -pl support/fuzz -am -Dtest=CoreFuzzTest -Dsurefire.failIfNoSpecifiedTests=false -Djazzer.max_duration=10m
# random JSON-aware inputs (CoreFuzzInputs, no coverage guidance) for 600 seconds; -Dfuzz.seed=n, and -Dfuzz.mode=baseline for the
# test documents unchanged, with random configurations
mvn test -pl support/fuzz -am -Dtest='CoreFuzzRandomTest#fuzz' -Dsurefire.failIfNoSpecifiedTests=false -Dfuzz.duration=600
```

`support/fuzz/run-fuzz.sh 600` is a shorthand for both, half the time each, pinned to cores 0-3 (`run-fuzz.sh 600 jazzer`, `random` or
`baseline` for one; `CPUS`, `SEED` and `KEEP_GOING` in the environment).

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
```

These are `mvn test -pl support/fuzz -am -Dtest='CoreFuzzTriageTest#replay' -Dfuzz.replay=...` and `-Dtest='CoreFuzzTriageTest#minimize'
-Dfuzz.minimize=...`, with paths relative to support/fuzz.

Fix the bug, or add a rule for a documented difference (see below). Then keep the minimized input in the inputs directory, under a name
which says what it is, with a line in `CoreFuzzTestInputs.txt`, and delete the `crash-` file. The inputs depend on the header format:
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

## Results

### Baseline and clean runs (2026-12-10)

The test documents unchanged, with random configurations, gave many differences at first; all were explained by the rules above, by
bugs in this harness (now fixed), or by the bugs above. Then, with the rules, four cores:

| Run | Inputs | Valid | Findings |
|---|---|---|---|
| random, 300 s | 15.8 M | 36.7 % | bugs 1 to 3 only, then tolerated by rules |
| Jazzer, 120 s | 0.7 M | 27.7 % | bugs 1 to 3 only, then tolerated by rules |
| random 60 s and Jazzer 60 s, with #345 and #346 | 3.1 M and 0.3 M | 36.7 % and 29.0 % | bug 4 (Jazzer) |
| random 60 s and Jazzer 60 s, with #345, #346 and #348 | 3.1 M and 0.3 M | 36.7 % | none |

### With jazzer-junit (2026-12-12)

| Run | Inputs | Valid | Findings |
|---|---|---|---|
| random, 60 s | 3.1 M | 36.7 % | none |
| Jazzer, 60 s, from an empty corpus (seeded) | 0.54 M | 21.3 % | none |
| Jazzer, 60 s, from that corpus | 0.41 M | 25.7 % | none |

## Not covered

- Max path matches has no reference: the Jackson filters ignore it, and the core classes share how they count matches.
- With escapes or non-ASCII in the document, the Jackson comparison allows a string to be cut anywhere, for the whole document.
- `complete` (the output with a max size larger than the output) is checked for `byte[]` only.
- `impl/path`, the metrics, documents over about 32 KB (Jazzer, the longest seed) or 64 KB (random), and messages other than the few in
  `CoreFuzzTarget`.
