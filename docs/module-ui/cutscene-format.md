# The open format of scenes

Every scene of the Cutscenes module can leave Parison as plain JSON, for any engine. The format is called
`parison-scene`. It writes each step as Parison stores it, with what the step changes spelled out, and puts the words
of every language beside it. An engine module may offer its own format as well (see `SceneFormat` and `SceneTarget`
in `cutscene-api`); the open format stays the way out when an engine's format refuses a scene.

## Exporting a scene

In the scene editor, open **About this scene** (the settings button beside the scene's name) and choose a format under
**Export**. The open format comes first, then every format the project's modules offer. The download is a ZIP:

```
festival_opening-parison-scene.zip
  scene.json
  strings/en.json
  strings/de.json
```

What happens on the way, in words, never silently:

- **Refused.** The open format refuses only a line nobody in the cast says and a step that needs a place and has none.
  An engine's format refuses what its target does not play. The editor names the steps, with a button that goes to
  each, and offers the open format when the refusal names it.
- **Strong flashing.** A scene that flashes more than three times a second, or with saturated red, can trigger
  seizures (WCAG 2.2, success criterion 2.3.1, *Three Flashes or Below Threshold*). The export asks for a conscious
  yes first. The yes is kept for exactly that flashing: when the scene's flashing changes, the editor asks again.
  Parison never calls a scene safe; pictures made elsewhere are not measured.
- **Missing or unknown.** A text without words, a kind of step no module knows, a change only its engine knows and a
  step no path plays are written anyway and listed under `problems`. The editor shows that list after the download.

Agents run the same export through the actions `core.cutscene/export@1` and `core.cutscene/export_formats@1`.

## The JSON Schemas

Two JSON Schemas (draft 2020-12) describe the files. They are reading help: Parison does not need them to read or
write, and they say no more than its tests check against every export. They live in the module's jar beside the format:

| File | Resource | `$id` |
|---|---|---|
| `scene.json` | `de/splatgames/parison/cutscene/export/scene.schema.json` | `urn:parison:schema:cutscene-scene:1` |
| `strings/<language>.json` | `de/splatgames/parison/cutscene/export/strings.schema.json` | `urn:parison:schema:cutscene-strings:1` |

Within version 1, fields and kinds are only added. A reader keeps going past fields it does not know; whatever
changes the meaning gets a new name in `requires`.

## scene.json

| Field | What it holds |
|---|---|
| `format` | Always `parison.scene`. |
| `version` | The version of the format, `1`. |
| `scene` | The scene's document `id`, its `name`, and under `stored` everything stored but the steps: key, map, trigger, world, skippable, depth, cast. |
| `cast` | Who plays: `id` as steps name them, the `key` of their character, and `start` where they stand when the scene begins, if that is known. |
| `keys` | The keys of `flags` and `variables` by their id, for engines that name them in plain text. |
| `steps` | The steps in reading order (see below). |
| `lost` | Steps that lie where no path leads, so they never play. Each keeps its `in`. |
| `problems` | What the check found and what the export noticed (see below). |
| `adds` | The kinds of steps that come from other modules, such as `acme.shop:give`. |
| `requires` | What the scene needs beyond plain steps: `conditions`, `timing`, `outcomes`, and later names. Refuse the file when you do not know one. |
| `flashing` | Present when somebody confirmed strong flashing; `confirmed` holds the yes. |

### A step

| Field | What it holds |
|---|---|
| `id` | Unique in the scene. |
| `in` | Only under `lost`: the step or answer it lies in. |
| `when` | A condition; when it is not true, the step is over and changes nothing. |
| `start` | When it starts: `with` another step, `after` another step, and a `delay` in milliseconds. Missing: after the step before. |
| `length` | How long it lasts in milliseconds, when that is set. |
| `holds` | `false` when the steps after it do not wait for it. |
| `note` | The author's note. |
| `kind` | The kind, such as `core.cutscene:walk`. |
| `version` | The version of the kind's data; every kind versions its data on its own. |
| `data` | The kind's own data as its module stores it. |
| `texts` | The step's texts by name; each value is a key in `strings/<language>.json`. |
| `changes` | What it changes when it ends, or `"unknown"` when only the engine of its kind knows. |
| `outcomes` | The answers of a choice or the ways of an if. |

A change has one of `world` (a change of the game: `set` is `flag`, `variable`, `input`, `time` or `fact`), `placed`
with `at`, `turned` with `facing` or `toward`, `left`, or `map`. A spot names how it is meant (`at` is `place`, `cell`,
`free` or `near`) and, under `on`, where it lies when Parison knows: `map`, `x`, `y`, `cell`, `place`, `layer`. Intent
is the truth: a walk *near* the player is near the player, wherever the player stands.

### An outcome

| Field | What it holds |
|---|---|
| `id` | Unique in its step. |
| `when` | Offered only when this condition is true; for an if, the first true way is taken. |
| `text` | The key of the answer's words. |
| `changes` | What choosing it changes. |
| `steps` | The steps it plays before the scene goes on below the step. |

A condition is `all`, `any` or `not` of others, or a `term` such as `core.world/flag` about a `subject` (`this`,
`here`, `player` or a character) with its `params`.

### A problem

| Field | What it holds |
|---|---|
| `code` | `text-missing`, `kind-unknown`, `changes-unknown`, `step-lost`, or a code of the check. |
| `severity` | `error`, `warning` or `info`. |
| `steps` | The ids of the steps it is about. |
| `place` | Where in the scene the check found it. |
| `message` | The words in `en`, `de` and `ja`. |

Problems never block an export; they tell what a reader would otherwise miss.

## strings/&lt;language&gt;.json

One file per language, the words by text key: `{"festival_opening.step.e.answer.yes": "Gladly!"}`. A key without
words in a language is left out of that file; when no language has words for it, `problems` says `text-missing`.
