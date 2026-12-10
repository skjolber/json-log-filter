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

Bugs of the core filters found this way. 1 to 3 are fixed, and their inputs are in `src/test/resources/fuzz`. 4 is fixed in #348,
which is open: until it is merged, the fuzzing can report it (`bytes-throws`).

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

## Not covered

- Max path matches has no reference: the Jackson filters ignore it, and the core classes share how they count matches.
- With escapes or non-ASCII in the document, the Jackson comparison allows a string to be cut anywhere, for the whole document.
- `complete` (the output with a max size larger than the output) is checked for `byte[]` only.
- `impl/path`, the metrics, documents over 40 KB (Jazzer, `-max_len`) or 64 KB (random), and messages other than the few in `CoreFuzzTarget`.
