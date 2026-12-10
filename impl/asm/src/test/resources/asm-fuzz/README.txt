Inputs of AsmFuzzTarget (a 24 byte header with the filter configuration, then the document) which AsmFuzzRegressionTest
replays: findings of the fuzzer, once fixed, and inputs which found bugs planted in the assembly that the other tests miss.
Files ending in .txt are not inputs.

escaped-key-any-path.input  a key whose first character is escaped, which an any-path name (//key3) matches once decoded
escaped-key-path.input      the same for a path name (/key1)
