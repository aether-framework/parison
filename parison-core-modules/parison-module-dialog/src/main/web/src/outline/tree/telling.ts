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
 * What a row of the outline says, as plain texts, so that a row is drawn again only when one of them changed.
 *
 * @packageDocumentation
 */

import type { NodeKindJson } from "../../api.ts";
import { EASY_ANSWERS } from "../../edit/edit.ts";
import type { messages } from "../../messages.ts";
import { isObject } from "../../script/document.ts";
import type { NodeJson } from "../../script/document.ts";
import { answersOf } from "../../script/script.ts";
import type { SpeakerName } from "../../script/useSpeakers.ts";
import type { Row } from "../rows.ts";
import type { KnownDocuments } from "../useCast.ts";

/** The function that writes the module's strings. */
type Translate = ReturnType<typeof messages.useT>;

/** A text in several languages, always with `en`. */
type Titles = Readonly<Record<string, string>> | undefined;

/** What a row says. */
export interface Telling {
  /** What it is or does, or what its words are called as long as they are not there. */
  readonly main: string;
  /** Whether somebody has to look at it. */
  readonly broken: boolean;
  /** Who speaks; absent for everything but a line. */
  readonly speaker?: string;
  /** Whether somebody has to look at who speaks. */
  readonly speakerBroken?: boolean;
  /** Which face the speaker makes; absent for the usual one. */
  readonly face?: string;
  /** When an answer is offered; absent when it always is. */
  readonly when?: string;
  /** What an answer changes; absent when it changes nothing. */
  readonly effects?: string;
  /** What else there is to know, a line for each. */
  readonly notes?: string;
  /** The colleagues who are there. */
  readonly others?: string;
}

/** What {@link tellingOf} reads beside the row. */
export interface TellingOptions {
  /** Writes the module's strings. */
  readonly t: Translate;
  /** The language of the person. */
  readonly language: string;
  /** Names somebody by the id in the cast. */
  readonly nameOf: (member: unknown) => SpeakerName;
  /** Names the face of a line, or returns `undefined` for the usual one. */
  readonly faceOf: (line: unknown) => string | undefined;
  /** Finds a part by its id. */
  readonly partOf: (id: unknown) => NodeJson | undefined;
  /** Names a part the way people call it. */
  readonly partName: (node: NodeJson) => string;
  /** Finds the kind of a part another module adds. */
  readonly kindOf: (node: NodeJson) => NodeKindJson | undefined;
  /** Whether the kinds other modules add are known; as long as they are not, nothing says that a module is turned off. */
  readonly kindsAre: "ready" | "loading" | "failed";
  /** The project's scenes. */
  readonly scenes: KnownDocuments;
  /** How many parts are hidden in each part whose inside is hidden. */
  readonly hidden: ReadonlyMap<string, number>;
  /** The names of the colleagues at each row. */
  readonly others: ReadonlyMap<string, readonly string[]>;
}

/**
 * Tells whether a condition is stored that can fail; a list of no conditions always holds.
 *
 * @param when - the stored condition
 * @returns whether it can fail
 */
export function canFail(when: unknown): boolean {
  if (when === undefined) return false;
  return !(isObject(when) && Array.isArray(when.all) && when.all.length === 0);
}

/**
 * Picks a text in the person's language.
 *
 * @param titles - the text by language
 * @param language - the language
 * @returns the text, in English when there is no other, or `undefined`
 */
export function inLanguage(titles: Titles, language: string): string | undefined {
  return titles?.[language] ?? titles?.en;
}

/**
 * Names a way through a part.
 *
 * @param node - the part
 * @param outcome - the way
 * @param options - the strings and the kinds
 * @returns the name in the words of the module that knows it
 */
export function wayName(node: NodeJson, outcome: string, options: Pick<TellingOptions, "t" | "language" | "kindOf">): string {
  const { t } = options;
  const number = answersOf(node).findIndex((answer) => answer.id === outcome) + 1;
  if (number > 0) return t("node.answer", { number });
  if (node.kind === "if" && (outcome === "then" || outcome === "otherwise")) return t(`node.${outcome}`);
  const title = inLanguage(options.kindOf(node)?.outcomes?.find((each) => each.id === outcome)?.title, options.language);
  return title ?? (outcome === "inside" ? t("node.inside") : t("outline.wayUnnamed", { way: outcome }));
}

/**
 * Says what a call does.
 *
 * @param node - the call
 * @param options - the strings and the scenes
 * @returns the words, whether the scene is gone, and what else there is to know
 */
function callOf(node: NodeJson, { t, scenes }: TellingOptions): Telling {
  const id = isObject(node.scene) ? node.scene.document : undefined;
  const scene = scenes.list.find((each) => each.id === id);
  const notes = node.waits === true ? undefined : t("outline.goesAlong");
  const gone = scene === undefined && scenes.status === "ready";
  const main = scene !== undefined ? t("outline.callScene", { name: scene.name }) : t(gone ? "outline.callGone" : scenes.status === "failed" ? "outline.callFailed" : "outline.callLoading");
  return { main, broken: gone, ...(notes === undefined ? {} : { notes }) };
}

/**
 * Says what a part is or does.
 *
 * @param node - the part
 * @param options - the strings and the conversation
 * @returns what its row says
 */
