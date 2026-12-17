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
 * The dialog document type in the browser and how its content is read.
 *
 * @packageDocumentation
 */

import { documentType } from "@parison/module-sdk";
import type { ArrayMatch, ContentContext, ContentProblem, DocumentTypeRef, JsonPath } from "@parison/module-sdk";

import type { ParticipantJson } from "../api.ts";
import { messages } from "../messages.ts";
import type { CATALOGS } from "../messages.ts";

/** A node as it is stored: where it stands, what kind it is and the fields of that kind. */
export interface NodeJson {
  /** The id, unique in its conversation. */
  readonly id: string;
  /** The way through another node it belongs to; absent or `null` at the top of the conversation. */
  readonly in?: {
    /** The id of the node that holds it. */
    readonly node: string;
    /** The way through that node: the id of an answer, `then` or `otherwise`. */
    readonly outcome: string;
  } | null;
  /** The name somebody gave it; absent or `null` for none. */
  readonly name?: string | null;
  /** The kind, such as `line`; one this version does not know is possible. */
  readonly kind: string;
  /** The fields of the kind. */
  readonly [field: string]: unknown;
}

/** A conversation as it is stored. The nodes are in one list, in reading order. */
export interface DialogContent {
  /** The key the game knows it by. */
  readonly key: string;
  /** Who takes part. */
  readonly cast: readonly ParticipantJson[];
  /** The nodes. */
  readonly nodes: readonly NodeJson[];
}

/**
 * Tells whether a value is a JSON object.
 *
 * @param value - the value
 * @returns whether it has fields
 */
export function isObject(value: unknown): value is Readonly<Record<string, unknown>> {
  return typeof value === "object" && value !== null && !Array.isArray(value);
}

/**
 * Reads the content of a dialog, filling a list that is missing with an empty one and keeping every property it does
 * not know.
 *
 * @param content - the stored content
 * @returns the conversation
 * @throws TypeError when the content is not an object
 */
export function parseDialog(content: unknown): DialogContent {
  if (!isObject(content)) throw new TypeError("A dialog is an object.");
  const list = (name: string): unknown[] => (Array.isArray(content[name]) ? (content[name] as unknown[]) : []);
  return { ...content, key: typeof content.key === "string" ? content.key : "", cast: list("cast"), nodes: list("nodes") } as DialogContent;
}

/**
 * Says how the lists of a conversation are matched when two people's changes meet: nodes and the cast by their id.
 * Where a node lies is one value, and so is who somebody is: two people who moved one line below two answers are asked,
 * and it never ends up where nobody put it.
 *
 * @param path - the place of the list
 * @param sides - the list before, the person's and the other
 * @returns how to match it, or `undefined` for the default, which matches answers by their id
 */
export function matchDialogArray(
  path: JsonPath,
  sides: { readonly base: readonly unknown[]; readonly mine: readonly unknown[]; readonly theirs: readonly unknown[] },
): ArrayMatch | undefined {
  const groups = path.length !== 1 ? undefined : path[0] === "nodes" ? [["in"]] : path[0] === "cast" ? [["who"]] : undefined;
  // A list with an element without an id is left to the default, which keeps it in one piece.
  const named = [...sides.base, ...sides.mine, ...sides.theirs].every((element) => isObject(element) && typeof element.id === "string");
  return groups === undefined || !named ? undefined : { key: "id", together: groups };
}

/**
 * Writes a value as text that is the same for equal values, whatever the order of their fields.
 *
 * @param value - the value
 * @returns the text
 */
function textOf(value: unknown): string {
  return JSON.stringify(value, (_name, inner: unknown) => (isObject(inner) ? Object.fromEntries(Object.entries(inner).sort(([left], [right]) => (left < right ? -1 : 1))) : inner)) ?? "";
}

/** What was at a place before, the person's object there and the other. */
interface Sides {
  /** What both started from, if anything. */
  readonly base: unknown;
  /** The person's object. */
  readonly mine: Readonly<Record<string, unknown>>;
  /** The other object. */
  readonly theirs: Readonly<Record<string, unknown>>;
}

/**
 * Tells whether both sides changed who speaks a line or with which face, differently. A face belongs to a character,
 * so the speaker of one person never gets the face the other chose for somebody else.
 *
 * @param sides - the line before, the person's and the other
 * @returns whether the line merges as a whole
 */
function isTornLine(sides: Sides): boolean {
  const spoken = (side: unknown): string => textOf(isObject(side) ? [side.speaker, side.expression] : []);
  const [before, mine, theirs] = [spoken(sides.base), spoken(sides.mine), spoken(sides.theirs)];
  return mine !== before && theirs !== before && mine !== theirs;
}

