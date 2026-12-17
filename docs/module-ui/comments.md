# Comments

Every document in Parison carries comments: threads of a first comment and its replies, open or resolved, each
written by a member of the project and kept with its times. A thread is about the whole document, or it points at a
place inside it: a region of a map, an entry of a table, a line of a dialogue. Which places a comment may point at is
up to the module that owns the document type. This page shows how a module lets people pin comments to its own
places, and how its views show and write them.

## Who reads and writes

- Whoever sees a document reads its comments, viewers included.
- The project role **Commenter** and every role above it writes comments, replies, and resolves and reopens threads.
  A commenter changes no document.
- Only the author changes a comment; the author and the project's owners and administrators delete it.
- While a module is turned off in a project, the comments of its documents stay readable and refuse changes.

Comments go to the trash with their document and come back with its undo, and they appear in the project's activity
("Rita commented on Sonnenbach", "Erik resolved a comment on Sonnenbach").

## Declaring an anchor in Java

The place a comment points at is the module's own data, versioned like a document: a payload type the module
declares, which `DocumentSpec.comments(...)` names as the anchor of a document type. The codec is the only check: the
server migrates a new comment's anchor to the current data version with the module's fixes and refuses it with the
codec's message when it does not decode.

```java
// The anchor's data: here a rectangle of cells.
public record SpawnArea(int x, int y, int width, int height) {
    public static final PayloadType TYPE = PayloadType.of(MapsApi.ID, "area");
    public static final DataVersion CURRENT = new DataVersion(1);
    public static final Codec<SpawnArea> CODEC = RecordCodecs.derive(SpawnArea.class);
    public static final CommentAnchor<SpawnArea> ANCHOR = CommentAnchor.of(TYPE, CODEC);
}

// In define():
module.payload(SpawnArea.TYPE, SpawnArea.CURRENT, new SpawnAreaData());
module.document(MAP)
        .data(TilemapData.CURRENT, new TilemapData())
        .initial(SpawnMap::empty)
        .format(new SpawnListFormat())
        .comments(SpawnArea.ANCHOR);
```

The compiled example is `parison-examples/src/main/java/de/splatgames/parison/examples/maps/MapsModule.java`, with
`SpawnArea` and `SpawnAreaData` beside it. When the anchor's shape changes, raise the payload type's data version and
add a fix to its bootstrap, exactly as for a document; stored anchors are migrated whenever comments are read.

## Showing and writing comments in a view

`useComments(documentId, { anchor })` gives a view the document's threads, live, and the actions on them. Name the
payload type and the data version the view speaks; a thread whose anchor has that type and version carries its data
in `anchor`, any other anchor only in `storedAnchor`, so a view never misreads data written for another version.

```tsx
import { useComments, type CommentAnchorType } from "@parison/module-sdk";
import { Button } from "@parison/ui";

interface Line {
  readonly key: string;
}

const LINE: CommentAnchorType = { type: "acme.dialogue:line", version: 1 };

export function LineComments({ documentId, line }: { readonly documentId: string; readonly line: string }): ReactElement {
  const t = messages.useT();
  const comments = useComments<Line>(documentId, { anchor: LINE });
  const here = comments.threads.filter((thread) => thread.anchor?.key === line && !thread.resolved);
  return (
    <section aria-label={t("comments.title")}>
      {here.map((thread) => (
        <article key={thread.id}>
          <p>{thread.comments[0]?.body}</p>
          {comments.canComment ? <Button variant="tertiary" onClick={() => void comments.resolve(thread.id)}>{t("comments.resolve")}</Button> : null}
        </article>
      ))}
      {comments.canComment ? (
        <Button variant="secondary" onClick={() => void comments.create({ body: t("comments.tooLong"), anchor: { key: line } })}>
          {t("comments.add")}
        </Button>
      ) : null}
    </section>
  );
}
```

What the hook gives:

| Field | What it is |
|---|---|
| `status` | `loading`, `ready`, `failed` (call `reload()`), or `unavailable` on a host without comments, such as a live demo |
| `threads` | Open threads first, then resolved ones, each part in the order the threads were started |
| `open`, `resolved` | How many threads are in each state |
| `canComment` | Whether the person may write: the role Commenter and above |
| `lastChange` | The latest change someone else made (`created`, `replied`, `resolved`, `reopened`, …), for a live region |
| `create`, `reply`, `resolve`, `reopen`, `edit`, `remove` | The actions; each rejects with the server's reason as its message |
| `attach(image, name)` | Adds an image beside the document, such as a sketch, and answers its file id for `images` |

Changes arrive live: the hook hears which thread changed on the live channel and reads that thread again, and after a
reconnect it reads every thread again. The person's own changes show at once.

Images are files of the project. A comment refers to them by id, so the file's "used in" names the document and
deleting a file a comment shows is refused like deleting one a document uses. `attach` puts the image in the
document's folder; anyone who may comment may add one there.

## Comments on maps

The Map module's anchor is `core.map:comment-region` in data version 1. Its types are in `@parison-api/core.map`
(`CommentRegion`, `RegionMark`, `RegionView`): the marks a person drew (`rect` and `cells` by column and row; `pin`,
`lasso`, `arrow` and `sketch` in world pixels), the layer they were on, the cells the marks cover (`bounds`), and the
view they were drawn in (its middle, zoom, variants and shown layers). A module that wants to show the comments of a
map in its own view reads them with that anchor type:

```ts
import type { CommentRegion } from "@parison-api/core.map";

const comments = useComments<CommentRegion>(mapId, { anchor: { type: "core.map:comment-region", version: 1 } });
const inNorthWest = comments.threads.filter((thread) => (thread.anchor?.bounds?.x ?? Infinity) < 64);
```

In the map view itself, everyone who may comment gets the comment tool (M) in the rail. It draws boxes, single cells,
lassos, arrows and sketches by drag, or by clicks and keys alone: a click or Enter marks one cell and Shift stretches
the last box. The right button always moves the map, with this tool as with every other. Threads are drawn through the
map's painter; the dock's Comments tab lists them, and "Show as it was" brings back the camera, the layers and the
variants a thread was written in.

## For tools and agents

Everything is in the REST API, described for OpenAPI under the tag "Comments":

- `GET /api/v1/projects/{projectId}/documents/{documentId}/comments?state=open` lists every open thread with its
  replies, its anchor in the current data version, and its images with the path of their bytes, in one call; `state`
  is `open` (the default), `resolved` or `all`.
- `POST …/comments` starts a thread, `POST …/comments/{threadId}/replies` replies, `POST …/comments/{threadId}/resolve`
  and `…/reopen` change its state, `PATCH` and `DELETE …/comments/{threadId}/comments/{commentId}` change or delete a
  comment, and `POST …/comments/attachments` adds an image.
- `POST …/comments/import` brings in threads from another tool with their times, authors and states; it needs the
  project role Admin.

## Testing

The fake host keeps comments in memory with the server's rules. `host.comments.post(documentId, author, comment)` and
`host.comments.resolveAs(...)` act as someone else, and every view that shows the document hears of it as it would on
the live channel; `host.comments.threads(documentId)` and `host.comments.requests` tell what the view did.

```tsx
const host = createFakeHost({ role: "COMMENTER" });
const view = await renderView(DialogueView, { content, host });
host.comments.post(view.documentId, { username: "aiko", displayName: "Aiko" }, { body: "Too long for the box." });
expect(await view.findByText("Too long for the box.")).toBeTruthy();
```
