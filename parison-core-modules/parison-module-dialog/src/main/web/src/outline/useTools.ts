/*
 * Copyright (c) 2026 Splatgames.de Software and Contributors
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

/**
 * Everything a person can do with a conversation, done in one place: refused with a word, asked about when a colleague
 * is there, and followed by the keyboard.
 *
 * @packageDocumentation
 */

import { stableId, useConfirm, useToast } from "@parison/module-sdk";
import type { DocumentHandle } from "@parison/module-sdk";
import { useLayoutEffect, useMemo, useRef } from "react";
import type { RefObject } from "react";

import { addAnswer, innerOfAnswer, moveAnswer, putBackAnswer, removeAnswer } from "../edit/answers.ts";
import type { DialogEdit, Refusal, Spot } from "../edit/edit.ts";
import { addNode, dissolveNode, moveNode, putBack, removeNode } from "../edit/nodes.ts";
import { pasteParts } from "../edit/paste.ts";
import { isGone, nodeOf, placeOf, withInner } from "../edit/place.ts";
import { messages } from "../messages.ts";
import type { DialogContent, NodeJson } from "../script/document.ts";
import { answersOf } from "../script/script.ts";
import { freshNode } from "./fresh.ts";
import type { Addition } from "./fresh.ts";
import type { Colleague } from "./here/colleagues.ts";
import type { Here, Panel } from "./here/here.ts";
import { keyOf } from "./key.ts";
import { keyOfWay } from "./rows.ts";
import { nextSpeaker } from "./speaker.ts";
import { readKey, stepFrom } from "./steps.ts";
import type { DialogTools } from "./tools.ts";
import type { WaysThrough } from "./ways.ts";

/** The words that say why an edit was not done. */
const REFUSED = { gone: "gone", "into-itself": "intoItself", "too-deep": "tooDeep", "too-many-nodes": "tooManyNodes", "too-many-answers": "tooManyAnswers" } as const;

/** What a new part opens first. */
const OPENS: Partial<Readonly<Record<Addition["is"], Panel>>> = { if: "when", change: "effects", added: "added" };

/** What is told once the rows show it. */
export interface Happened {
  /** What was done. */
  readonly is: "added" | "moved" | "removed";
  /** The key of the row it is about; absent for the one the person is on then. */
  readonly key?: string;
}

/** What {@link useTools} needs. */
export interface ToolsOptions {
  /** The conversation's document. */
  readonly document: DocumentHandle<DialogContent>;
  /** What people call the conversation. */
  readonly name: string;
  /** Where the person is. */
  readonly here: Here;
  /** The colleagues who have it open. */
  readonly colleagues: readonly Colleague[];
  /** Finds the ways through a part. */
  readonly ways: WaysThrough;
  /** The hidden parts. */
  readonly folded: readonly string[];
  /** Hides or shows parts. */
  readonly setFolded: (folded: readonly string[]) => void;
  /** The conversation as the person knows it, with their own edits. */
  readonly known: RefObject<DialogContent>;
  /** What is told once the rows show it. */
  readonly happened: RefObject<Happened | null>;
}

/**
 * Returns the parts around a part, the nearest first.
 *
 * @param nodes - the parts
 * @param id - the part
 * @returns the ids, each once
 */
function around(nodes: readonly NodeJson[], id: string): ReadonlySet<string> {
  const found = new Set<string>();
  for (let at = nodeOf(nodes, id); at !== undefined; ) {
    const place = placeOf(at);
    if (place === undefined || found.has(place.node)) break;
    found.add(place.node);
    at = nodeOf(nodes, place.node);
  }
  return found;
}

/**
 * Returns what a person can do with the conversation.
 *
 * @param options - the conversation and where the person is
 * @returns the tools, the same object while the editor is open
 */