function partOf(node: NodeJson, options: TellingOptions): Telling {
  const { t } = options;
  const name = typeof node.name === "string" && node.name !== "" ? node.name : undefined;
  const named = (what: string, broken = false): Telling => (name === undefined ? { main: what, broken } : { main: name, broken, notes: what });
  switch (node.kind) {
    case "line": {
      if (!isObject(node.line)) break;
      const speaker = options.nameOf(node.line.speaker);
      const face = options.faceOf(node.line);
      return {
        main: options.partName(node),
        broken: false,
        speaker: speaker.text,
        speakerBroken: speaker.broken,
        ...(face === undefined ? {} : { face }),
        ...(node.line.voice === undefined ? {} : { notes: t("node.voice") }),
      };
    }
    case "choice": {
      const many = answersOf(node).length > EASY_ANSWERS ? t("outline.easy", { count: EASY_ANSWERS }) : undefined;
      const told = named(t("node.chooses"));
      return many === undefined ? told : { ...told, notes: told.notes === undefined ? many : `${told.notes}\n${many}` };
    }
    case "if":
      return named(t("node.if"));
    case "change":
      if (!Array.isArray(node.effects)) break;
      return named(node.effects.length === 0 ? t("node.changesNothing") : t("node.changes", { count: node.effects.length }));
    case "jump": {
      const target = options.partOf(node.target);
      return target === undefined ? { main: t("node.jumpLost"), broken: true } : named(t("node.jump", { place: options.partName(target) }));
    }
    case "call": {
      const told = callOf(node, options);
      return name === undefined ? told : { ...told, main: name, notes: told.notes === undefined ? told.main : `${told.main}\n${told.notes}` };
    }
    case "end":
      return named(t("node.end"));
    case "contributed": {
      const kind = options.kindOf(node);
      if (kind === undefined) {
        const why = { ready: "outline.held", loading: "outline.addedLoading", failed: "outline.addedFailed" } as const;
        return { main: name ?? t("outline.added"), broken: false, notes: t(why[options.kindsAre]) };
      }
      return named(inLanguage(kind.title as Titles, options.language) ?? t("outline.added"));
    }
  }
  return { main: name ?? t("node.unknown"), broken: false, ...(name === undefined ? {} : { notes: t("node.unknown") }) };
}

/**
 * Names a part in a few words, for a sentence about it: by its own name, else by what it is.
 *
 * @param node - the part
 * @param number - which part of its kind it is, when that is known
 * @param options - the strings and the kinds
 * @returns the name
 */
export function plainName(node: NodeJson, number: number | undefined, options: Pick<TellingOptions, "t" | "language" | "kindOf">): string {
  const { t } = options;
  if (typeof node.name === "string" && node.name.trim() !== "") return node.name;
  switch (node.kind) {
    case "line":
    case "choice":
      return number === undefined ? t("node.place") : t(`node.${node.kind}`, { number });
    case "if":
    case "end":
      return t(`node.${node.kind}`);
    case "change":
      return t("act.addChange");
    case "jump":
      return t("act.addJump");
    case "call":
      return t("act.addCall");
    case "contributed":
      return inLanguage(options.kindOf(node)?.title as Titles, options.language) ?? t("outline.added");
    default:
      return t("node.place");
  }
}

/**
 * Says what a row of the outline says.
 *
 * @param row - the row
 * @param options - the strings and the conversation
 * @returns its texts
 */
export function tellingOf(row: Row, options: TellingOptions): Telling {
  const { t } = options;
  const who = options.others.get(row.key);
  const others = who === undefined ? {} : { others: t("outline.colleague", { names: who.join(", ") }) };
  switch (row.is) {
    case "part": {
      const told = partOf(row.node, options);
      const more = [told.notes, row.known === "own" ? t("outline.ownWays") : undefined, row.folded ? t("outline.hidden", { count: options.hidden.get(row.node.id) ?? 0 }) : undefined].filter((note) => note !== undefined);
      return { ...told, ...(more.length === 0 ? {} : { notes: more.join("\n") }), ...others };
    }
    case "answer": {
      const { answer } = row;
      const count = Array.isArray(answer.effects) ? answer.effects.length : 0;
      return {
        main: t("node.answer", { number: row.number }),
        broken: false,
        ...(canFail(answer.when) ? { when: t("node.when") } : {}),
        ...(count === 0 ? {} : { effects: t("node.changes", { count }) }),
        ...(answer.once === true ? { notes: t("node.once") } : {}),
        ...others,
      };
    }
    case "way":
      return { main: wayName(row.node, row.outcome, options), broken: false, ...others };
    case "new": {
      const holder = options.partOf(row.place?.node);
      if (holder === undefined) return { main: t(row.size === 1 ? "outline.first" : "outline.next"), broken: false, ...others };
      const goesOn = holder.kind === "choice" || holder.kind === "if";
      return { main: t("outline.inside"), broken: false, notes: goesOn ? t("outline.goesOn", { place: options.partName(holder) }) : t("outline.nothing"), ...others };
    }
  }
}

/**
 * Tells whether two rows say the same.
 *
 * @param left - what it said
 * @param right - what it says now
 * @returns whether nothing changed
 */
export function sameTelling(left: Telling, right: Telling): boolean {
  const fields = new Set([...Object.keys(left), ...Object.keys(right)]) as ReadonlySet<keyof Telling>;
  return [...fields].every((field) => left[field] === right[field]);
}

/**
 * Counts the parts in each part whose inside is hidden.
 *
 * @param nodes - the parts
 * @param folded - the ids of those whose inside is hidden
 * @returns how many are in each
 */
export function hiddenIn(nodes: readonly NodeJson[], folded: ReadonlySet<string>): ReadonlyMap<string, number> {
  const counts = new Map<string, number>();
  if (folded.size === 0) return counts;
  const above = new Map(nodes.filter((node) => isObject(node) && isObject(node.in)).map((node) => [node.id, node.in?.node] as const));
  for (const id of above.keys()) {
    const seen = new Set([id]);
    for (let at = above.get(id); at !== undefined && !seen.has(at); at = above.get(at)) {
      seen.add(at);
      if (folded.has(at)) counts.set(at, (counts.get(at) ?? 0) + 1);
    }
  }
  return counts;
}
