# Working in the background

A view works while its tab is open. Some work must not depend on that: the person changes a relation that another
character stores, then goes to the start page before that character's document was read. Such work belongs into
`shell/background@1`. The component it loads shows nothing, and the shell mounts it on every page.

```ts
// src/index.ts
contribute("shell/background@1", "pending-changes", {
  load: async () => (await import("./PendingChanges.tsx")).PendingChanges,
});
```

```tsx
export function PendingChanges(): ReactElement {
  const project = usePlaceContext().project.id;
  return <RelationWriters project={project} />;
}
```

- **When it runs.** It starts once the project is open and the module's UI has loaded, and goes on after the person left
  the project. It ends when they close the app, sign out, or the module is turned off in the project. It is mounted
  once for each project the person opened, so take the project from `usePlaceContext()`, never from a variable of the
  module.
- **Several tabs.** Every browser tab runs it. Keep what is waiting in the browser's storage from the moment the person
  made the change, and remove it once the document is saved. Only the tab that has a document open for editing may
  change it (`canEdit`); the others wait, and drop the change when the storage no longer has it.
- **Documents.** Pass the project to `useModuleDocument(type, id, project)`. Open a document only while there is
  something to do in it: the tab that holds it is the one that edits it, and an idle one would keep the others out.
- **Messages.** Use `useToast` for what the person has to know or decide. Say nothing about work that went well.

Test it with `renderContribution(definition, "shell/background@1", id, …)` and a `PlaceScope` around the outlet, with a
second fake host made with `peer` for the second tab. The Characters module (`src/background/`) is the code to read.
