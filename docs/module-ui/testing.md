# Testing views

A view is tested without a server and without the shell: `renderView` from `@parison/module-sdk/testing` mounts it
against a fake host that keeps the document in memory, with a clock that moves only when the test moves it. The
view runs on the real SDK: the same store, the same saving, merging, undo and strings as inside Parison.

## Two kinds of tests

| Files | Runner | For |
|---|---|---|
| `src/**/*.test.ts` | `node --test --conditions=parison-source` | pure logic: parsing, rules, document helpers |
| `src/**/*.test.tsx` | Vitest with happy-dom and Testing Library | views and components |

Keep code that a pure test needs in `.ts` files free of React and the kit, as the Translation module keeps
`src/table.ts` and `src/editor/document.ts`: Node strips the types of `.ts` files and runs them directly.

The component tests need Vitest, happy-dom, `@testing-library/react`, `@testing-library/dom` and
`@testing-library/user-event` as development dependencies; the SDK names them as optional peers. The Vitest
configuration of the Translation module, `vitest.config.ts`, is a good start: the React plugin, the
`parison-source` condition and `environment: "happy-dom"`.

## Time limits

A time limit in a test is there to end a test that hangs. A CI runner is many times slower than your machine, so pass
every limit through `patience`: it returns the limit unchanged, and up to twenty times as much where the environment
variable `CI` is set. In Java, `Patience` from the module API's testing package does the same.

```ts
import { patience } from "@parison/module-sdk/testing";

await screen.findByText("Saved", undefined, { timeout: patience(5_000) });
```

## Rendering a view

```tsx
// src/NoteEditor.test.tsx
import { cleanup } from "@testing-library/react";
import { DOCUMENT_TIMING, renderView } from "@parison/module-sdk/testing";
import { afterEach, expect, test } from "vitest";

import definition, { noteEditor as view } from "./index.ts";

afterEach(cleanup);

test("renames the note and saves after the typing pause", async () => {
  const note = await renderView(view, { content: { title: "Ideas", body: "" }, module: definition });

  const title = note.getByRole("textbox", { name: "Title" });
  await note.user.clear(title);
  await note.user.type(title, "Plans");
  expect(note.content().title).toBe("Plans");

  await note.host.clock.advance(DOCUMENT_TIMING.quietMs);
  expect(note.host.server.get(note.documentId)?.content).toMatchObject({ title: "Plans" });
});

test("is read-only for a viewer", async () => {
  const note = await renderView(view, { content: { title: "Ideas", body: "" }, module: definition, role: "VIEWER" });
  expect(note.getByRole("textbox", { name: "Title" }).hasAttribute("readonly")).toBe(true);
});
```

`renderView(view, options)` takes a view definition (it calls its `load`) or a bare component with
`documentType` in the options. The options:

| Option | Default | Meaning |
|---|---|---|
| `content` | | The document's content, parsed with the type's `parse` like the server's. |
| `module` | none | The module definition whose strings to register; pass it so `useT` reads the strings as in the shell. |
| `role` | `"EDITOR"` | The user's role in the project. |
| `language` | `"en"` | The interface language. |
| `dataVersion` | `1` | The document's data version. |
| `host` | a new fake host | A host scripted before rendering, or shared with a second tab. |
| `strictMode` | `false` | Render inside React's `StrictMode`. |

The result is Testing Library's render result plus:

- `user`, a `user-event` instance bound to the view;
- `content()`, the document's current content as the view's handle has it;
- `document`, with the current `handle`, the `review` waiting for the user, and `refresh()` to re-read the
  document now;
- `documentId` and `host`.

## Rendering a contribution

What a module contributes to another module's slot is tested without the other module's bundle:
`renderContribution(definition, slot, id, options)` renders one contribution the way the slot's owner would, inside
the fake host's project. When the owner is not given in `modules`, the host stands in for it and offers exactly the
slot named, so the contributor needs only the owner's types package.

```tsx
// a test of acme.npc's context block in Translation's editor
import { ContributionOutlet } from "@parison/module-sdk";
import { renderContribution } from "@parison/module-sdk/testing";

test("the context block names who speaks the line", async () => {
  const view = await renderContribution(definition, "core.translation/context@1", "speaker", {
    project: {
      documents: [{ id: CAST_ID, module: "acme.npc", type: "cast", name: "Sonnenbach", content: CAST }],
    },
    language: "de",
    render: (block) => (
      <ContributionOutlet contribution={block} load={block.value.load} props={{ entry: LINE, language: "de" }} />
    ),
  });
  await waitFor(() => expect(view.container.textContent).toContain("Spricht als Bram"));
});
```

| Option | Default | Meaning |
|---|---|---|
| `render` | | What the owner renders for the contribution, usually a `ContributionOutlet`. |
| `project` | an empty project | The project the contribution renders in: `documents` of any module, `languages`, `workingLanguage`. `useModuleDocuments` and `useModuleDocument` find it themselves and read and change the contributor's documents there. |
| `modules` | none | Further modules present in the project, such as the owner, to test against its real slots. |
| `role`, `language`, `host`, `strictMode` | as for `renderView` | |

The result is Testing Library's result plus `host`, `user` and `contribution`, the contribution as `useSlot` gave it
to the owner. A contribution that writes its own documents is checked on `host.server`, as for a view; one that is
switched off, or whose module is turned off with `host.setModuleEnabled`, renders nothing.

A slot owner tests the other side with `renderView(view, { modules: [fakeContributor] })`, with a fake module that is
not a real one, so the slot is proven for any contributor.

## The fake host

`view.host` is the in-memory host. What tests use most:

- **`clock`**: `advance(ms)` moves time and runs the timers that fall due; `runPending()` runs what is scheduled now,
  such as the save and the backup after a change, without running the periodic re-read forever. The store's timing
  is `DOCUMENT_TIMING`, for example `quietMs`, the pause after which a save starts.
- **`server`**: `get(id)` reads a document as the server holds it; `edit(id, update, by?)` changes it as another
  user would ("Ada" unless you name someone; the signed-in user is "Mira"); `remove`, `upgrade` to a new data
  version, `failNext(operation, problem)` to make the next read or save fail, `hold(operation)` to keep a
  request waiting until the returned function releases it; `saves` lists what was saved.
- **`toasts`** and **`confirmations`**: what the view showed and asked. Confirmations are answered `true` unless
  the host was created with `createFakeHost({ confirm: false })` or a function that decides per request.
- **`setRole`, `setLanguage`, `setTheme`**: change the user's situation while the view is mounted.

Other people's changes are tested the way they happen: edit on the server, then let the view's document re-read.

```ts
note.host.server.edit(note.documentId, (content) => ({ ...(content as Note), title: "Their title" }));
// the view re-reads on focus and every half minute; refresh() does it now
await note.document.refresh();
expect(note.getByRole("textbox", { name: "Title" })).toHaveProperty("value", "Their title");
```

The Translation module's `src/editor/TableEditor.test.tsx` tests keyboard work, undo, filters, read-only access,
notices about other people's changes, saving and all three languages this way.

## Contract fixtures with the Java side

When the browser and the Java side both read and write the same stored content, a shared fixture keeps them in
step. The Translation module's Java test `WebContractTest` writes `src/test/resources/contract/table.json` with the
module's codec and fails when it drifts; the UI's `src/contract.test.ts` reads the same file and round-trips it.
After an intended change of the Java codec the fixture is rewritten with
`mvn -pl parison-core-modules/parison-module-translation verify -Dparison.contract.update=true`.
