# Graphs

Some content is easier to understand as a picture of what hangs together: the lines of a dialog, the moments of a
story, quests that open each other. The SDK places such a graph, and `@parison/ui` draws it and says the same in words.
The Story module and the dialogs are built on it.

A graph is always derived. Nobody draws it, nothing about it is stored, and it is never a second truth beside the
document: the person changes the content, and the picture follows.

## From content to picture

1. **Derive a model.** A pure function turns your content into a `GraphModel`: nodes, edges, groups, and what each kind
   of edge means.
2. **Lay it out.** `layoutFlow` or `layoutTimeline` gives every node a place. Both are pure and quick, so compute the
   layout with `useMemo` whenever the model changes.
3. **Draw it.** `GraphView` draws the layout, and `GraphList` is the same graph in words. Offer both, with a switch the
   person finds easily: for somebody who uses a screen reader, the list is the graph.

```tsx
import { layoutFlow } from "@parison/module-sdk";
import type { GraphModel } from "@parison/module-sdk";
import { GraphList, GraphView } from "@parison/ui";
import { useMemo } from "react";
import type { ReactElement } from "react";

/** A quest as your document stores it. */
interface Quest {
  readonly id: string;
  readonly title: string;
  readonly giver: string;
  /** The quests this one opens, each with the choice that opens it. */
  readonly opens: readonly { readonly id: string; readonly quest: string; readonly choice: string }[];
}

/**
 * Derives the graph: a pure function of the content, so it has plain tests and nothing to store.
 *
 * @param quests - the quests, in any order
 * @returns the graph
 */
export function questGraph(quests: readonly Quest[]): GraphModel {
  const ordered = [...quests].sort((a, b) => (a.id < b.id ? -1 : 1));
  return {
    nodes: ordered.map((quest) => ({ id: quest.id, label: quest.title, detail: quest.giver, ...(quest.opens.length === 0 ? { note: "Leads nowhere yet" } : {}) })),
    edges: ordered.flatMap((quest) => quest.opens.map((next) => ({ id: next.id, from: quest.id, to: next.quest, kind: "opens", label: next.choice }))),
    groups: [],
    kinds: [{ id: "opens", label: "What opens a quest", forward: "opens", backward: "opened by" }],
  };
}

/**
 * Shows the quests as a picture or as a list.
 *
 * @param props - the quests, which of the two to show, and what opens a quest
 * @returns the graph
 */
export function QuestGraph({ quests, list, onOpen }: { readonly quests: readonly Quest[]; readonly list: boolean; readonly onOpen: (id: string) => void }): ReactElement {
  const model = useMemo(() => questGraph(quests), [quests]);
  const layout = useMemo(() => layoutFlow(model), [model]);
  return list ? <GraphList label="Quests" model={model} layout={layout} onOpen={onOpen} /> : <GraphView label="Quests" model={model} layout={layout} onOpen={onOpen} />;
}
```

`GraphView` fills its parent, so the parent needs a height of its own: a flex child with `min-h-0 flex-1` inside a
column that has one, or an explicit height. In a parent that is as high as its content the picture has no height and
nothing shows. Pass the same `layout` to `GraphList`: then the list says "goes back" for exactly the lines the picture
draws as jumping back.

Sort the nodes by something the content decides before you build the model. The order of `nodes` is the reading order
of the list and decides wherever the layout has a choice, so the order in which documents happened to load must never
reach it.

## The model

| Part | What it says |
| --- | --- |
| `GraphNode` | `label`, a line `detail`, and a `note` that asks for attention and gets an icon. `quiet` draws it calmly: something that nothing holds yet. |
| `GraphEdge` | From one node to another, with a `kind` and, if you like, a `label` such as an answer. Two nodes may have several edges, and a node one to itself. |
| `GraphKind` | What an edge means: the name in the legend, the words of the list (`forward`, "leads to", and `backward`, "comes from"), and the line: solid, dashed or dotted. |
| `GraphGroup` | Nodes that belong together: a frame in a flow, a row or a stretch of a timeline. |

Every word in it is already translated: the model is built in the person's language.

An edge to a node that is not in the model is left out, so a reference to a deleted document needs no care. Say it in
the `note` of the node that holds the reference.

## Which layout

**`layoutFlow`** is for what leads to what. Each node stands after everything that leads to it, from top to bottom or
with `direction: "right"` from left to right. An edge that would lead back runs around the nodes and carries the name of
the node it goes to. Nodes with a `group` stand together in a frame, and frames lie in frames through `parent`. Keep the
ids of folded groups in your view state and pass them as `collapsed`; `GraphView` calls `onFold` when the person presses
the button of a frame.

**`layoutTimeline`** is for what happens when. The order of the nodes is the order in time, each `lane` is a row, and
each `section` a stretch with its name above it. An edge with a `lane` follows that row, and leaves it only beside a node
in another one: a person sees where two threads meet, and an empty stretch shows where one goes quiet. A lane that only
edges name gets an empty row for its line, so every line has a name. An edge without a `lane` runs below the row it
starts in. A node whose edge comes from another node always stands to the right of it: a line turns back only when it
leads to a node in the same column or to the left of its source.

Both keep their shape. A new node moves its neighbors a little and never reorders them, and `GraphView` keeps the node
in the middle of the view in place, so nobody has to find their way again after a change.

## Filters

Pass the ids a filter keeps as `shown` to both components. In the picture the other nodes stay as empty outlines, so it
keeps its shape; in the list they are gone.

## Color

Give a lane a `color` only to tell lanes apart whose names stand beside them. A state is never a color alone: say it in
`note`. Two kinds of edges that can be seen together need different lines, not different colors.

## The current node

Pass `current` to both components when one node is the one the person is working in, such as the line of a dialog that
is open. It is marked in both (`aria-current`) and is where the Tab key enters the picture. Keep the id in your own
view state; the graph never stores it.

## What a person can do

Dragging moves the picture, the right mouse button always, as everywhere in Parison, and the other buttons too. The
wheel and two fingers zoom. The Tab key reaches one node; the arrow keys go to the nearest one in their direction, Home
and End to the first and last, Enter opens, `+`, `-` and `0` zoom. Nothing glides when the person asked for less motion.

## Testing

Test the derivation without a browser, and compare the words with what you expect: `describeGraph(model)` returns each
node with what it leads to and what leads to it. Test with the same content in another order too; the model must be the
same.
