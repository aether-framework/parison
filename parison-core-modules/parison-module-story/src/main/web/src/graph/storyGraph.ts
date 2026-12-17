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
 * Turns a story as read into the graph a person sees. Time runs from left to right. A row is a thread or a person, and
 * their line visits every moment they are in, so lines that come together show a meeting and a long line without a stop
 * shows silence.
 *
 * @packageDocumentation
 */

import type { GraphEdge, GraphGroup, GraphModel, GraphNode } from "@parison/module-sdk";

import type { graphMessages } from "./messages.ts";
import type { Flag, Person, ReadMoment, StoryReading } from "./reading.ts";

/** What the rows stand for. */
export type Rows = "threads" | "people";

/** Translates the graph's strings. */
export type Words = ReturnType<typeof graphMessages.useT>;

/** What a person narrows the graph to; `null` for everything. */
export interface GraphFilter {
  /** A thread, or {@link NO_THREAD}. */
  readonly thread: string | null;
  /** The document of a character. */
  readonly person: string | null;
  /** A flag: the moments that set or need it. */
  readonly flag: string | null;
}

/** The filter that keeps everything. */
export const NO_FILTER: GraphFilter = { thread: null, person: null, flag: null };

/** The thread filter that keeps the moments of no thread. */
export const NO_THREAD = "-";

/** How many moments a line passes before the graph says that it is quiet. */
const QUIET = 5;

/** The colors of lines in the order people take them; threads have their own. */
const COLORS = ["coral", "sky", "ochre", "violet", "teal", "rose", "indigo", "stone"] as const;

/**
 * Returns the color of a line.
 *
 * @param key - what the thread stores
 * @returns the CSS color; a gray for a color this version does not know
 */
function colorOf(key: string | undefined): string {
  return `var(--story-line-${COLORS.find((color) => color === key) ?? "stone"})`;
}

/**
 * Says the title of a moment.
 *
 * @param moment - the moment
 * @param t - the strings
 * @returns the title
 */
export function titleOf(moment: ReadMoment, t: Words): string {
  return moment.title.trim() === "" ? t("graph.unnamed") : moment.title;
}

/**
 * Says the name of a person.
 *
 * @param person - the person
 * @param t - the strings
 * @returns the name
 */
export function personName(person: Person, t: Words): string {
  if (person.name !== "") return person.name;
  return t(person.presence === "unavailable" ? "graph.hiddenPerson" : "graph.gonePerson");
}

/**
 * Says the name of a flag.
 *
 * @param flag - the flag
 * @param t - the strings
 * @returns its key
 */
export function flagName(flag: Flag, t: Words): string {
  if (flag.key !== "") return flag.key;
  return t(flag.presence === "unavailable" ? "graph.hiddenFlag" : "graph.loose.flagGone");
}

/**
 * Builds the graph of a story.
 *
 * @param reading - the story as read
 * @param rows - what the rows stand for
 * @param partName - names a part of the story by the id of its slot; `null` for one this version does not know
 * @param t - the strings
 * @returns the graph
 */
export function storyGraph(reading: StoryReading, rows: Rows, partName: (slot: string) => string | null, t: Words): GraphModel {
  const lines = rows === "threads"
    ? reading.threads.map(({ id, name, color, moments }) => ({ id: `row:${id}`, label: name.trim() === "" ? t("graph.unnamedThread") : name, color: colorOf(color), moments }))
    : reading.people.map((person, index) => ({ id: `row:${person.id}`, label: personName(person, t), color: colorOf(COLORS[index % COLORS.length]), moments: person.moments }));
  const placed = reading.moments.some((moment) => moment.slot !== null);
  const notes = notesOf(reading, t);
  const threads = new Map(reading.threads.map((thread) => [thread.id, { label: thread.name.trim() === "" ? t("graph.unnamedThread") : thread.name, color: colorOf(thread.color) }] as const));
  const nodes = reading.moments.map((moment): GraphNode => {
    const row = rows === "threads" ? moment.threads[0] : moment.people[0]?.id;
    const note = notes.get(moment.id);
    return {
      id: moment.id,
      label: titleOf(moment, t),
      lane: row === undefined ? "row:" : `row:${row}`,
      ...(placed ? { section: `part:${moment.slot ?? ""}` } : {}),
      ...detailOf(moment, t),
      // A moment stands in the row of its first thread, and the row names it; only a moment in several threads names them.
      ...(rows === "threads" && moment.threads.length > 1 ? { marks: { label: t("graph.inThreads"), items: moment.threads.map((thread) => threads.get(thread) ?? { label: "" }) } } : {}),
      ...(note === undefined ? {} : { note }),
      ...(moment.slot === null && moment.threads.length === 0 ? { quiet: true } : {}),
    };
  });
  const groups: GraphGroup[] = [
    ...lines.filter((line) => line.moments.length > 0).map(({ id, label, color }) => ({ id, label, color })),
    { id: "row:", label: t(rows === "threads" ? "graph.noThread" : "graph.nobody") },
    ...reading.slots.map((slot) => ({ id: `part:${slot.id}`, label: partName(slot.id) ?? t("graph.unknownPart") })),
    { id: "part:", label: t("graph.noPart") },
  ];
  return {
    nodes,
    edges: [...nextEdges(reading, lines, t), ...flagEdges(reading, t)],
    groups,
    kinds: [
      { id: "next", label: t("graph.next"), forward: t("graph.then"), backward: t("graph.after"), arrow: false },
      { id: "opens", label: t("graph.opens"), forward: t("graph.makes"), backward: t("graph.needs"), line: "dashed", labels: "active" },
    ],
  };
}

