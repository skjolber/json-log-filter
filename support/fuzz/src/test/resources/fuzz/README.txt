Inputs of CoreFuzzTarget (a 24 byte header with the configuration, then the document, see CoreFuzzTarget.decode), which
CoreFuzzRegressionTest replays: each must pass. Print what one is, and which rules it passes by, with

  java -cp "target/test-classes:$(cat target/test.classpath)" com.github.skjolber.jsonfilter.fuzz.CoreFuzzInputs replay <file>

(the class path from run-fuzz.sh). Add fixed findings here, minimized (CoreFuzzInputs minimize <file>).

jackson-escaped-count.input
    The string " + 1": the count of a truncated string is masked only after the truncate message at the end of a string
    token, not wherever " + " and digits follow each other (as JsonNormalizer does), which Jackson's output had and the core
    output, with the escape, had not.
jackson-unpaired-surrogate.input
    The escapes \uDf3D\uDE00, two low surrogates: Jackson writes them as replacement characters, so the Jackson check does
    not run for documents with unpaired surrogates.
invalid-utf8-at-offset.input
    A string of 0x9B bytes, continuation bytes without a first byte, at offset 4 with max string length 12: the cut went back
    to before the range, and byte[] threw (fixed in #348).
invalid-unicode-escape.input
    {",n\uD8D\u"\"00e"} with max string length 0: the cut of the first string went back to the \u without hex digits
    before it, and the filters threw (fixed in #345).
max-size-last-string-truncated.input
    With max size, the last string which fits was not truncated to the max string length (fixed in #346).
max-string-length-zero-hex.input
    "asd" with max string length 0: a cut at the first character, a hex digit, read before the string (fixed in #345).
nul-byte-parser.input, nul-in-string.input
    3<NUL> and <NUL>[<NUL>"<NUL>"<NUL>]: Jackson's byte parser reads them, its char parser does not, and JSON does not allow NUL
    outside strings, or unescaped within them. A document is valid only if both parsers read the same tokens.
