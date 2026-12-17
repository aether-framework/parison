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
 * Who takes part in a conversation: starting one, adding somebody and taking somebody out.
 *
 * @packageDocumentation
 */

import type { ParticipantJson } from "../api.ts";
import { edit } from "./edit.ts";
import { isObject, isPartId } from "../script/document.ts";
import type { DialogEdit } from "./edit.ts";
import { addNode, changeSpeaker } from "./nodes.ts";

/**
 * Returns a text that is the same for the same person in two casts.
 *
 * @param who - who it is
 * @returns the text; the kind of a character reference does not count
 */
export function samePerson(who: unknown): string {
  const character = isObject(who) && isObject(who.character) ? who.character.document : undefined;
  return typeof character === "string" ? `character ${character}` : JSON.stringify(who);
}

/**
 * Finds somebody in a cast.
 *
 * @param cast - the cast
 * @param who - who to look for
 * @returns the cast member, or `undefined`
 */
export function memberOf(cast: readonly ParticipantJson[], who: unknown): ParticipantJson | undefined {
  const wanted = samePerson(who);
  return cast.find((member) => isObject(member) && samePerson(member.who) === wanted);
}

/**
 * Gives a character page the same id in every cast, so that two people who add the same one at once meet as
 * one member instead of two.
 *
 * @param member - who, with an id
 * @returns the member; the id of the character page, when it can be an id; else as it came
 */
function named(member: ParticipantJson): ParticipantJson {
  const who: unknown = member.who;
  if (!isObject(who)) return member;
  const id = isObject(who.character) ? who.character.document : undefined;
  return isPartId(id) ? { ...member, id } : member;
}

/**
 * Adds somebody to the cast.
 *
 * @param member - who, with a new id; a character page gets the same id wherever it joins
 * @returns the edit; nothing happens when the same one is in the cast already
 */
export function addToCast(member: ParticipantJson): DialogEdit {
  const joining = named(member);
  return edit({ name: "cast" }, (dialog) =>
    dialog.cast.some((known) => isObject(known) && known.id === joining.id) || memberOf(dialog.cast, joining.who) !== undefined ? "nothing" : { ...dialog, cast: [...dialog.cast, joining] },
  );
}

/**
 * Gives a line to somebody, who joins the cast when they are not in it.
 *
 * @param line - the id of the line
 * @param who - who speaks
 * @param id - the id they get when they join
 * @returns the edit, one step of the undo history
 */
export function speakAs(line: string, who: ParticipantJson["who"], id: string): DialogEdit {
  return edit({ name: "speaker" }, (dialog) => {
    const joining = addToCast({ id, who }).apply(dialog);
    const change = changeSpeaker(line, memberOf(joining.cast, who)?.id);
    return change.refused(joining) ?? change.apply(joining);
  });
}

/**
 * Takes somebody out of the cast. Their lines stay as they are and say that the speaker is not in the cast.
 *
 * @param id - the cast member
 * @returns the edit
 */
export function removeFromCast(id: string): DialogEdit {
  return edit({ name: "cast" }, (dialog) => {
    const left = dialog.cast.filter((member) => !isObject(member) || member.id !== id);
    return left.length === dialog.cast.length ? "gone" : { ...dialog, cast: left };
  });
}

/**
 * Gives somebody without a character page another name.
 *
 * @param id - the cast member
 * @param name - the name
 * @returns the edit; nothing happens to a character, whose name belongs to its own page
 */
export function renameInCast(id: string, name: string): DialogEdit {
  return edit({ name: "cast" }, (dialog) => {
    const member = dialog.cast.find((each) => isObject(each) && each.id === id);
    const who: unknown = member?.who;
    if (member === undefined || !isObject(who) || typeof who.extra !== "string") return "gone";
    if (who.extra === name || name.trim() === "") return "nothing";
    return { ...dialog, cast: dialog.cast.map((each) => (each === member ? { ...member, who: { ...who, extra: name } } : each)) };
  });
}

/**
 * Starts an empty conversation: who talks, and the first line for the first of them.
 *
 * @param cast - who talks, in order, each with a new id
 * @param line - the id of the first line
 * @returns the edit; when a colleague started in the meantime, only those who are missing join the cast
 */
export function startDialog(cast: readonly ParticipantJson[], line: string): DialogEdit {
  return edit({ name: "start", mark: line }, (dialog) => {
    const added = cast.reduce((now, member) => addToCast(member).apply(now), dialog);
    if (dialog.nodes.length > 0) return added;
    const first = memberOf(added.cast, cast[0]?.who)?.id;
    return addNode({ id: line, kind: "line", line: first === undefined ? {} : { speaker: first } }).apply(added);
  });
}