/**
 * Says who is in a moment.
 *
 * @param moment - the moment
 * @param t - the strings
 * @returns the detail line, or nothing without one
 */
function detailOf(moment: ReadMoment, t: Words): { readonly detail?: string } {
  const people = moment.people.map((person) => personName(person, t)).join(", ");
  return people === "" ? {} : { detail: people };
}

/**
 * Leads each line from moment to moment, and says where it is quiet for long.
 *
 * @param reading - the story as read
 * @param lines - the lines
 * @param t - the strings
 * @returns the edges
 */
function nextEdges(reading: StoryReading, lines: readonly { readonly id: string; readonly moments: readonly string[] }[], t: Words): readonly GraphEdge[] {
  const place = new Map(reading.moments.map((moment, index) => [moment.id, index]));
  return lines.flatMap(({ id, moments }) => moments.slice(1).map((to, index): GraphEdge => {
    const from = moments[index] ?? to;
    const between = (place.get(to) ?? 0) - (place.get(from) ?? 0) - 1;
    return { id: `${id}:${from}>${to}`, from, to, kind: "next", lane: id, ...(between >= QUIET ? { label: t("graph.quiet", { count: between }) } : {}) };
  }));
}

/**
 * Leads from what sets a flag to what needs it. A moment that needs one hangs on the last that sets it before, or on
 * the first after it if none does, unless the flag is on from the start or cannot be found;
 * one that sets it and would hang on nothing leads to the next that needs it. So
 * every moment of a flag has a line, and not every pair.
 *
 * @param reading - the story as read
 * @param t - the strings
 * @returns the edges
 */
function flagEdges(reading: StoryReading, t: Words): readonly GraphEdge[] {
  const place = new Map(reading.moments.map((moment, index) => [moment.id, index]));
  const at = (id: string): number => place.get(id) ?? 0;
  return reading.flags.flatMap((flag) => {
    const pairs = new Map<string, readonly [string, string]>();
    const add = (from: string | undefined, to: string | undefined): void => {
      if (from !== undefined && to !== undefined && from !== to) pairs.set(`${from}>${to}`, [from, to]);
    };
    // A flag that is on from the start holds nothing back, and one that cannot be found says nothing of when it is on: a
    // later setter does not make an earlier moment possible.
    for (const needs of flag.neededBy) add(flag.setBy.findLast((sets) => at(sets) < at(needs)) ?? (flag.start || flag.presence !== "found" ? undefined : flag.setBy.find((sets) => at(sets) > at(needs))), needs);
    const leading = new Set([...pairs.values()].map(([from]) => from));
    for (const sets of flag.setBy) if (!leading.has(sets)) add(sets, flag.neededBy.find((needs) => at(needs) > at(sets)));
    return [...pairs].map(([key, [from, to]]): GraphEdge => ({ id: `flag:${flag.id}:${key}`, from, to, kind: "opens", label: flagName(flag, t) }));
  });
}

/**
 * Says what is loose on each moment: the first thing only, because the moment itself shows all of them.
 *
 * @param reading - the story as read
 * @param t - the strings
 * @returns the sentence by the id of the moment
 */
function notesOf(reading: StoryReading, t: Words): ReadonlyMap<string, string> {
  const notes = new Map<string, string>();
  for (const { code, document, flag } of reading.findings) {
    const note = code === "flag-not-set" ? t("graph.loose.flag", { flag: flag?.key ?? "" })
      : code === "flag-gone" ? t("graph.loose.flagGone")
      : code === "slot-gone" ? t("graph.loose.slotGone")
      : code === "thread-gone" ? t("graph.loose.threadGone")
      : code === "person-gone" ? t("graph.loose.personGone")
      : null;
    if (note !== null && !notes.has(document)) notes.set(document, note);
  }
  // A flag only the moment itself sets does not make it possible; the server's findings do not say so, the picture does.
  for (const flag of reading.flags) {
    if (flag.presence !== "found" || flag.start || flag.setBy.length === 0) continue;
    for (const needs of flag.neededBy) if (flag.setBy.every((sets) => sets === needs) && !notes.has(needs)) notes.set(needs, t("graph.loose.flag", { flag: flag.key }));
  }
  return notes;
}

/**
 * Finds the moments a filter keeps: those that fit all of it.
 *
 * @param reading - the story as read
 * @param filter - the filter
 * @returns the ids; `undefined` for a filter that keeps everything, also one that names something no longer there
 */
export function momentsFor(reading: StoryReading, filter: GraphFilter): ReadonlySet<string> | undefined {
  const { thread, person, flag } = presentFilter(reading, filter);
  if (thread === null && person === null && flag === null) return undefined;
  return new Set(reading.moments.filter((moment) =>
    (thread === null || (thread === NO_THREAD ? moment.threads.length === 0 : moment.threads.includes(thread)))
    && (person === null || moment.people.some((entry) => entry.id === person))
    && (flag === null || [...moment.sets, ...moment.needs].some((entry) => entry.id === flag))).map((moment) => moment.id));
}

/**
 * Leaves out of a filter what the story no longer has, so that nobody is held by a choice they cannot see.
 *
 * @param reading - the story as read
 * @param filter - the filter
 * @returns the filter
 */
export function presentFilter(reading: StoryReading, filter: GraphFilter): GraphFilter {
  return {
    thread: reading.threads.some((entry) => entry.id === filter.thread && entry.moments.length > 0) || (filter.thread === NO_THREAD && reading.moments.some((moment) => moment.threads.length === 0)) ? filter.thread : null,
    person: reading.people.some((entry) => entry.id === filter.person && entry.moments.length > 0) ? filter.person : null,
    flag: reading.flags.some((entry) => entry.id === filter.flag) ? filter.flag : null,
  };
}
