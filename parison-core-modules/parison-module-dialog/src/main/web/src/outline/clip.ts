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
 * Parts of a conversation on the clipboard, with their texts, so that a copy can be pasted into this or another
 * conversation, in this project or another.
 *
 * @packageDocumentation
 */

import type { OwnedNewText, OwnedRowRef } from "@parison-api/core.translation";

import type { NodeKindJson } from "../api.ts";
import { copyParts } from "../edit/paste.ts";
import type { CopiedParts, FreshParts } from "../edit/paste.ts";
import { isObject } from "../script/document.ts";
import type { NodeJson } from "../script/document.ts";
import { answerSlot, lineSlot, placeOf } from "../texts/place.ts";

/** The type the parts have on the clipboard; other programs see their words as plain text beside it. */
export const CLIP_TYPE = "application/x-parison-dialog-parts+json";

/** What a clip says it is, so that other JSON on the clipboard is not taken for one. */
const FORMAT = "core.dialog/parts@1";

/** The text of a copied line or answer. */
export interface ClipText {
  /** The words as the field showed them, also when they were typed and not stored yet. */
  readonly text: string;
  /** The row that keeps them with their translations; `null` while they are not stored. */
  readonly row: OwnedRowRef | null;
}

/** Copied parts as they are on the clipboard. */
export interface Clip extends CopiedParts {
  /** What the clip is. */
  readonly format: typeof FORMAT;
  /** The id of the project they were copied in; their translations come along only within it. */
  readonly project: string;
  /** The texts of the copied lines and answers, by their names. */
  readonly texts: Readonly<Record<string, ClipText>>;
}

/** A text to begin for a pasted line or answer; the caller adds its name. */
export type PastedText = Omit<OwnedNewText, "label">;

/**
 * Returns the names of the texts of copied nodes.
 *
 * @param nodes - the nodes
 * @returns the names of the texts of their lines and answers
 */
function slotsOf(nodes: readonly NodeJson[]): string[] {
  const slots: string[] = [];
  for (const node of nodes) {
    if (node.kind === "line") slots.push(lineSlot(node.id));
    const answers = node.kind === "choice" && isObject(node.choice) && Array.isArray(node.choice.answers) ? (node.choice.answers as unknown[]) : [];
    for (const answer of answers) if (isObject(answer) && typeof answer.id === "string") slots.push(answerSlot(node.id, answer.id));
  }
  return slots;
}

/** The kinds of this module whose texts a copy carries: lines and answers, and kinds that have none. */
const CARRIED: ReadonlySet<string> = new Set(["line", "choice", "if", "change", "jump", "call", "end"]);

/**
 * Finds a node among copied ones whose texts a copy cannot carry: one another module added that has texts of its own,
 * or whose kind is not known here, and one of a kind this version does not know. Its words would stay with the
 * original, so a copy, pasted and the original deleted, would lose them; such a part is not copied.
 *
 * @param nodes - the copied nodes
 * @param kindOf - the kind of a node another module added; `undefined` while it is not known
 * @returns the first such node; `undefined` when every text comes along
 */
export function strandedIn(nodes: readonly NodeJson[], kindOf: (node: NodeJson) => NodeKindJson | undefined): NodeJson | undefined {
  return nodes.find((node) => (node.kind === "contributed" ? kindOf(node)?.texts !== false : !CARRIED.has(node.kind)));
}

/**
 * Copies a part with what lies in it and their texts.
 *
 * @param nodes - the stored nodes
 * @param id - the part
 * @param project - the id of the open project
 * @param read - reads a text as its field shows it, with its row
 * @returns the clip; `null` when the part is gone
 */
export function clipOf(nodes: readonly NodeJson[], id: string, project: string, read: (slot: string) => ClipText | null): Clip | null {
  const copied = copyParts(nodes, id);
  if (copied.nodes.length === 0) return null;
  const texts: Record<string, ClipText> = {};
  for (const slot of slotsOf(copied.nodes)) {
    const text = read(slot);
    if (text !== null) texts[slot] = text;
  }
  return { format: FORMAT, project, nodes: copied.nodes, texts };
}

/**
 * Tells whether a value is a row of a translation table.
 *
 * @param value - the value
 * @returns whether it is one
 */
function isRow(value: unknown): value is OwnedRowRef {
  return isObject(value) && typeof value.table === "string" && typeof value.entry === "string";
}

/**
 * Reads a clip from the clipboard. The clipboard is open to every program, so everything is checked.
 *
 * @param raw - what the clipboard holds as {@link CLIP_TYPE}
 * @returns the clip; `null` for anything else
 */
export function readClip(raw: string): Clip | null {
  let value: unknown;
  try {
    value = JSON.parse(raw);
  } catch {
    return null;
  }
  if (!isObject(value) || value.format !== FORMAT || typeof value.project !== "string" || !Array.isArray(value.nodes) || !isObject(value.texts)) return null;
  const nodes = value.nodes as unknown[];
  if (nodes.length === 0 || !nodes.every((node) => isObject(node) && typeof node.id === "string" && typeof node.kind === "string")) return null;
  const texts = Object.values(value.texts);
  if (!texts.every((text) => isObject(text) && typeof text.text === "string" && (text.row === null || isRow(text.row)))) return null;
  return value as unknown as Clip;
}

/**
 * Returns the texts the copies of pasted parts begin with. Within the project they were copied in, each keeps the row it
 * came from, so its translations come along; elsewhere only the words do.
 *
 * @param clip - the clip
 * @param fresh - the copies, from `freshParts`
 * @param project - the id of the open project
 * @returns the texts, in the order of the copies
 */
export function pastedTexts(clip: Clip, fresh: FreshParts, project: string): readonly PastedText[] {
  const pasted: PastedText[] = [];
  for (const [from, slot] of fresh.slots) {
    const text = clip.texts[from];
    const place = placeOf(slot);
    if (text === undefined || place === null) continue;
    pasted.push({ slot, text: text.text, place, copyOf: clip.project === project ? text.row : null });
  }
  return pasted;
}
