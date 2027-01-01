# Disputed rows of the example corpus

`corpus/src/test/resources/corpus.jsonl` is never edited to make a test pass. A row changes only together with the
rule behind it, in the same pull request. A row that contradicts another row or a decision in
[LANGUAGE.md](LANGUAGE.md) is listed here and left out by its id in `CorpusTest`, which also checks that the row
still disagrees.

| Row | Query | Expected | Our answer | Reason |
|---|---|---|---|---|
| 82-25 | `um five kilometers to miles` | `unknown_word` | `syntax` at `um` | `um` is the ASCII spelling of the micrometer, which rows 52-18 and 56-23 require. The word is therefore known, and what is wrong is its place: a unit without a number cannot stand before a value. |
