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
 * The outline of a conversation as a tree, for the mouse, the keyboard and a screen reader alike.
 *
 * @packageDocumentation
 */

import { use, useLayoutEffect, useMemo, useRef } from "react";
import type { KeyboardEvent, MouseEvent, ReactElement, RefObject } from "react";

import { changeSpeaker } from "../../edit/nodes.ts";
import { messages } from "../../messages.ts";
import { useHere } from "../here/here.ts";
import type { Panel } from "../here/here.ts";
import type { Row } from "../rows.ts";
import { usePlace } from "../tools.ts";
import { WordsContext } from "../words.ts";
import { OutlineRow } from "./OutlineRow.tsx";
import type { RowActions } from "./OutlineRow.tsx";
import { spotBelow } from "./RowMenu.tsx";
import { tellingOf } from "./telling.ts";
import type { TellingOptions } from "./telling.ts";
import { useClip } from "./useClip.ts";

/** What can take the keyboard inside an opened panel, in the order of the page. */
const FIELDS = "input:not([disabled]), textarea:not([disabled]), select:not([disabled]), button:not([disabled]):not([data-close]), [tabindex='0']";

/** What the settings key opens, by the kind of the part. */
const SETTINGS: Readonly<Record<string, Panel>> = { if: "when", change: "effects", call: "scene", jump: "target", contributed: "added" };

/**
 * Finds the element of a row.
 *
 * @param root - the tree
 * @param key - the key of the row
 * @returns the element, or `null`
 */
function elementOf(root: HTMLElement | null, key: string): HTMLElement | null {
  return root?.querySelector<HTMLElement>(`[data-row="${CSS.escape(key)}"]`) ?? null;
}

/**
 * Returns the name of the words of a row.
 *
 * @param row - the row
 * @returns the name, or `null` for a row without words
 */
function slotOf(row: Row): string | null {
  if (row.is === "answer") return `n.${row.node.id}.a.${row.answer.id}`;
  return row.is === "part" && row.node.kind === "line" ? `n.${row.node.id}` : null;
}

/**
 * Sends the keyboard to the row the person was sent to, as soon as that row is drawn: into its words when it is new,
 * into what is open below it, or onto the row.
 *
 * @param props - the tree and its rows
 * @returns nothing to see
 */
function Arrival({ root, rows }: { readonly root: RefObject<HTMLDivElement | null>; readonly rows: readonly Row[] }): null {
  const { here } = usePlace().tools;
  const words = use(WordsContext);
  useHere(here, (state) => state.turn);
  useHere(here, (state) => state.at);
  useHere(here, (state) => state.panel);
  useLayoutEffect(() => {
    const { at, panel, fresh } = here.state();
    if (!here.isSent() || at === null || panel === "add" || panel === "more") return;
    const row = rows.find((each) => each.key === at);
    const element = elementOf(root.current, at);
    if (row === undefined || element === null) return;
    here.arrive();
    const open = panel === null ? null : element.querySelector<HTMLElement>("[data-panel]");
    if (open !== null) {
      (open.querySelector<HTMLElement>(FIELDS) ?? open).focus();
      return;
    }
    const slot = slotOf(row);
    if (fresh && slot !== null && words.begin(slot)) return;
    element.focus();
  });
  return null;
}

/** The properties of {@link Tree}. */
export interface TreeProps {
  /** The rows. */
  readonly rows: readonly Row[];
  /** The id of the element that names the tree. */
  readonly labelledBy: string;
  /** The strings and the conversation the rows read. */
  readonly telling: TellingOptions;
}

/**
 * Draws the rows and lets the keys walk through them.
 *
 * @param props - the rows
 * @returns the tree
 */
