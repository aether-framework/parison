# States and progress

People open Parison with one question: what is left for me to do? Every module answers it the same way, with the
same icons, the same colors and the same progress bar. Then a person who knows one module can read another module's
work at a glance, and a lead can compare both side by side. The kit gives your module the shape; your module gives it
the words.

All of it comes from `@parison/ui`.

## The five generic states

Each piece of work your module tracks (a quest, a map region, a line of dialogue, a translated text) has exactly one
state at a time, so the counts by state always add up to the whole and match the bar. The states are the
`ProgressState` of the module API, the same five a module reports to the server:

| State | Means | Icon | Hue | Word |
|---|---|---|---|---|
| `MISSING` | nothing exists yet | `circle-dashed` | magenta | Missing |
| `IN_PROGRESS` | started, not finished or not yet confirmed | `circle-dot-dashed` | cyan | In progress |
| `ATTENTION` | was finished, but something around it changed | `triangle-alert` | amber | Needs attention |
| `PROBLEM` | breaks a rule of the module | `octagon-x` | red | Problem |
| `DONE` | nothing is left to do | `circle-check` | green | Done |

Every component accepts a `StateName`, which is a `ProgressState` or one of the presets below, so the value a module
reports can go straight in:

```tsx
<StateLabel state="ATTENTION" count={3} />
```

## Words that belong to your module

The kit's words are deliberately plain. A module that has a better word for its own work passes it as `label`; the icon
and the color stay the same. A tilemap module says "Unplaced" for `MISSING` and "Colliding" for `ATTENTION`, a dialogue
module says "Unvoiced" for `MISSING`, and a module that translates texts says "To translate". The kit never decides
these words and never learns them: they come from your module's own strings.

```tsx
<StateLabel state="MISSING" count={12} label={t("unplaced")} />
```

## Presets for work that is drafted and checked

Much work moves through a drafting and checking cycle. For it the kit keeps seven presets, named after the common
sub-states. They are shortcuts, not a vocabulary you must adopt, and each one looks like one of the generic states or
refines it:

| Preset | Means | Icon | Hue |
|---|---|---|---|
| `missing` | nothing exists yet; the same as `MISSING` | `circle-dashed` | magenta |
| `draft` | started, not yet confirmed | `pencil-line` | cyan |
| `review` | confirmed, waiting for someone to check it | `eye` | cyan |
| `outdated` | what it was made against has changed | `history` | amber |
| `problem` | the same as `PROBLEM` | `octagon-x` | red |
| `done` | the same as `DONE` | `circle-check` | green |
| `approved` | finished and checked by a reviewer | `badge-check` | green |

`STATE_ORDER` lists every state once, from the most urgent to the least: missing, outdated, needs attention, problem,
draft, review, in progress, done, approved. When one piece of work fits several descriptions, it takes the first; when
a document shows a single marker, it is the first state with a count. `MISSING`, `PROBLEM` and `DONE` count as their
presets, so a bar that receives both shows one segment (`canonicalState` does the folding). `WORK_STATES` still lists
the seven presets.

Three rules hold everywhere:

- **Never color alone.** A state is always its icon and its word, and its color. Where the word does not fit, it is
  the accessible name and the tooltip.
- **Done is the quietest state.** It is a check, a bar segment and a word, never a filled badge or a tinted area.
  Everything that needs someone is louder than done, so the eye goes to what is left.
- **The state colors mean state and nothing else.** Do not use them for decoration, and do not use another color
  for a state.

## The components

```tsx
import { ProgressMini, ProgressStack, StateEdge, StateIcon, StateLabel, StateMarker } from "@parison/ui";
```

- `StateLabel`: the icon and the word, with an optional count, in the state's text color. The way a state is
  shown in a list, a heading or a queue. Pass `label` when your module has a better word than the kit's generic one.
- `StateMarker`: the icon and the count only, for a narrow place such as a row of the explorer. Its accessible
  name and tooltip say the word ("Missing: 12").
- `StateIcon`: the icon alone, decorative beside a word, or named with `label` where the word is shown elsewhere.
- `StateEdge`: the 3 px edge at the start of a grid cell or row, for scanning down a column. The cell still names
  its state with an icon or a description. Finished work has no edge.
- `useStateWord()` gives the kit's word for a state in the page's language; `stateColor(state)` gives the CSS
  variable of its mark, for a chart you draw yourself.

```tsx
<StateMarker state="ATTENTION" count={3} />
```

## Progress bars

`ProgressStack` is one stacked bar of counts by state. The segments always run in the same order, finished work
first and missing work last, so bars side by side compare. Work in progress and drafts are hatched, so they differ
from reviews by more than a hue. The bar is one image for assistive technology, named by `label` and a summary in
words, which is also its tooltip; `legend` writes the states out below it.

```tsx
<ProgressStack
  label={layer.name}
  segments={[
    { state: "DONE", count: 197 },
    { state: "IN_PROGRESS", count: 3 },
    { state: "MISSING", count: 12 },
  ]}
  legend
/>
```

`ProgressMini` is the same bar, 4 px high and without a legend, for a tooltip, a tab or a list row. Give it a width
with `className`.

Show one bar per layer, chapter, language or whatever else your module splits its work by, rather than an average:
an average hides the part that blocks a release.

## Testing

The state components render their words from the kit's own catalogs when no host is present, in the language of
the page (`document.documentElement.lang`), so a test can look them up by their accessible names:

```tsx
expect(screen.getByRole("img", { name: "Missing: 12" })).toBeTruthy();
```
