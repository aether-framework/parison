# The cutscene module and what it offers your module

The Cutscenes module (`core.cutscene`, `parison-core-modules/parison-module-cutscene`) holds the scenes of a game: who
walks where, who says what and what changes. A scene is a list of steps, each with its own kind, and every line of text
in it is a row of the Translation module that belongs to the scene. This page is for the author of a module that works
next to it: a module that adds steps of its own, an engine add-on that exports scenes in the engine's format, or a
module that only reads scenes. Its types live in the API module `parison-module-cutscene-api`, in `CutsceneApi`.

## What a project holds

| Document type | What it is | How many? |
|---|---|---|
| `CutsceneApi.SCENE` | One scene: its export key, the map it happens on, the trigger, the cast and the steps | many |
| `CutsceneApi.SETTINGS` | The project's settings for scenes: who stands in for the player, the size of the picture | one |

## Reading scenes

A scene is the record `Scene`: `key()`, `map()`, `trigger()`, `cast()` and `steps()`. A `SceneStep` has its `id()`, its
`payload()` (the step's kind and data, `ContributedPayload`), when it starts (`start()`, with or after another step),
an own `length()` where there is one, and the author's `note()`. Read them from any server code that has the project's
documents:

```java
final List<ProjectDocument<Scene>> scenes = call.documents().documents(CutsceneApi.SCENE);
```

`call.documents()` holds what the person the code runs for may read; a scene they may not read is in no list. Read a
step's data through the type of its kind, such as `step.read(CoreSteps.WAIT)` in an exporter. What a scene means when it
plays (when a step starts, how long a line is read, the ways through the scene) is worked out by the module and is not
part of the API; read the stored scene and the export instead.

Words are never inside the scene. A line holds the key of its Translation row, so a scene can be translated and
checked like any other text. Never write that key by hand; the module's actions and tools create the row.

## Adding steps: `CutsceneApi.STEP_KINDS`

A module that has something to happen in a scene contributes a `StepKind`:

```java
module.integration(cutscene, () -> new IntegrationSpec()
        .contribute(CutsceneApi.STEP_KINDS, GiveItem.kind()));
```

A kind names its data type (`StepType<D>`), its title in every language, how long it takes, what it changes in the
game's memory and how its form looks. Parison's own steps are built the same way, so a kind of yours is listed, saved,
exported and checked like theirs. The `StepKind` JavaDoc carries a complete compiled example, `GiveItem` and `CoinToss`.
A step that flashes says so (`Flashes`), so the check can count it with the rest.

## Exporting: `CutsceneApi.FORMATS` and `CutsceneApi.EXPORTS`

An engine add-on contributes a `SceneFormat`: it tells which features of a scene it can play (`SceneTarget`), may refuse
a scene it cannot write and says which steps are the reason, and writes the files from an `ExportedScene`, which already
holds the steps in the order they play, the cast, and the texts of every language. A format never reads the stored
scene and never sees a document id.

Parison offers every format of the project as the service `CutsceneApi.EXPORTS`, and the open format
`parison-scene` is always there, first. The action `core.cutscene/export@1` (`SceneExportAction.EXPORT`) is what the
browser's "Export" and agents call:

| Input | Meaning |
|---|---|
| `scene` | The id of the scene |
| `format` | The name of the format; the open format if left out |
| `flashing` | The yes to the flashing of the scene |

The scene is checked first. A scene that flashes is written only when `flashing` carries the answer to exactly the
flashing the check found now (it comes back in a refusal), so a yes given earlier never covers a scene that changed.
A format refuses only what it cannot write. Everything else the check found goes into the open format's files as
problems, so nothing is dropped without a word.

## Agents

The module gives the project's agents three tools, declared in `SceneAgent` and named in `SceneAgents`:

| Tool | What it does |
|---|---|
| `scenes_read` | Lists the scenes with their ids, keys, number of steps and version, or reads one: cast, steps in order and every problem the check finds in it |
| `scene_steps_remove` | Takes steps out of one scene; refuses while a step that stays starts with, after or inside one that goes |
| `scene_steps_move` | Moves one step after another step, or to the start |

Every tool that changes a scene takes the `version` `scenes_read` returned and refuses with nothing written when the
scene has another version now; the answer carries the new version for the next change. The tools see and change only
the scenes of the person the agent works for, and they change the order and number of steps only: no tool writes a
text, so the words in a scene are always the person's own. Whether a change is stored at once or waits as a suggestion
is decided by Parison for every agent, by the connection's mode and the project's policy.

A module with its own agent tools that touch scenes does the same: read the version, refuse a stale one, and write
the change with the steps as read as the base, as `StepChange` does.

## What's new

The module's release notes are `CutsceneReleases`: one method per release, newest first, every text in English, German
and Japanese. [What's new](whats-new.md) describes the shape.
