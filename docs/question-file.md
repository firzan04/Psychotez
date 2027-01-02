# Question files

A question file brings questions that are ready to use, and the tests made of them. Add it in the library like a book. It is meant for material whose layout the app cannot read from a PDF, and for your own sets with pictures. The app never contains such a file, and this repository must not either.

## One file or a ZIP

- One JSON file is enough when there are no pictures.
- With pictures, put the JSON file and the pictures into one ZIP. Each picture is named by the SHA-256 of its bytes, such as `3f5a….webp`. WebP, PNG and JPEG work, up to 8 MB each.
- The same ZIP may hold PDF books, Excel files and correction packs too. The app takes JSON files first, then Excel, then PDF, so that books are read with their corrections. Files of other kinds are left alone.

## The JSON file

```json
{
  "v": 1, "kind": "questions", "id": "harbour",
  "title": {"en": "Harbour test", "id": "Tes pelabuhan"},
  "lang": "en", "numbers": "en", "shuffle": false, "stays": false,
  "sections": [{"code": "1", "title": {"en": "Tables", "id": "Tabel"}, "skill": "num.table", "seconds": 60, "instruction": "Choose one answer."}],
  "shared": [{"id": "t1", "blocks": [{"k": "table", "header": ["Pier", "Ships"], "rows": [["North", "4"], ["South", "9"]]}]}],
  "items": [{
    "printedId": "1", "sectionCode": "1", "lang": "en", "level": 2, "page": 0, "stimulusId": "t1",
    "body": {"stem": [{"k": "text", "runs": [{"t": "How many ships are in the south?"}]}],
             "response": {"k": "choice", "options": [{"id": "A", "blocks": [{"k": "text", "runs": [{"t": "4"}]}]}, {"id": "B", "blocks": [{"k": "text", "runs": [{"t": "9"}]}]}]}},
    "key": {"k": "choice", "ids": ["B"]},
    "explanation": [{"k": "text", "runs": [{"t": "The second row says 9."}]}]
  }],
  "tests": [{"id": "full", "title": {"en": "The whole test", "id": "Tes penuh"}, "clock": "SECTION",
             "sections": [{"title": {"en": "Tables", "id": "Tabel"}, "count": 1, "seconds": 60, "pick": "FIXED", "source": [{"sections": ["@1"]}]}]}]
}
```

| Part | Meaning |
| --- | --- |
| `id` | Up to 16 small letters and digits. A file with the same `id` replaces the earlier one, and what you answered stays |
| `lang`, `numbers` | The language of the texts, and the one that decides between 1.5 and 1,5. `en` or `id` |
| `shuffle` | Whether the options may be mixed |
| `stays` | `true` when the questions may not be passed on. Then only the model on the phone may explain them |
| `skill` | One of the skills in `core/importer/src/main/assets/catalogue.json`. A section with several skills leaves it out, and each question has a tag such as `"tags": ["skill:num.table"]` |
| `body`, `key` | The same shapes as in the app, see `Models.kt`: one or several options, numbers, cells, pairs, an order, a matrix, gaps |
| `also` in a `key` | Other answers that count. For one or several options a list of answers, such as `{"k": "choice", "ids": ["B"], "also": [["C"]]}`. For cells the tiles that look like a right one |
| `drawings` | Line drawings by the SHA-256 of their JSON, for `{"k": "fig", "asset": "<hash>", "alt": "…"}` |
| `pictures` | The size of each picture in points: `{"<hash>": {"w": 320, "h": 180}}` |
| `tests` | Packs, as in `core/session/src/main/assets/practice/packs.json`. In a source, `"@1"` is section 1 of this file, and the bank `"@"` is the whole file. Other banks and skills work too |

The tests stand at the top of Practise, under the title of the file. When the bank is removed in the library, they go with it.

## When a file is refused

The app checks everything before it saves anything: ids that come twice, a key that is no option, a skill or section that does not exist, a drawing that does not match its name. It then says that the file is damaged, and the log names the part, never a question. A picture that is missing does not stop the import. Its question waits under "To review" until the file is added again with the picture.

## Correction packs

A correction pack changes what the app reads from a PDF book. The one in `core/importer/src/main/assets/corrections.json` holds numbers and letters only. A pack with texts of a book is private: add it in the library, and never put it here.

```json
{
  "v": 2,
  "corrections": [{"source": "0123456789abcdef", "id": "1.05", "key": {"k": "choice", "ids": ["C"]}, "status": "CHECKED", "text": "The whole question.", "explain": "Why it is C.", "why": "TEXT_MENDED"}],
  "pairs": [{"a": "bank:1.05", "b": "bank:2.11", "same": true}],
  "words": {"0123456789abcdef": {"nnany": "many"}}
}
```

| Part | Meaning |
| --- | --- |
| `v` | Where two packs speak of one question, the higher number wins |
| `source` | The first 16 characters of the SHA-256 of the book |
| `id` | The printed number of a question, or of a text that several questions share |
| `status` | `CHECKED`: somebody has solved it, so it does not wait under "To review". `RETIRED`: it stays out of practice. `NEEDS_REVIEW`: it waits |
| `text`, `add` | The words of the question anew, or a lost sentence for its end. Drawings stay. A new line starts a paragraph |
| `explain`, `hideExplanation` | Another explanation, or none |
| `pairs` | Two questions that look alike, compared by somebody. With `same`, the id that comes first stays |
| `words` | Whole words that the file shows damaged, and how they should read |

A book that is already in the app is read again when a pack changes it. What you answered and decided stays.

## Text packs

A text pack lets questions be read in the other language. It finds every text by its own words, so one line serves each question that has it. A question is only shown in the other language when all of its texts are known. Otherwise it stays as the book has it.

```json
{
  "v": 1,
  "kind": "texts",
  "id": {"How many workers are needed?": "Berapa pekerja yang diperlukan?"},
  "en": {"Semua benar": "All are right"},
  "keep": ["PT Contoh"],
  "only": {"bank:1.05": {"Right": "Kanan"}}
}
```

| Part | Meaning |
| --- | --- |
| `id`, `en` | From an English text to the Indonesian one, and the other way round |
| `keep` | Texts that are the same in both languages, such as names and codes |
| `only` | The same words need another translation in one question or in one text that several questions share |
| `tested` | Skills that test words and may be read in the other language all the same. Questions of all others that test a language stay as they are |

Keys and saved answers never change, because only what one sees is translated. Translated texts of a book are as private as the book itself.
