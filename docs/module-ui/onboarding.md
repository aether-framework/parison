# Onboarding: activities, illustrations and questions

When a person enters a project, Parison asks who they are there and what they do, then sets the project up for them:
the areas they work in open first, their work comes first, their language is known, their documents are pinned.
Onboarding never explains the interface. Every module takes part the same way, through declarations on the server and
contributions to the shell's slot `shell/onboarding@1`. The shell owns the screens, the order and the motion; a module
supplies words, pictures and questions.

This page uses a map editor (`acme.tilemap`), a dialogue editor (`acme.dialogue`) and a characters module
(`acme.npc`) as examples.

## What the person sees

1. **What do you do here?** The activities of every module the project uses, as cards, preselected from the person's
   earlier choice, what the person who added them (or their team) suggested, or what they chose in the project they
   worked in last.
2. **Which language?** Only when a chosen activity is done in one language at a time and the project leaves the answer
   open. Such work is done in a language the game is translated into, so the source is not offered; a project with
   one such language answers it, and one with none asks nothing. An activity done in the source language is answered
   by the project's source and never asked. A viewer is asked a reading language, any of the project's, only when it
   has several.
3. **One step per module** whose questions fit the chosen activities, its questions grouped, and at most one page of
   its own.
4. **This is how the project is set up for you**: the real result, then the project.

"Later" is on every question step, and "How I work here" changes everything afterwards: it shows the same preferences
the questions write, and "Go through the questions again" there runs the whole flow once more. "Later" on the first
step leaves everything open, as before onboarding; on a later step it skips that step, and the project's start page
asks once more, quietly, for what was left. Answers to questions are stored only when the person starts: a person who
leaves halfway has changed nothing the shell asked. A module page stores what it learns itself, with `usePreference`,
as soon as the person answers it there.

