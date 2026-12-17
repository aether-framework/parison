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
 * The answers of a choice: adding, changing, removing and ordering them.
 *
 * @packageDocumentation
 */

import type { AnswerJson } from "../api.ts";
import { isObject } from "../script/document.ts";
import type { NodeJson } from "../script/document.ts";
import { answersOf } from "../script/script.ts";
import { edit, MOST_ANSWERS } from "./edit.ts";
import type { DialogEdit } from "./edit.ts";
import { isNode, nodeOf, placeOf, withInner } from "./place.ts";
import { putBack, replaced } from "./nodes.ts";
import { withField } from "./stored.ts";

/**
 * Returns the stored list of a choice's answers, with the ones nobody here can read in their places.
 *
 * @param node - the choice
 * @returns the list as it is stored; empty when it is damaged
 */
function storedAnswers(node: NodeJson): readonly unknown[] {
  return isObject(node.choice) && Array.isArray(node.choice.answers) ? (node.choice.answers as unknown[]) : [];
}

/**
 * Returns a choice with other answers.
 *
 * @param node - the choice
 * @param answers - the whole list
 * @returns the node
 */
function answering(node: NodeJson, answers: readonly unknown[]): NodeJson {
  return { ...node, choice: { ...(isObject(node.choice) ? node.choice : {}), answers } };
}

/**
 * Finds an answer in the stored list.
 *
 * @param answers - the stored list
 * @param id - the id of the answer
 * @returns its place, or -1
 */
function indexOf(answers: readonly unknown[], id: string): number {
  return answers.findIndex((answer) => isObject(answer) && answer.id === id);
}

/**
 * Adds an answer.
 *
 * @param choice - the choice
 * @param answer - the answer with a new id, from `stableId()`
 * @param after - the answer it comes after, or `null` for the first place; absent or gone for the last place
 * @returns the edit
 */
export function addAnswer(choice: string, answer: AnswerJson, after?: string | null): DialogEdit {
  return edit({ name: "addAnswer" }, (dialog) => {
    const node = nodeOf(dialog.nodes, choice);
    if (node?.kind !== "choice") return "gone";
    const answers = storedAnswers(node);
    if (indexOf(answers, answer.id) !== -1) return "nothing";
    if (answers.length >= MOST_ANSWERS) return "too-many-answers";
    const found = typeof after === "string" ? indexOf(answers, after) : -1;
    const at = after === null ? 0 : found === -1 ? answers.length : found + 1;
    return replaced(dialog, node, answering(node, answers.toSpliced(at, 0, answer)));
  });
}

/**
 * Changes one field of an answer: when it is offered, what it changes, whether it can be given only once.
 *
 * @param choice - the choice
 * @param id - the answer
 * @param field - the name of the field
 * @param value - the value; `undefined` takes the field away
 * @returns the edit; changes of the same field that follow one another are undone together
 */
export function changeAnswer(choice: string, id: string, field: "when" | "effects" | "once", value: unknown): DialogEdit {
  return edit({ name: "change", coalesce: `${choice}.${id}.${field}` }, (dialog) => {
    const node = nodeOf(dialog.nodes, choice);
    const answers = node?.kind === "choice" ? storedAnswers(node) : [];
    const at = indexOf(answers, id);
    if (node === undefined || at === -1) return "gone";
    const before = answers[at] as object;
    const changed = withField(before, field, value);
    return changed === before ? "nothing" : replaced(dialog, node, answering(node, answers.with(at, changed)));
  });
}

/**
 * Removes an answer with the nodes in it.
 *
 * @param choice - the choice
 * @param id - the answer
 * @returns the edit
 */
export function removeAnswer(choice: string, id: string): DialogEdit {
  return edit({ name: "removeAnswer" }, (dialog) => {
    const node = nodeOf(dialog.nodes, choice);
    const answers = node?.kind === "choice" ? storedAnswers(node) : [];
    const at = indexOf(answers, id);
    if (node === undefined || at === -1) return "gone";
    const inner = innerOfAnswer(dialog.nodes, choice, id);
    // A choice that stands inside its own answer stays: it loses the answer, not itself.
    const left = dialog.nodes.filter((each) => !isNode(each) || each === node || !inner.has(each.id));
    return replaced({ ...dialog, nodes: left }, node, answering(node, answers.toSpliced(at, 1)));
  });
}

/**
 * Returns everything that lies in an answer.
 *
 * @param nodes - the stored nodes
 * @param choice - the choice
 * @param id - the answer
 * @returns the ids of the nodes
 */
export function innerOfAnswer(nodes: readonly NodeJson[], choice: string, id: string): ReadonlySet<string> {
  const roots = nodes.filter((node) => isNode(node) && placeOf(node)?.node === choice && placeOf(node)?.outcome === id);
  return withInner(nodes, roots.map((node) => node.id));
}

/**
 * Moves an answer one place among the others; what lies in it goes with it.
 *
 * @param choice - the choice
 * @param id - the answer
 * @param by - 1 for down, -1 for up
 * @returns the edit
 */
export function moveAnswer(choice: string, id: string, by: 1 | -1): DialogEdit {
  return edit({ name: "moveAnswer" }, (dialog) => {
    const node = nodeOf(dialog.nodes, choice);
    if (node?.kind !== "choice") return "gone";
    const answers = storedAnswers(node);
    const readable = answersOf(node);
    const from = indexOf(answers, id);
    if (from === -1) return "gone";
    const other = readable[readable.findIndex((answer) => answer.id === id) + by];
    if (other === undefined) return "nothing";
    const to = answers.indexOf(other);
    return replaced(dialog, node, answering(node, answers.toSpliced(from, 1).toSpliced(to, 0, answers[from])));
  });
}

/**
 * Puts back an answer somebody removed while its choice stayed, with what stood in it.
 *
 * @param before - the nodes as they were stored before
 * @param choice - the choice
 * @param id - the answer
 * @returns the edit: the answer stands behind the nearest one that stood before it
 */
export function putBackAnswer(before: readonly NodeJson[], choice: string, id: string): DialogEdit {
  return edit({ name: "bringBack" }, (dialog) => {
    const was = nodeOf(before, choice);
    const now = nodeOf(dialog.nodes, choice);
    if (was === undefined || now?.kind !== "choice") return "gone";
    const answers = answersOf(was);
    const at = answers.findIndex((answer) => answer.id === id);
    const answer = answers[at];
    if (answer === undefined || answersOf(now).some((each) => each.id === id)) return "nothing";
    const added = addAnswer(choice, answer, answers.slice(0, at).findLast((each) => answersOf(now).some((there) => there.id === each.id))?.id ?? null);
    const refused = added.refused(dialog);
    if (refused !== null) return refused;
    const inner = before.filter((node) => isNode(node) && placeOf(node)?.node === choice && placeOf(node)?.outcome === id);
    return inner.reduce((open, node) => putBack(before, node.id).apply(open), added.apply(dialog));
  });
}
