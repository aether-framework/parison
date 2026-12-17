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
 * The shapes of a document's content history as views read it: who changed which property, when, from what to what.
 *
 * @remarks
 * The server records, for every save, one change per leaf property the save changed, with the person and the time it
 * knows itself. A person's edits of one property within ten minutes are one change. Changes are kept for a year and at
 * most 200 per property unless the server's administrator set other bounds, which `useHistoryRetention` reports; they
 * are deleted with the document, and are readable by everyone who can read the document.
 *
 * @packageDocumentation
 */

import type { AgentReference } from "../contracts/agents.ts";
import type { JsonPath } from "../contracts/document.ts";

/**
 * Why a property changed: an ordinary `edit`, a `restore` of an earlier value from the history, or an `import` of
 * content read from a file.
 *
 * @category History
 */
export type ContentChangeKind = "edit" | "restore" | "import";

/**
 * One side of a change: the value before or after it.
 *
 * @remarks
 * `absent` means the property did not exist before the change, or was removed by it. A value longer than 16 KiB of
 * JSON is not kept; only its length in UTF-8 bytes is. A JSON `null` is a `present` value.
 *
 * @category History
 */
export type HistoryValue =
  | {
      /** The property did not exist on this side. */
      readonly state: "absent";
    }
  | {
      /** The value is kept. */
      readonly state: "present";
      /** The JSON value. */
      readonly value: unknown;
    }
  | {
      /** The value was too large to keep. */
      readonly state: "tooLarge";
      /** The length of its JSON text in UTF-8 bytes. */
      readonly length: number;
    };

/**
 * The person who made a change.
 *
 * @category History
 */
export interface HistoryPerson {
  /** The login name. */
  readonly username: string;
  /** The name people see. */
  readonly displayName: string;
  /** The agent that made the change for the person, absent when the person made it themselves. */
  readonly agent?: AgentReference;
}

/**
 * One change of one leaf property of a document's content.
 *
 * @category History
 */
export interface ContentRevision {
  /** The change's id; ids sort by time. */
  readonly id: string;
  /** The property's history path, such as `/entries/{019a…}/texts/ja/text`. */
  readonly path: string;
  /** The same place as segments, to compare with the places a view shows. */
  readonly segments: JsonPath;
  /** Why the property changed. */
  readonly kind: ContentChangeKind;
  /** The document's version after the latest save this change covers. */
  readonly revision: number;
  /** The data version the values are in. */
  readonly dataVersion: number;
  /** When the latest save this change covers happened, as an ISO 8601 instant. */
  readonly at: string;
  /** Who made the change; `null` for an account that was deleted, shown as a former member. */
  readonly user: HistoryPerson | null;
  /** The value before the change. */
  readonly before: HistoryValue;
  /** The value after the change. */
  readonly after: HistoryValue;
  /**
   * Whether the values can be written back: they were kept and are in the document's current data version. A change
   * from an earlier version of the module is shown, but not restored.
   */
  readonly restorable: boolean;
}

/**
 * Who changed a property last, and when.
 *
 * @category History
 */
export interface LastChange {
  /** Who made the change; `null` for an account that was deleted. */
  readonly user: HistoryPerson | null;
  /** When the change happened, as an ISO 8601 instant. */
  readonly at: string;
}

/**
 * Which changes of a document to read.
 *
 * @category History
 */
export interface HistoryQuery {
  /** Only changes at or below this history path; the empty string for the whole content. */
  readonly path: string;
  /** The id of the oldest change already read; only older changes follow. Absent for the newest page. */
  readonly before?: string;
  /** The page size, 1 to 1000. */
  readonly limit: number;
  /** Only changes by the person with this login name; absent for everyone's. */
  readonly by?: string;
  /** Only changes made by the agent with this connection id; absent for changes with or without an agent. */
  readonly agent?: string;
  /** Only changes strictly after this ISO 8601 instant; absent for no lower bound. */
  readonly since?: string;
  /** Only changes at or before this ISO 8601 instant; absent for no upper bound. */
  readonly until?: string;
}

/**
 * How long the server keeps the content history, as its administrator set it.
 *
 * @remarks
 * Both bounds are applied once a night, so between two runs a property can briefly hold more changes, or older ones.
 *
 * @category History
 */
export interface HistoryRetention {
  /** Changes older than this many days are removed; whole days, rounded down, so 0 means less than a day. */
  readonly days: number;
  /** Of each property, at most this many changes are kept, the newest; at least 1. */
  readonly maxPerPath: number;
}

/**
 * One stroke of a live edit, however many slices it was sent in: a brush stroke, a fill or a clear of grid cells, or
 * an object created, changed, moved or deleted.
 *
 * @remarks
 * Live edits of grids and object sets are not recorded as property changes; the stroke journal is their history.
 *
 * @category History
 */
export interface LiveStroke {
  /** The entry's id; pass it as `before` to read the next page. */
  readonly id: string;
  /** The client's stroke id, shared by the stroke's slices. */
  readonly stroke: string;
  /** What the stroke did: `paint`, `fill`, `clear`, `create`, `update`, `move` or `delete`. */
  readonly kind: string;
  /** The part kind and layer it changed, such as `tiles/ground`. */
  readonly target: string;
  /** The cells written, or the objects changed, over all slices; a cell painted twice counts twice. */
  readonly count: number;
  /** The rectangle it touched, in cells or the objects' units: its top left, and at least 1 across and down. */
  readonly box: { readonly x: number; readonly y: number; readonly width: number; readonly height: number };
  /** The document's version after its latest slice. */
  readonly revision: number;
  /** When its first slice was applied, as an ISO 8601 instant. */
  readonly startedAt: string;
  /** When its latest slice was applied, as an ISO 8601 instant. */
  readonly at: string;
  /** Who made it; `null` for an account that was deleted. */
  readonly user: HistoryPerson | null;
}

/**
 * The cells a grid stroke changed, each as it was just before the stroke and just after it, by the document versions
 * the stroke journal recorded.
 *
 * @category History
 */
export interface StrokeCells {
  /** The stroke's journal entry id. */
  readonly id: string;
  /** The part kind and layer, such as `tiles/ground`. */
  readonly target: string;
  /** The cells, four numbers each: column, row, the value before and the value after. */
  readonly cells: readonly number[];
}

/**
 * Why a stroke's cells could not be read.
 *
 * - `too-old`: the stroke is older than a day; the states its cells are read from are thinned by then.
 * - `too-large`: it wrote more chunks than are read for one stroke, or a chunk changed too often while it was painted.
 * - `busy`: the person read many strokes' cells just now; trying again in a moment works.
 * - `none`: it changed objects, or was recorded before strokes kept their states.
 * - `failed`: the server could not be reached or answered otherwise.
 * - `unavailable`: the host offers no stroke cells.
 *
 * @category History
 */
export type StrokeCellsRefusal = "too-old" | "too-large" | "busy" | "none" | "failed" | "unavailable";

/**
 * Which strokes of a document to read.
 *
 * @category History
 */
export interface StrokeQuery {
  /** The id of the oldest entry already read; only older strokes follow. Absent for the newest page. */
  readonly before?: string;
  /** The page size, 1 to 1000. */
  readonly limit: number;
}
