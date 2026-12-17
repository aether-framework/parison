# Conversations for your game

The Dialogs module writes the conversations of a game: who says what, what the player can answer, and what follows.
This page is for the people who bring those conversations into a game, and for module authors who start from one.

## Exporting a conversation

A conversation has two exports. Both read the words from the Translation module. When they cannot read them, they
refuse to export, so a conversation never leaves Parison without its words.

| Export | For |
|---|---|
| `parison.dialog` (JSON) | A game or tool that reads conversations. It is lossless and stable: the same conversation always gives the same bytes. |
| Screenplay (Markdown) | People who read a conversation through or record it. It has one page for each language. |

### The JSON file

```json
{
  "format": "parison.dialog",
  "formatVersion": 1,
  "dataVersion": 1,
  "name": "Greeting at the gate",
  "dialog": { "key": "greeting", "cast": [ ... ], "nodes": [ ... ] },
  "languages": ["de", "en", "ja"],
  "aside": [],
  "untold": []
}
```

- `dialog` is the stored conversation. Its nodes come in the order people read them, then the nodes without a place,
  sorted by id; `aside` lists the ids of those.
- Every node carries its words:
  - a line has them under `text`;
  - each answer has them under its own `text`;
  - a node another module added has them under `texts`, by their full names.

  A text maps language tags to words.
- `untold` lists every text nobody has written, by node and place. Nothing is left out without a mention.
- A text whose node is gone stays under `loose`.
- The fields of every object are sorted. Read `formatVersion` first. A later version can add fields, so ignore the
  fields you do not know.

### The screenplay

Each language has its own page. On it, lines appear as speaker and words, and answers as a list with their conditions.
A jump names the step it leads to. A text that is missing in a language says so on the page; it does not leave a gap.
Texts that belong to no step shown on the page are listed under "Other texts" at the end.

## Starting from an example

An empty conversation offers three examples to its editors:

- a greeting at a gate;
- a quest with a condition and an effect;
- an inn whose topics jump back to a choice.

One click copies an example into the open conversation, with its cast and its words. The words are written in the
person's language, or in English when the example has no words in that language. Nothing exists before the click.

Each click makes one more copy, so copying twice gives two copies. When the answer is lost, Parison cannot tell
whether the copy arrived. It then asks the person to look at the conversation before copying again.

An agent or another tool copies an example with the action `core.dialog.copy_example`. It takes `dialog`, `example`
(`greeting`, `quest` or `hub`) and `language`. An unknown example copies nothing and says so.
