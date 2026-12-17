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
 * What the status of a story reports, derived from its reading and the times its moments last changed. It counts and
 * names; it never rates what is written.
 *
 * @packageDocumentation
 */

import type { Finding, FindingCode, SlotProgress, StoryReading } from "../graph/reading.ts";

/** After how many days without a change a moment is listed as untouched. */
export const UNTOUCHED_DAYS = 14;

/** How many untouched moments are listed at most; the rest are counted. */
export const UNTOUCHED_SHOWN = 10;

/** One day in milliseconds. */
const DAY_MS = 86_400_000;

/** How many moments are in each state; `other` counts states of a newer version. */
export interface StateCounts {
  /** Moments that are only an idea. */
  readonly idea: number;
  /** Moments that are worked out. */
  readonly drafted: number;
  /** Moments that are settled. */
  readonly agreed: number;
  /** Moments in a state this version does not know. */
  readonly other: number;
}

/** A part of the shape and how far it is. */
export interface PartStatus {
  /** The id of the slot. */
  readonly id: string;
  /** Answered, put off, or open. */
  readonly progress: SlotProgress;
  /** How many moments stand in it. */
  readonly moments: number;
}

/** One loose end, with the names a sentence about it needs. */
export interface StatusNote {
  /** What it is. */
  readonly code: FindingCode;
  /** The document to open for it, or `null` when it lies in the story itself. */
  readonly document: string | null;
  /** The title of the moment it is about, or an empty string. */
  readonly moment: string;
  /** The key of the flag, the name of the thread or of the person it is about, or an empty string. */
  readonly name: string;
}

/** A moment nobody changed for a while. */
export interface UntouchedMoment {
  /** The id of its document. */
  readonly id: string;
  /** Its title. */
  readonly title: string;
  /** Whole days since its last change. */
  readonly days: number;
}

/** The status of a story. */
export interface StoryStatus {
  /** The moments by state. */
  readonly counts: StateCounts;
  /** The parts, in the order of the shape. */
  readonly parts: readonly PartStatus[];
  /** The loose ends, in the order of the story; people come last. */
  readonly notes: readonly StatusNote[];
  /** The oldest untouched moments, oldest first, and how many more there are. */
  readonly untouched: { readonly shown: readonly UntouchedMoment[]; readonly more: number };
}

/** When a document last changed, as the project lists it. */
export interface ChangeTime {
  /** The id of the document. */
  readonly id: string;
  /** The time of its last change, as an ISO 8601 string. */
  readonly updatedAt: string;
}

/** The states of a moment this version has words for. */
const AGREEMENTS = ["idea", "drafted", "agreed"] as const;

/**
 * Reports the status of a story. The same reading and times give the same status.
 *
 * @param reading - the story as read
 * @param changed - when documents of the project last changed; documents that are no moment are ignored
 * @param now - the time to count days to, in milliseconds since the epoch
 * @returns the status
 */
export function storyStatus(reading: StoryReading, changed: readonly ChangeTime[], now: number): StoryStatus {
  const counts = { idea: 0, drafted: 0, agreed: 0, other: 0 };
  for (const { content } of reading.moments) {
    // A state of a newer version is counted, but by none of the words this version knows.
    const known = AGREEMENTS.find((state) => state === content.state);
    if (known === undefined) counts.other += 1;
    else counts[known] += 1;
  }
  const times = new Map(changed.map(({ id, updatedAt }) => [id, Date.parse(updatedAt)]));
  const untouched = reading.moments
    .map(({ id, title }) => ({ id, title, days: Math.floor((now - (times.get(id) ?? Number.NaN)) / DAY_MS) }))
    .filter(({ days }) => Number.isFinite(days) && days >= UNTOUCHED_DAYS)
    .sort((one, other) => other.days - one.days);
  return {
    counts,
    parts: reading.slots.map(({ id, progress, moments }) => ({ id, progress, moments: moments.length })),
    notes: notesOf(reading),
    untouched: { shown: untouched.slice(0, UNTOUCHED_SHOWN), more: Math.max(0, untouched.length - UNTOUCHED_SHOWN) },
  };
}

/**
 * Names the loose ends of a reading.
 *
 * @param reading - the story as read
 * @returns one note per finding, with the names its sentence needs
 */
function notesOf(reading: StoryReading): readonly StatusNote[] {
  const titles = new Map(reading.moments.map((moment) => [moment.id, moment.title]));
  const threads = new Map(reading.threads.map((thread) => [thread.id, thread.name]));
  const byArc = new Map(reading.people.flatMap((person) => (person.arc === null ? [] : [[person.arc, person.name] as const])));
  const note = ({ code, document, path, flag }: Finding): StatusNote => {
    const inner = /^\/[a-z]+\/\{(.*)\}$/u.exec(path)?.[1] ?? "";
    if (code === "thread-one-point") return { code, document: null, moment: "", name: threads.get(inner) ?? "" };
    if (code === "person-in-no-point" || code === "arc-person-gone") return { code, document, moment: "", name: byArc.get(document) ?? "" };
    if (code === "person-without-arc") {
      const moment = reading.moments.find((entry) => entry.id === document);
      const character = moment?.content.people.find((entry) => entry.id === inner)?.character.character.document;
      return { code, document, moment: titles.get(document) ?? "", name: moment?.people.find((person) => person.id === character)?.name ?? "" };
    }
    return { code, document, moment: titles.get(document) ?? "", name: flag?.key ?? "" };
  };
  const people = new Set<FindingCode>(["person-without-arc", "person-in-no-point", "arc-person-gone"]);
  return [...reading.findings.filter((finding) => !people.has(finding.code)), ...reading.findings.filter((finding) => people.has(finding.code))].map(note);
}
