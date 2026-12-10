# Module: support/fuzz

Differential fuzzing of the core filters (`impl/core`), test code only: nothing here is published.

## Running

```bash
# from repo root: random inputs, then Jazzer, half the time each (pinned to cores 0-3)
support/fuzz/run-fuzz.sh 600
support/fuzz/run-fuzz.sh 600 random      # or jazzer, or baseline: the test documents unchanged, with random configurations
```

Settings (environment): `CPUS`, `SEED` (random inputs), `CORPUS` (Jazzer), `KEEP_GOING` (Jazzer findings to go on to, default 10),
`FINDINGS` (default target/fuzz/findings).
The first run fetches Jazzer 0.30.0 from Maven Central into target/fuzz. `jazzer-junit` needs JUnit 5, so Jazzer runs standalone.

A finding is an input: a 24 byte header which any bytes decode to a configuration, followed by the document (`CoreFuzzTarget.decode`).
The random mode also writes a `.txt` which describes it, and saves the first three per signature (check and filter class). With the class
path which `run-fuzz.sh` writes (from support/fuzz):

```bash
CP="target/test-classes:$(cat target/test.classpath)"
java -cp "$CP" com.github.skjolber.jsonfilter.fuzz.CoreFuzzInputs replay <files>      # the signature, or ok, and the rules it passed by
java -cp "$CP" com.github.skjolber.jsonfilter.fuzz.CoreFuzzInputs minimize <file>     # delete chunks while the signature stays
```

`CoreFuzzRegressionTest`, part of `mvn test`, replays src/test/resources/fuzz (see the README.txt there) and runs 100,000 random inputs.
Add a finding there once it is fixed or explained. The inputs depend on the header format: change `decode` and they change meaning.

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

Known bugs of the core filters, each with a narrow rule and a test in `CoreFuzzRegressionTest` which fails once it is fixed (then
remove the rule):

1. **The last string is not truncated** (`PathMaxSizeMaxStringLengthJsonFilter`, `byte[]` and `char[]`). Max string length 15,
   anonymize `/a/c`, max size 43: `{"x":{"y":{"k":"abcdefghijklmnopqrstuvw"  ,"n":null}}}` gives
   `{"x":{"y":{"k":"abcdefghijklmnopqrstuvw"}}}`. In `skipObjectOrArrayMaxSizeMaxStringLength`, the truncated string followed by its
   whitespace does not fit, so the truncation is removed and the mark stays before the key; then `MaxSizeJsonFilter.markToLimit`
   finds that the raw string ends within the limit and keeps it. The anonymize branch guards against this ("so that neither the caller
   nor markToLimit(..) can include the raw value"); the truncation branch does not.
2. **Max string length 0 rejects a document which is a single string starting with a hex digit**: `"asd"` gives null, `"xyz"` passes.
   A cut at the first character makes `getStringAlignment` look for a `\u` before the string, outside the range: an exception at
   offset 0, and with an offset, a result which depends on the bytes before the range (`["asd"]` after `\u` is rejected too).
3. **An invalid `\u` escape throws** instead of returning false, with max string length: max string length 0 and
   `{",n\uD8D\u"\"00e"}` throw `IndexOutOfBoundsException` for `byte[]` and `char[]`. The alignment of a cut goes back to a `\u` before
   the string, which gives overlapping ranges. The document is not valid JSON.

## Results

### Baseline and clean runs (2026-12-10)

The test documents unchanged, with random configurations, gave many differences at first; all were explained by the rules above, by
bugs in this harness (now fixed), or by the known bugs. Then, with the rules, four cores:

| Run | Inputs | Valid | Findings |
|---|---|---|---|
| random, 300 s | 15.8 M | 36.7 % | the known bugs only (counted) |
| Jazzer, 120 s | 0.7 M | 27.7 % | the known bugs only (counted) |

## Not covered

- Max path matches has no reference: the Jackson filters ignore it, and the core classes share how they count matches.
- With escapes or non-ASCII in the document, the Jackson comparison allows a string to be cut anywhere, for the whole document.
- `complete` (the output with a max size larger than the output) is checked for `byte[]` only.
- `impl/path`, the metrics, documents over 40 KB (Jazzer, `-max_len`) or 64 KB (random), and messages other than the few in `CoreFuzzTarget`.
- `AbstractJsonFilterSymmetryAssertion` (support/test) compares an output with itself in four places, so those symmetry checks of the
  directory tests never fail. Fixed, six core tests fail on one document: the test's pretty printer writes `` as ``.
  With the hex case of escapes also ignored, the core, Jackson and path tests pass. Not changed here.
