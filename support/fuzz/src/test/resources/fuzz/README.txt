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
known-bug-last-string-not-truncated.input
    A known bug (see AGENTS.md): with max size, the last string which fits is not truncated to the max string length.
nul-byte-parser.input, nul-in-string.input
    3<NUL> and <NUL>[<NUL>"<NUL>"<NUL>]: Jackson's byte parser reads them, its char parser does not, and JSON does not allow NUL
    outside strings, or unescaped within them. A document is valid only if both parsers read the same tokens.
