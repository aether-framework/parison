# Showing characters

A cutscene, a quest or a dialog editor needs the project's characters: their names, their faces and the figure the
game draws. The Characters module gives them to other modules' browser code, composed exactly as its own look studio
and the map compose them. Never read its documents yourself.

Build against `@parison-api/core.npc` and the version range `^1.0` of the service. While the Characters module is
turned off, `useService` answers `null` and a `ProvidedOutlet` shows its `absent` content.

## The two components

| Slot | What it shows |
|---|---|
| `core.npc/figure@1` | A character's figure in a square box, playing an animation, or its portrait for an expression. It stands still for people who want less motion. Without a picture it shows initials; a character that is gone, damaged or out of reach gets an icon and says which. |
| `core.npc/character-field@1` | A form field that picks a character by name. A choice that is gone or damaged stays until the person changes it. |

```tsx
<ProvidedOutlet
  slot="core.npc/character-field@1"
  props={{ value: actor, onChange: setActor, label: t("actor") }}
  absent={<p>{t("charactersOff")}</p>}
/>
```

## The service `core.npc/characters@1`

`list()`, `get(id)` and `figure(id, { outfit })` answer at once with a `Loadable`, and `subscribe` tells when to ask
again. The states mean different things to the person, so tell them apart:

| State | Meaning |
|---|---|
| `loading` | On its way. An answer that was `ready` stays so while a change to it loads. |
| `ready` | There. A figure whose character has no picture is ready too, with the reason in `gap`. |
| `missing` | The character does not exist, or this person may not see it. |
| `unreadable` | It is there, but damaged or of a newer version; so is a figure whose rig or image is. |
| `failed` | Nothing is known, as on a lost connection; `retry()` asks again. |

A `Figure` is a pure function of pose and time. The same moment always gives the same drawing, so playing, scrubbing
and jumping agree:

```ts
const { image, frame } = figure.at({ animation: "walk", facing: "EAST" }, sceneTime - walkBegan);
if (image !== null && frame !== undefined) {
  canvas.drawImage(image, frame.x, frame.y, frame.width, frame.height, x, y, frame.width, frame.height);
}
```

`style` gives the size and the point the feet stand on, in the form the map's painter takes. An animation the rig does
not have stands still and answers `animation: null`; an outfit the character does not have draws the usual look and
answers `outfit: null`. Show both to the person rather than hiding them.

Two things to know:

- Outfits have conditions, such as a season, which only the server evaluates. The service draws the outfit you name.
- Expressions are portraits, not figures: `CharacterInfo.expressions` lists each with its portrait, if it has one.

The answers are kept current while somebody listens. After many changes in a row the documents are read at most every
two seconds, so a change of a colleague may take that long to show.