The same flow follows when someone creates a project through "Create project": after the project's name, what the game
holds (one card per installed module, with the module's `coverIllustration`) and its languages, every activity of the
chosen modules starts chosen, because whoever creates a project usually does all of it at first.

Only one scene moves at a time: the one on the card that has the focus, otherwise the one chosen last. One control on
the page pauses every scene and the background together, and a person who asked their system for less motion sees
each scene's still frame.

## On the server: activities and illustrations

Activities are declared in `define` (see `ActivitySpec`). Two declarations matter for onboarding:

```java
module.activity("write-dialogue")
        .displayName("Write dialogue")
        .displayName("de", "Dialoge schreiben")
        .description("Write what the characters say, in the game's source language")
        .areas(CONVERSATION)
        .inSourceLanguage();
```

- `inSourceLanguage()` says the work is done in the project's source language. Parison takes the source as the
  person's language instead of asking. It excludes `perLanguage()`.
- `illustration(name)` gives the activity's card a picture. Use it where the name alone can be read more than one way.

Illustrations are module assets of their own, declared once and named wherever they are shown:

```java
module.illustration("place-objects")
        .pointTo("spawn-tile")
        .click()
        .layerIn("spawn-point")
        .still()
        .hold(1500);
module.illustration("letter-signs");          // a still picture
module.coverIllustration("tilemap");          // the module's card where a project's modules are chosen
```

The picture is `src/main/resources/META-INF/parison/illustrations/<name>.svg`. Steps make it a scene.

### The picture

A plain SVG of shapes, at most 24 KiB, with a `viewBox`. Every shape sits in a color layer, and every layer a scene
moves has a name:

```xml
<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 160 100">
  <g data-layer="wash"><rect x="8" y="8" width="144" height="84" rx="8" fill="#000" opacity="0.16"/></g>
  <g data-layer="ink" data-scene="spawn-tile"><rect x="80.75" y="40.75" width="30.5" height="20.5" rx="2.25"
      fill="none" stroke="#000" stroke-width="1.5" opacity="0.85"/></g>
  <g data-layer="accent" data-scene="spawn-point"><circle cx="96" cy="51" r="6" fill="#000"/></g>
</svg>
```

- `data-layer="ink"` is the foreground and lines, `accent` what the picture is about (drawn in your module's color),
  `wash` a quiet tint behind. Parison replaces every `fill` and `stroke` except `none` with the role's color for the
  light or dark theme, so draw in any color; shades come from `opacity`. Because every shape of a layer takes the same
  color, a white shape cannot cut a hole: draw the hole into the path (`fill-rule="evenodd"`) instead.
- `data-scene="..."` names a layer a step moves.
- Allowed: `svg`, `g`, `defs`, `path`, `rect`, `circle`, `ellipse`, `line`, `polyline`, `polygon`, `clipPath`, `mask`,
  and `title`/`desc` (dropped). Not allowed: text of any kind, `use`, `symbol`, `image`, `a`, `style`, `script`,
  `foreignObject`, gradients, filters, every animation element, `href`, `class`, `style` attributes, event handlers,
  other `data-` attributes, foreign namespaces, document type declarations. `url(#id)` may point into the file.
- No words: the picture serves every language, and the card's text is its content and accessible name.

The server refuses a module whose picture breaks a rule, with the reason. Check it in your own tests:

```java
final Map<String, Illustration> illustrations = ModuleTester.of(TilemapModule.class).illustrations();
```

### The scene

A scene is a short sequence of the shell's motions, played while the card is chosen or focused, then from the start
again. The module never animates anything itself.

| Step | What happens | Time |
|---|---|---|
| `pointTo(layer)` | the pointer moves to the middle of the layer; it appears with the first such step | 600 ms |
| `click()` | the pointer presses where it is; needs a `pointTo` before it | 300 ms |
| `layerIn(layer)` / `layerOut(layer)` | the layer appears or disappears | 400 ms |
| `swap(from, to)` | `from` disappears while `to` appears in its place | 500 ms |
| `hold(ms)` | nothing moves, 100 to 4000 ms | yours |
| `still()` | marks the frame shown before playing, while paused, and for people who asked for less motion | 0 ms |

A layer whose first step lets it appear starts hidden. A scene has at most 24 steps and lasts at most 12 seconds per
pass. On a step with several cards only one scene plays at a time: the card under the pointer, else the focused one,
else the one chosen last, else the first card with a scene; the others show their still frame, and so does a live
demo whose card is scrolled out of sight.

### Drawing in Parison's style

Every module's pictures sit side by side on the same step, so they share one style. Parison's own pictures follow
it, and yours should too; the Translation module (`parison-core-modules/parison-module-translation`) ships complete
examples under `src/main/resources/META-INF/parison/illustrations/`.

**What a picture shows.** A calm diagram of the work itself, as your module's view shows it: panes, rows, cells and
cards, with text drawn as rounded bars. Not a scene with people, objects in perspective or decoration; an outline of a
portrait (a circle over a shoulder arc) is as far as figures go. One subject per picture, and it is the thing the
activity changes: the cell that gets its translation, the line that gets its speaker.

**The canvas.** `viewBox="0 0 160 100"`. The ground is one wash rectangle `x="8" y="8" width="144" height="84"
rx="8"` at `opacity="0.16"`, the strength of a module tile. Everything else stays inside it with at least 8 units to
spare, on a 2-unit grid; rows are 16 units high with 4 units between them.

| Role | What | How |
|---|---|---|
| `wash` | the ground, and nothing else | the one rectangle above |
| `ink`, `opacity="0.07"` | filled panes and cells, like a muted area of your view | `rx="4"` for cells, `rx="5"` for panes |
| `ink`, `opacity="0.5"` | outlines of cells, fields, buttons and cards | `stroke-width="1.5"`, `fill="none"` |
| `ink`, `opacity="0.85"` | text that is already there | bars `height="4" rx="2"`; a secondary line `0.6` |
| `ink` dashed, `opacity="0.5"` | something empty that waits for the activity | `stroke-dasharray="3 3"` |
| `accent`, full strength | the subject and what the activity produces | bars, outlines at `1.5`, dots |
| `accent`, `opacity="0.14"` | a band that marks the subject's row in a still picture | at most one |

- Strokes are `1.5` everywhere, round caps and joins on open paths. Place a 1.5 outline on the quarter (`x="88.75"`
  for a cell at 88) so it stays crisp.
- Accent is spent once: one subject in one color. Everything that is merely there is ink.
- Lengths of bars vary (between 16 and 72 units) so a column reads as text, not as a pattern; a column of short
  squares (`4 × 4`, 3 apart) stands for a script that is not Latin.
- No words, digits, icons of the interface or state colors: green, red and the other state colors are the shell's,
  and a picture only has ink, accent and wash.

**How motion reads.** A scene tells one change, cause first, then its effect:

1. `pointTo` the thing a person acts on (an empty cell, a button, a name), then `click`.
2. The effect appears where it lands: `layerIn` for something new, `swap` for something that changes, such as a
   dashed outline becoming a solid accent one. Draw both states of a changing thing in the same place.
3. `still()` right after the effect, so the still frame (shown before playing, while paused and under reduced motion)
   is the finished result, and a `hold` of 1500 to 2000 ms on it.

Keep a pass between 3 and 5 seconds and use no more than five motions. After a `click()` Parison moves the pointer
aside, down and to the right, and the still frame shows no pointer, so the result stays visible; draw the result
where the click lands or beside it, not further down and to the right. Name scene layers after what they are
(`cell-open`, `cell-done`, `draft`), not after their motion.

**Light and dark.** You draw one file. Parison colors ink with the text color and accent and wash with your module's
identity color, for the theme in use; opacity gives the shades. Look at both themes before you ship: a shade under
`0.05` disappears by night, and two ink shades closer than `0.2` read as one.

## Live demos: the real view at work

An illustration is a diagram of the work. A **live demo** is the work itself: Parison renders your real view on the
card, against demo data, and plays a short script on it: the pointer goes to the real control, presses it, and the
real result appears. It is always current with your interface, in the person's language and theme, and needs no
asset. Where it can run, it takes the illustration's place on the card; the illustration stays the picture
everywhere else.

### Naming it

An activity names its demo in Java beside its illustration; the illustration is required with a demo, because it is
what people see where the demo cannot run:

```java
module.activity("keep-cast")
        .displayName("Keep the cast")
        .areas(CAST)
        .illustration("keep-cast")
        .demo("link-speaker");
```

Only the name's form is checked there (a lower-case letter, then up to 47 lower-case letters, digits or hyphens): the
demo is browser code. A choice's option names one the same way, with `demo: "branching"` beside `illustration`.

### Contributing it

The demo is a contribution to `shell/demo@1` whose id is that name. The NPC module gives Mira her speaker in its real
cast editor (`src/demo.ts`):

```ts
import { contribute, demo, demoDocument } from "@parison/module-sdk";

const speakerOfMira = (language: string) =>
  messages.translate("cast.fieldOf", { field: messages.translate("cast.speaker", undefined, language), name: "Mira" }, language);

export const linkSpeakerDemo = contribute("shell/demo@1", "link-speaker", {
  load: async () => (await import("./CastEditor.tsx")).CastEditor,
  document: demoDocument(CAST, { characters: [{ id: BRAM, name: "Bram", speaker: "BRAM" }, { id: MIRA, name: "Mira" }] }, "Harbor"),
  size: { width: 720, height: 450 },
  steps: [
    demo.pointTo(demo.role("textbox", speakerOfMira)),
    demo.click(),
    demo.type(() => "MIRA"),
    demo.still(),
    demo.hold(1800),
  ],
});
```

List it in your definition's `contributions`, as any contribution. A dialogue editor shows a reply being added under
a line the same way, with `document: demoDocument(DIALOGUE, tree)` and a `pointTo` on its real "Add reply" button.

- **`load`** returns the component that renders your real view, loaded only when the demo shows.
- **`document`** makes it a document view on that content: `useDocument` works as in the editor. Without one, the
  component renders like a place; `documents` puts more documents into the demo project for it to read.
- **Demo data** comes from a demo host Parison gives every pass: `documents`, `preferences` (by namespace),
  `projectLanguages`, `workingLanguage`, `personActivities` and `role` seed it. Nothing reaches the server: documents,
  preferences, toasts and confirmations stay in the demo, and each pass starts from your data again.
- **`size`** is the frame's natural size in CSS pixels (240 to 1440 each way, 720 × 450 by default), at which your
  view lays itself out before Parison scales it into the card. Keep the card's 16:10.
- **`zoom`** (1 to 3) lets the card look into the frame: at 2 it shows a quarter of it, twice as large, and follows
  the pointer like a camera, ending on the result. Use it for a view with panes whose changing control would be too
  small to read in a card.

### The script

| Step | What happens | Time |
|---|---|---|
| `demo.pointTo(target)` | the drawn pointer moves to the middle of a real element; the first one fades it in | 600 ms |
| `demo.click()` / `demo.click(2)` | presses the pointer and clicks the element with real pointer and mouse events, or double-clicks it | 300 ms |
| `demo.type(text)` | writes text into the field under the pointer, one character after another, as input events | 1200 ms |
| `demo.press("Enter")` | presses Enter, Escape or Tab in the field under the pointer | 300 ms |
| `demo.hold(ms)` | nothing moves, 100 to 4000 ms | yours |
| `demo.still()` | marks the still frame | 0 ms |

At most 24 steps and 12 seconds a pass; `click`, `type` and `press` need a `pointTo` before them.

**Targets** are found the way a person reads the screen: `demo.role("button", "cast.add")` is an element of that role
whose accessible name is the text of that key of your messages in the person's language, so the script follows your
labels and their translations. An element whose name is exactly the text wins, else the first whose name starts with
it and a space (a button that goes on with a shortcut hint). For a name with values, pass a function of the language,
as above. For what has no name, such as an empty cell, put `data-demo="<marker>"` on it and use
`demo.marker("harbor.gate@de")`; a marker may also be a function of the language. Elements hidden with `aria-hidden`
do not count.

Demo data is the same in every language; write texts the demo types as functions (`() => "MIRA"`) and keep names in
it that read in any language.

### What Parison does with it

- It renders the frame `inert` and hidden from assistive technology, with pointer events off: nobody can focus or
  operate it, and the card's words describe it. Clicks the script sends stay in the frame: they never submit a form
  around it, follow a link or change the card's own choice.
- One demo plays at a time, by the same rule as scenes: the card under the pointer or focus, else the one chosen
  last, else the first (on the page of news, the card under the pointer or focus, else the first). The others show their **still frame**: the steps up to
  `still()` (or all of them) run at once, hidden, and the real result shows without a pointer. While playing, a pass
  ends, the view mounts afresh and plays again.
- The page's pause control stops the demo on its still frame; for people who asked for less motion only the still
  frame is ever shown.
- The illustration shows instead when your module is not enabled in the project or its UI has not loaded, when the
  demo breaks a rule, its component does not load within 5 seconds, a target is not found within 2 seconds, the view
  throws, or a pass takes far longer than it should. A failed demo keeps its illustration until the page loads again.
- Your demo is part of your bundle and may import `@parison/module-sdk` only: the build refuses
  `@parison/module-sdk/host` and `@parison/module-sdk/testing`, as for any module code.

### Testing it

`renderDemo` in `@parison/module-sdk/testing` renders the demo on the same demo host, checks it by the same rules and
plays the script with the same player, without waiting on the wall clock:

```ts
const run = await renderDemo(definition, "link-speaker", { language: "de" });
await run.play();
expect(run.queryByText("Kein Sprecher")).toBeNull();
expect(run.content()).toMatchObject({ characters: [{ name: "Bram" }, { name: "Mira", speaker: "MIRA" }] });
```

Run it in each of your languages: a renamed label makes `play()` fail with the step that found nothing. `run.play("still")`
plays up to the still frame, `run.pointer` lists where the pointer went, and `run.host.server` shows that nothing but
your demo data was there. The NPC module's `src/demo.test.tsx` is a complete example.

## In the browser: questions, pages and setups

Contributions go to `shell/onboarding@1`, like any slot. Each names the module's own activities it applies to.

### A question

A question is stored in one of the module's own preferences, the same one "How I work here" shows. The NPC module
asks which casts a person looks after and pins them:

```ts
export const preferences = definePreferences("acme.npc", {
  myCasts: preference.documents({ scope: "project", label: "prefs.myCasts" }),
  missingFirst: preference.boolean({ scope: "project", label: "prefs.missingFirst", description: "prefs.missingFirstHint" }),
});

export const myCastsQuestion = contribute("shell/onboarding@1", "my-casts", {
  kind: "question",
  when: { activities: ["keep-cast"] },
  title: "onboarding.casts",
  description: "onboarding.castsHint",
  preference: preferences.myCasts,
  input: { type: "documents", documentTypes: ["cast"], pin: true },
});
```

Inputs: `choice` (one option, or several with `multiple: true` for an array preference), `documents` (with `pin` for
documents the person lands with), `boolean`. A choice's options are given or loaded; each may name an illustration:

```ts
contribute("shell/onboarding@1", "style", {
  kind: "question",
  when: { activities: ["write-dialogue"] },
  title: "onboarding.style",
  preference: preferences.style,
  input: {
    type: "choice",
    options: [
      { value: "branching", label: "onboarding.branching", illustration: "branching" },
      { value: "linear", label: "onboarding.linear", illustration: "linear" },
    ],
  },
  propose: (known) => (known.activities.includes("acme.dialogue:voice-lines") ? "linear" : undefined),
});
```

`propose` preselects an answer from what is known; nothing is applied without the person seeing it. `when.roles`
narrows a question to `EDITOR`, `ADMIN` or `OWNER`; viewers are never asked a module's questions.

### A page

For what a question cannot ask: `{ kind: "page", when, title, load }`. The page gets `projectId`, the module's chosen
activities, `reducedMotion` and `done`; it saves with `usePreference(ref, props.projectId)` and calls `done`. At most
one page per module is shown, after its questions.

### A setup

A one-time action after the person starts, on the module's own data only:

```ts
export const missingFirstSetup = contribute("shell/onboarding@1", "missing-first", {
  kind: "setup",
  when: { activities: ["keep-cast"] },
  run: async ({ setPreference }) => {
    await setPreference(preferences.missingFirst, true);
  },
});
```

Each setup has 5 seconds and fails alone; writing another module's preference fails it, and so does writing after
its time is up. A setup runs when its condition holds for what the person chose on this pass: when a module is
turned on later and the person chooses only its activities, the setups of the activities they chose before do not run
again.

### The rules the shell applies

- Modules in the project's order, each module's contributions in the order its definition lists them; `order` plays
  no part.
- Each preference is asked once per module; a later question for the same preference is left out.
- A contribution that breaks a rule (an activity the module does not declare, a preference of another namespace, an
  illustration the module does not declare) is left out and listed with its reason; one of an unknown `kind` is
  ignored, so newer modules keep working on older shells.
- When a module is turned on later, the next entry asks only about its new activities and modules not asked before.

## Testing it

`renderOnboarding` in `@parison/module-sdk/testing` runs the shell's real rules against the fake host:

```ts
const run = await renderOnboarding({
  modules: [{ definition, activities: [{ id: "keep-cast", illustration: "keep-cast", areas: ["cast"] }], documents: [{ name: "cast" }] }],
  documents: [{ id: HARBOR, module: "acme.npc", type: "cast", name: "Harbor", content: { characters: [] } }],
});
run.choose(["acme.npc:keep-cast"]);
const [casts] = await run.questions();
run.answer(casts.key, [HARBOR]);
const result = await run.finish();
expect(result.setup.pins).toEqual([HARBOR]);
expect(result.setups).toEqual([{ key: "acme.npc:missing-first", outcome: "done" }]);
```

`run.steps`, `run.language`, `run.plan` and `run.skipped` show what the shell would show; `run.page(module)` renders a
page with Testing Library. The NPC module's `src/onboarding.test.tsx` is a complete example.
