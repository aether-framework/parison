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
 * Which ways lead through a part of a conversation, as far as that is known.
 *
 * @packageDocumentation
 */

import type { NodeKindJson, OutcomeKindJson } from "../api.ts";
import { waysOf } from "../edit/place.ts";
import type { ToldNode } from "../play/wire.ts";
import type { NodeJson } from "../script/document.ts";

/** The ways through a part. */
export interface Ways {
  /** The ids of the ways, in the order to show them. */
  readonly list: readonly string[];
  /**
   * What is known of them: `all` of them; `own` when the part's own data decides and there may be more than those
   * listed; `held` when no module that is turned on knows the part, so nothing new may go in.
   */
  readonly known: "all" | "own" | "held";
}

/** Says which ways lead through a part, given the ways that parts already stand in. */
export type WaysThrough = (node: NodeJson, used: readonly string[]) => Ways;

/**
 * Returns a function that finds the ways through a part.
 *
 * @remarks
 * This is the only place that decides it. The ways that depend on a part's own data are known to the server alone;
 * until it has answered, the ways in use are shown, and the part says that it may have more. Hand it a `kindOf` from
 * {@link withToldWays} so that the server's answer counts.
 *
 * @param kindOf - finds the kind of a part another module adds; `undefined` while no such module is turned on
 * @returns the function
 */
export function waysThrough(kindOf: (node: NodeJson) => NodeKindJson | undefined): WaysThrough {
  return (node, used) => {
    const own = waysOf(node);
    if (own !== null) return { list: own, known: "all" };
    const kind = kindOf(node);
    if (kind === undefined) return { list: used, known: "held" };
    const named = kind.outcomes?.map((outcome) => outcome.id) ?? [];
    return { list: [...new Set([...named, ...used])], known: kind.outcomes === undefined && kind.container ? "own" : "all" };
  };
}

/**
 * Returns a function that finds the kind of a part with the ways the server read from the part's own data.
 *
 * @remarks
 * A part the server knows the ways of gets them as the outcomes of its kind, in the server's order and with their
 * titles. A part whose ways the server does not know, because its module is off there, cannot read the data or the
 * answer had no room, has no kind, so nothing new goes in. A part the server was not asked about keeps its kind.
 *
 * @param kindOf - finds the kind of a part another module adds
 * @param told - what the server answered for the parts as they stand now, by id
 * @returns the function
 */
export function withToldWays(
  kindOf: (node: NodeJson) => NodeKindJson | undefined,
  told: ReadonlyMap<string, ToldNode>,
): (node: NodeJson) => NodeKindJson | undefined {
  const known = new Map<string, NodeKindJson | undefined>();
  return (node) => {
    const kind = kindOf(node);
    const answer = told.get(node.id);
    if (kind === undefined || answer === undefined) return kind;
    if (answer.state !== "known") return undefined;
    // The same object for the same part, so that what is drawn from it stays the same.
    if (known.has(node.id)) return known.get(node.id);
    const outcomes = answer.ways.map((way): OutcomeKindJson => (way.title === undefined ? { id: way.outcome } : { id: way.outcome, title: { ...way.title.translations, en: way.title.translations.en ?? way.title.text } }));
    const withWays = { ...kind, outcomes };
    known.set(node.id, withWays);
    return withWays;
  };
}