/**
 * Says which objects of a conversation are one value when two people's changes meet. The conversation, its nodes, a
 * line, a choice with its answers, the data of a node of another module and the cast merge field by field. Every other
 * object is one value: where a node lies, who somebody is, a condition, a reference. A node that one person made
 * another kind of node, or that the other did, is one value as well, so its fields never mix two kinds.
 *
 * @remarks
 * This holds for nodes of a kind this version does not know, too: each field merges on its own, and a field that is an
 * object is one value.
 *
 * @param path - the place of the object
 * @param sides - what was there before, the person's object and the other
 * @returns whether it merges as a whole
 */
export function isOneDialogValue(path: JsonPath, sides: Sides): boolean {
  if (path.length === 0) return false;
  if (typeof path.at(-1) === "object") return path.length === 2 && path[0] === "nodes" && sides.mine.kind !== sides.theirs.kind;
  if (path[0] !== "nodes" || path.length < 3) return true;
  if (path.length === 4) return path[2] !== "payload" || path[3] !== "data";
  if (path.length > 4 || path[2] === "choice") return path.length > 4;
  if (path[2] === "line") return isTornLine(sides);
  return path[2] !== "payload" || sides.mine.$payload !== sides.theirs.$payload || sides.mine.version !== sides.theirs.version;
}

/** The form of the id of a node, a cast member or an answer: 1 to 36 characters. */
const PART_ID = /^[a-z0-9][a-z0-9_-]{0,35}$/u;

/**
 * Tells whether a value can be the id of a node, a cast member or an answer: 1 to 36 lower-case letters, digits,
 * underscores and hyphens, starting with a letter or a digit.
 *
 * @remarks
 * An editor never makes an id up and never counts one up: two people who are offline would pick the same one, and their
 * two nodes would meet as one. It takes every new id from `stableId()` of `@parison/module-sdk`.
 *
 * @param id - the value
 * @returns whether it can be an id
 */
export function isPartId(id: unknown): id is string {
  return typeof id === "string" && PART_ID.test(id);
}

/**
 * Tells whether an optional text is stored as one.
 *
 * @param value - the stored value
 * @returns whether it is missing, `null` or a text
 */
function isOptionalText(value: unknown): boolean {
  return value === undefined || value === null || typeof value === "string";
}

/**
 * Finds everything for which the server would refuse a conversation, so the person reads what it is and where instead
 * of seeing every later change stay unsaved.
 *
 * @remarks
 * It accepts exactly what the server accepts, which `dialog-cases.json` in the module's test resources pins for both
 * sides. A node or a cast member that cannot be read is no problem: the server keeps it as it is, and so does the
 * browser.
 *
 * @param content - the conversation
 * @param context - the language to write in
 * @returns the problems with their places; none when the server accepts it
 */
export function dialogProblems(content: DialogContent, context: ContentContext): readonly ContentProblem[] {
  const problems: ContentProblem[] = [];
  const report = (path: JsonPath, key: ProblemKey, values: Readonly<Record<string, string>> = {}): void => {
    problems.push({ path, message: messages.translate(`problem.${key}`, values, context.language) });
  };
  const raw = content as unknown as Readonly<Record<string, unknown>>;
  for (const key of ["key", "note"] as const) if (!isOptionalText(raw[key])) report([key], key);
  const list = (key: "cast" | "nodes", names: { readonly id: ProblemKey; readonly twice: ProblemKey; readonly shape: ProblemKey }): void => {
    const stored = raw[key];
    if (stored === undefined || stored === null) return;
    if (!Array.isArray(stored)) return report([key], key);
    const first = new Map<string, number>();
    for (const [index, each] of (stored as readonly unknown[]).entries()) {
      const path = [key, index];
      const number = String(index + 1);
      if (!isObject(each)) {
        report(path, names.shape, { number });
        continue;
      }
      if (!isPartId(each.id)) report(path, names.id, { number, id: typeof each.id === "string" ? each.id : "" });
      else if (first.has(each.id)) report(path, names.twice, { first: String(first.get(each.id)), number, id: each.id });
      else first.set(each.id, index + 1);
      if (key === "cast") continue;
      if (!isOptionalText(each.name)) report([...path, "name"], "name", { number });
      const place = each.in;
      if (place !== undefined && place !== null && !(isObject(place) && isOptionalText(place.node) && isOptionalText(place.outcome))) report([...path, "in"], "place", { number });
    }
  };
  list("cast", { id: "castId", twice: "castTwice", shape: "castShape" });
  list("nodes", { id: "nodeId", twice: "nodeTwice", shape: "nodeShape" });
  return problems;
}

/** The messages of {@link dialogProblems}. */
type ProblemKey = keyof (typeof CATALOGS)["en"]["problem"];

/** The dialog document: a conversation. */
export const DIALOG_DOCUMENT: DocumentTypeRef<DialogContent> = documentType<DialogContent>("core.dialog", "dialog", {
  parse: parseDialog,
  matchArray: matchDialogArray,
  isOneValue: isOneDialogValue,
  validate: dialogProblems,
});