export function useTools(options: ToolsOptions): DialogTools {
  const toast = useToast();
  const confirm = useConfirm();
  const t = messages.useT();
  const latest = useRef({ ...options, toast, confirm, t });
  useLayoutEffect(() => {
    latest.current = { ...options, toast, confirm, t };
  });
  const { here } = options;
  return useMemo(() => {
    const edit = (wanted: DialogEdit): Refusal | "locked" | null => {
      const { document, name, known, t: say, toast: tell } = latest.current;
      // Decided inside the change: only there the conversation is certainly the newest.
      const seen: { refusal: Refusal | null } = { refusal: null };
      const outcome = document.change(
        (dialog) => {
          seen.refusal = wanted.refused(dialog);
          if (seen.refusal !== null) return dialog;
          const done = wanted.apply(dialog);
          // The first edit gives the conversation the key its texts are named by, so renaming it later never parts them.
          return dialog.key.trim() === "" && dialog.nodes.length === 0 ? { ...done, key: keyOf(name) } : done;
        },
        { label: say(`edit.${wanted.name}`), ...(wanted.coalesce === undefined ? {} : { coalesce: wanted.coalesce }) },
      );
      const { refusal } = seen;
      if (refusal !== null) {
        if (refusal !== "nothing") tell({ message: say(`edit.refused.${REFUSED[refusal]}`) });
        return refusal;
      }
      if (outcome === "locked" || outcome === "readOnly") return "locked";
      known.current = wanted.apply(known.current);
      return null;
    };
    const tell = (happened: Happened): void => {
      latest.current.happened.current = happened;
    };
    const go = (key: string): void => {
      const { document, folded, setFolded } = latest.current;
      const { node, answer } = readKey(key);
      const open = new Set(around(document.content.nodes, node));
      if (answer !== undefined) open.add(node);
      if (folded.some((id) => open.has(id))) setFolded(folded.filter((id) => !open.has(id)));
      here.go(key);
      here.settle();
    };
    const asked = (gone: ReadonlySet<string>, rows: readonly string[], then: () => void): void => {
      const { colleagues, confirm: ask, t: say } = latest.current;
      const there = colleagues.filter((other) => other.at !== null && (gone.has(readKey(other.at).node) || rows.some((row) => other.at === row || other.at === `${row}+`)));
      if (there.length === 0) {
        then();
        return;
      }
      void ask({
        title: say("notice.there", { names: [...new Set(there.map((other) => other.person.displayName))].join(", ") }),
        description: say("notice.thereHint"),
        confirmLabel: say("act.remove"),
        cancelLabel: say("notice.keep"),
        destructive: true,
      }).then((yes) => {
        if (yes) then();
        else here.settle();
      });
    };
    const sure = (count: number, then: () => void): void => {
      const { confirm: ask, t: say } = latest.current;
      void ask({ title: say("edit.sure", { count }), confirmLabel: say("act.remove"), cancelLabel: say("notice.keep"), destructive: true }).then((yes) => {
        if (yes) then();
        else latest.current.here.settle();
      });
    };
    const removed = (count: number, back: DialogEdit): void => {
      const { t: say, toast: show } = latest.current;
      tell({ is: "removed" });
      here.settle();
      show({
        message: count === 0 ? say("edit.removed") : say("edit.removedWith", { count }),
        action: {
          label: say("edit.undo"),
          run: () => {
            if (edit(back) === null && back.mark !== undefined) go(back.mark);
          },
        },
      });
    };
    const move = (id: string, spot: Spot, as: "move" | "bringBack" = "move"): void => {
      if (edit(moveNode(id, spot, as)) !== null) return;
      tell({ is: "moved", key: id });
      go(id);
    };
    return {
      here,
      edit,
      go,
      move,
      settle: () => here.settle(),
      fold: (id, folded) => {
        const before = latest.current.folded.filter((each) => each !== id);
        latest.current.setFolded(folded ? [...before, id] : before);
      },
      add: (what, spot) => {
        const { document, ways, t: say, toast: show } = latest.current;
        const { content } = document;
        const holder = spot.in === undefined ? undefined : nodeOf(content.nodes, spot.in.node);
        if (holder !== undefined && ways(holder, []).known === "held") {
          show({ message: say("edit.refused.held") });
          return;
        }
        const lost = spot.in !== undefined && isGone(content.nodes, spot.in);
        const node = freshNode(what, stableId, what.is === "line" ? nextSpeaker(content, spot) : undefined);
        if (edit(addNode(node, spot, what.is === "line" ? "addLine" : "add")) !== null) return;
        if (lost) show({ message: say("edit.toEnd") });
        const first = answersOf(node)[0];
        const key = first === undefined ? node.id : keyOfWay(node.id, first.id);
        tell({ is: "added", key });
        here.open(key, OPENS[what.is] ?? null);
        here.settle(true);
      },
      paste: (fresh, spot) => {
        const { document, ways, t: say, toast: show } = latest.current;
        const { content } = document;
        const holder = spot.in === undefined ? undefined : nodeOf(content.nodes, spot.in.node);
        const top = fresh.nodes[0];
        if (top === undefined) return false;
        if (holder !== undefined && ways(holder, []).known === "held") {
          show({ message: say("edit.refused.held") });
          return false;
        }
        const lost = spot.in !== undefined && isGone(content.nodes, spot.in);
        if (edit(pasteParts(fresh, spot)) !== null) return false;
        if (lost) show({ message: say("edit.toEnd") });
        tell({ is: "added", key: top.id });
        go(top.id);
        here.settle(true);
        return true;
      },
      addAnswer: (choice, after) => {
        const id = stableId();
        if (edit(addAnswer(choice, { id }, after)) !== null) return;
        tell({ is: "added", key: keyOfWay(choice, id) });
        go(keyOfWay(choice, id));
        here.settle(true);
      },
      step: (key, by) => {
        const { document, t: say, toast: show } = latest.current;
        const { node, answer } = readKey(key);
        if (answer !== undefined) {
          const refusal = edit(moveAnswer(node, answer, by));
          if (refusal === "nothing") show({ message: say("edit.refused.answerEdge") });
          if (refusal !== null) return;
          tell({ is: "moved", key });
          here.settle();
          return;
        }
        const spot = stepFrom(document.content.nodes, node, by);
        if (spot === null) show({ message: say("edit.refused.edge") });
        else move(node, spot);
      },
      remove: (id, inner, careful = false) => {
        const { document, ways } = latest.current;
        const { nodes } = document.content;
        const node = nodeOf(nodes, id);
        if (node === undefined) {
          edit(removeNode(id));
          return;
        }
        const all = withInner(nodes, [id]);
        const proceed = (): void =>
          asked(inner === "too" ? all : new Set([id]), [], () => {
            const before = latest.current.document.content.nodes;
            if (edit(inner === "too" ? removeNode(id) : dissolveNode(id, ways(node, []).list)) !== null) return;
            removed(inner === "too" ? withInner(before, [id]).size - 1 : 0, putBack(before, id));
          });
        if (careful && inner === "too" && all.size > 1) sure(all.size - 1, proceed);
        else proceed();
      },
      removeAnswer: (choice, answer, careful = false) => {
        const inner = innerOfAnswer(latest.current.document.content.nodes, choice, answer);
        const proceed = (): void =>
          asked(innerOfAnswer(latest.current.document.content.nodes, choice, answer), [keyOfWay(choice, answer)], () => {
            const before = latest.current.document.content.nodes;
            if (edit(removeAnswer(choice, answer)) !== null) return;
            removed(innerOfAnswer(before, choice, answer).size, putBackAnswer(before, choice, answer));
          });
        if (careful && inner.size > 0) sure(inner.size, proceed);
        else proceed();
      },
    };
  }, [here]);
}