export function Tree({ rows, labelledBy, telling }: TreeProps): ReactElement {
  const t = messages.useT();
  const place = usePlace();
  const words = use(WordsContext);
  const { here } = place.tools;
  const root = useRef<HTMLDivElement>(null);
  const keys = useMemo(() => new Set(rows.map((row) => row.key)), [rows]);
  const inside = useHere(here, (state) => state.at !== null && keys.has(state.at));
  const clip = useClip(rows);
  const latest = useRef({ place, rows });
  useLayoutEffect(() => {
    latest.current = { place, rows };
  });

  const actions = useMemo((): RowActions => {
    const rowOf = (key: string): Row | undefined => latest.current.rows.find((row) => row.key === key);
    return {
      next: (key) => {
        const row = rowOf(key);
        const { place: now } = latest.current;
        if (row?.is === "answer") now.tools.addAnswer(row.node.id, row.answer.id);
        else if (row !== undefined) now.tools.add({ is: "line" }, spotBelow(now, row));
      },
      leave: () => here.settle(),
      speak: (key, member) => {
        latest.current.place.tools.edit(changeSpeaker(key, member));
      },
      follow: (key) => {
        const row = rowOf(key);
        if (row?.is === "part" && typeof row.node.target === "string") latest.current.place.tools.go(row.node.target);
      },
      fold: (key) => {
        const row = rowOf(key);
        if (row?.is === "part") latest.current.place.tools.fold(key, !row.folded);
      },
    };
  }, [here]);

  const go = (row: Row | undefined): void => {
    if (row === undefined) return;
    here.go(row.key);
    here.settle();
  };
  const open = (row: Row, panel: Panel): void => {
    here.open(row.key, panel);
    here.settle();
  };
  const outOf = (at: number): Row | undefined => rows.slice(0, at).findLast((each) => each.level < (rows[at]?.level ?? 0));

  /**
   * Does what a key means on a row.
   *
   * @param event - the key
   * @param row - the row
   * @returns whether the key meant something
   */
  const press = (event: KeyboardEvent, row: Row): boolean => {
    const { tools } = place;
    const at = rows.indexOf(row);
    const below = rows[at + 1];
    const deeper = below !== undefined && below.level > row.level ? below : undefined;
    const part = row.is === "part" ? row : undefined;
    const alone = !event.altKey && !event.shiftKey;
    if (event.altKey && !event.shiftKey) {
      if (event.key === "Enter") {
        if (part?.lost !== true) here.open(row.key, "add");
        return true;
      }
      if ((event.key !== "ArrowUp" && event.key !== "ArrowDown") || (part === undefined && row.is !== "answer")) return false;
      tools.step(row.key, event.key === "ArrowUp" ? -1 : 1);
      return true;
    }
    if (event.key === "Tab") {
      const to = event.shiftKey ? (row.is === "answer" ? undefined : rows.slice(0, at).findLast((each) => each.level < row.level && each.is === "answer")) : row.is === "answer" ? deeper : undefined;
      if (to === undefined || (event.shiftKey && (outOf(at)?.key ?? "") !== to.key)) return false;
      go(to);
      return true;
    }
    if (!alone) return false;
    switch (event.key) {
      case "ArrowUp":
        go(rows[at - 1]);
        return true;
      case "ArrowDown":
        go(below);
        return true;
      case "Home":
        go(rows[0]);
        return true;
      case "End":
        go(rows.at(-1));
        return true;
      case "ArrowLeft":
        if (part !== undefined && part.ways > 0 && !part.folded) tools.fold(part.key, true);
        else go(outOf(at));
        return true;
      case "ArrowRight":
        if (part?.folded === true) tools.fold(part.key, false);
        else go(deeper);
        return true;
      case "Enter":
        if (part?.lost === true) open(row, "to");
        else actions.next(row.key);
        return true;
      case "F2": {
        const slot = slotOf(row);
        if (slot !== null && words.begin(slot)) return true;
        if (row.is === "answer") open(row, "when");
        else if (part !== undefined) open(row, part.known === "held" ? "name" : (SETTINGS[part.node.kind] ?? "name"));
        return true;
      }
      case "Delete":
      case "Backspace":
        if (row.is === "answer") tools.removeAnswer(row.node.id, row.answer.id, true);
        else if (part !== undefined) tools.remove(part.node.id, "too", true);
        return true;
      case "Escape":
        if (here.state().panel === null) return false;
        here.open(row.key, null);
        return true;
      default:
        return false;
    }
  };

  const keyDown = (event: KeyboardEvent<HTMLDivElement>): void => {
    if (event.defaultPrevented || event.nativeEvent.isComposing || event.ctrlKey || event.metaKey || !(event.target instanceof HTMLElement)) return;
    const { target } = event;
    // What is drawn in front of the page, such as a menu, has its own keys.
    if (!event.currentTarget.contains(target)) return;
    const key = target.dataset.row;
    if (key === undefined) {
      if (event.key !== "Escape" || target.closest("[data-panel]") !== null) return;
      event.preventDefault();
      here.settle();
      return;
    }
    const row = rows.find((each) => each.key === key);
    if (row !== undefined && press(event, row)) event.preventDefault();
  };

  const menu = (event: MouseEvent<HTMLDivElement>): void => {
    if (!(event.target instanceof HTMLElement) || !event.currentTarget.contains(event.target) || event.target.closest("input, textarea, [data-panel]") !== null) return;
    const key = event.target.closest<HTMLElement>("[data-row]")?.dataset.row;
    const row = rows.find((each) => each.key === key);
    if (row === undefined) return;
    event.preventDefault();
    here.open(row.key, row.is === "part" || row.is === "answer" ? "more" : "add");
  };

  return (
    <div ref={root} role="tree" aria-labelledby={labelledBy} className="flex min-w-0 flex-col" onKeyDown={keyDown} onContextMenu={menu} onCopy={clip.onCopy} onPaste={clip.onPaste}>
      {rows.map((row, at) => (
        <OutlineRow key={row.key} row={row} telling={tellingOf(row, telling)} entry={at === 0 && !inside} here={here} actions={actions} t={t} />
      ))}
      <Arrival root={root} rows={rows} />
    </div>
  );
}
