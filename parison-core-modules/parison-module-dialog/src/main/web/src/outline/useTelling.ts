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
 * What the rows of a conversation say: names of speakers, faces, scenes and parts, read once for all rows.
 *
 * @packageDocumentation
 */

import { useDescribedContributions, useLanguage } from "@parison/module-sdk";
import { useCallback, useMemo } from "react";

import type { NodeKindJson } from "../api.ts";
import { messages } from "../messages.ts";
import type { DialogContent, NodeJson } from "../script/document.ts";
import { isObject } from "../script/document.ts";
import { kindOf as kindIn } from "../script/Row.tsx";
import { useSpeakers } from "../script/useSpeakers.ts";
import type { SpeakerName } from "../script/useSpeakers.ts";
import type { Colleague } from "./here/colleagues.ts";
import { hiddenIn, plainName } from "./tree/telling.ts";
import type { TellingOptions } from "./tree/telling.ts";
import { characterOf, useCharacters, useKnown } from "./useCast.ts";

/** The kinds of parts other modules add. */
export interface Kinds {
  /** Whether they are known. */
  readonly are: "ready" | "loading" | "failed";
  /** The kinds; empty unless they are known. */
  readonly list: readonly NodeKindJson[];
  /** Finds the kind of a part. */
  readonly of: (node: NodeJson) => NodeKindJson | undefined;
}

/**
 * Returns the kinds of parts other modules add.
 *
 * @returns the kinds, and whether they are known
 */
export function useKinds(): Kinds {
  const described = useDescribedContributions<NodeKindJson>("core.dialog/nodes@1");
  return useMemo(() => {
    const list = described.status === "ready" ? described.items.map((item) => item.data) : [];
    const byType = new Map(list.map((kind) => [kind.type, kind] as const));
    const are = described.status === "ready" || described.status === "loading" ? described.status : "failed";
    return { are, list, of: (node) => kindIn(node, byType) };
  }, [described]);
}

/**
 * Returns a function that names the face of a line.
 *
 * @param dialog - the conversation
 * @returns names the face, or returns `undefined` for the usual one; a face is only said to be gone once it is certain
 */
function useFaces(dialog: DialogContent): (line: unknown) => string | undefined {
  const t = messages.useT();
  const characters = useCharacters();
  const { cast } = dialog;
  return useMemo(() => {
    const members = new Map(cast.filter(isObject).map((member) => [member.id, characterOf(member)] as const));
    const known = characters?.state === "ready" ? new Map(characters.value.map((each) => [each.id, each] as const)) : null;
    return (line) => {
      if (!isObject(line) || !isObject(line.expression) || typeof line.expression.expression !== "string") return undefined;
      const { expression } = line.expression;
      const who = typeof line.speaker === "string" ? members.get(line.speaker) : undefined;
      const character = who === undefined ? undefined : known?.get(who);
      if (character === undefined) return t("outline.faceChosen");
      const face = character.expressions.find((each) => each.id === expression);
      return face === undefined ? t("outline.faceGone") : (face.name ?? t("outline.faceUnnamed"));
    };
  }, [cast, characters, t]);
}

/** What {@link useTelling} reads. */
export interface TellingSources {
  /** The conversation. */
  readonly dialog: DialogContent;
  /** The number of every part among its kind. */
  readonly numbers: ReadonlyMap<string, number>;
  /** The kinds of parts other modules add. */
  readonly kinds: Kinds;
  /** The ids of the parts whose inside is hidden. */
  readonly folded: ReadonlySet<string>;
  /** The colleagues who have the conversation open. */
  readonly colleagues: readonly Colleague[];
}

/**
 * Returns what the rows read to say what they are.
 *
 * @param sources - the conversation and what is around it
 * @returns the strings and the names, the same object until one of them changed
 */
export function useTelling({ dialog, numbers, kinds, folded, colleagues }: TellingSources): TellingOptions {
  const t = messages.useT();
  const language = useLanguage();
  const speakers = useSpeakers(dialog.cast);
  const nameOf: (member: unknown) => SpeakerName = speakers;
  const faceOf = useFaces(dialog);
  const scenes = useKnown("core.cutscene", "scene");
  const { nodes } = dialog;
  const parts = useMemo(() => new Map(nodes.filter(isObject).map((node) => [node.id, node] as const)), [nodes]);
  const partOf = useCallback((id: unknown) => (typeof id === "string" ? parts.get(id) : undefined), [parts]);
  const hidden = useMemo(() => hiddenIn(nodes, folded), [nodes, folded]);
  const others = useMemo(() => {
    const at = new Map<string, readonly string[]>();
    for (const { at: row, person } of colleagues) {
      const there = row === null ? [] : (at.get(row) ?? []);
      if (row !== null && !there.includes(person.displayName)) at.set(row, [...there, person.displayName]);
    }
    return at;
  }, [colleagues]);
  const partName = useCallback((node: NodeJson) => plainName(node, numbers.get(node.id), { t, language, kindOf: kinds.of }), [numbers, t, language, kinds]);
  return useMemo(
    () => ({ t, language, nameOf, faceOf, partOf, partName, kindOf: kinds.of, kindsAre: kinds.are, scenes, hidden, others }),
    [t, language, nameOf, faceOf, partOf, partName, kinds, scenes, hidden, others],
  );
}
