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
 * The protocol of documents stored in parts: a head plus any number of named parts, each loaded and saved on its own.
 *
 * @remarks
 * A document type the module declares as stored in parts keeps a small head and named parts such as the chunks of a
 * grid. A part's key is its name: `/`-separated segments, the first of which is the part's kind. Every part has a
 * revision, the document version of the save that last wrote it; a part that does not exist has revision `0`. The head
 * has a revision of its own in the same sense. A save names the revision each changed part was based on, and the
 * server refuses the whole save when one of them is outdated, naming the outdated parts in
 * {@link ProblemResult.conflicts}, so a client merges only those parts and saves again.
 *
 * Reading or saving a parted document's whole content still works and uses the form
 * `{ head: <head>, parts: { "<key>": <part> } }`.
 * @packageDocumentation
 */

import type { DocumentSummaryView, ProblemResult } from "./protocol.ts";

/**
 * The conflict marker of the head in {@link ProblemResult.conflicts}.
 *
 * @category Document
 */
export const HEAD_CONFLICT = "@head";

/**
 * The limits of the parts protocol, as the server enforces them.
 *
 * @remarks
 * The parts store keeps its requests within them: it reads at most `maxKeysPerRead` keys per request and sends at
 * most `maxPartsPerSave` parts and about half of `maxBodyBytes` per save, so a large document is saved over several
 * calls.
 *
 * @category Document
 */
export interface PartLimits {
  /** The longest part key, in characters. */
  readonly maxKeyLength: number;
  /** The most keys one read may name. */
  readonly maxKeysPerRead: number;
  /** The most parts one save may change. */
  readonly maxPartsPerSave: number;
  /** The largest part, as UTF-8 bytes of its JSON. */
  readonly maxPartBytes: number;
  /** The largest request body, in bytes. */
  readonly maxBodyBytes: number;
  /** The size at which the server stops adding parts to a read and lists the rest as omitted, in bytes. */
  readonly readBudgetBytes: number;
  /** The most parts one page of the index lists. */
  readonly maxIndexPage: number;
}

/**
 * The limits of the parts protocol.
 *
 * @category Document
 */
export const PART_LIMITS: PartLimits = Object.freeze({
  maxKeyLength: 128,
  maxKeysPerRead: 2048,
  maxPartsPerSave: 1024,
  maxPartBytes: 1024 * 1024,
  maxBodyBytes: 16 * 1024 * 1024,
  readBudgetBytes: 8 * 1024 * 1024,
  maxIndexPage: 4096,
});

/** The pattern of the first segment of a part key, the part's kind. */
const KIND_PATTERN = /^[a-z][a-z0-9]*(?:-[a-z0-9]+)*$/u;

/** The pattern of every further segment of a part key. */
const SEGMENT_PATTERN = /^[A-Za-z0-9._,:-]+$/u;

/**
 * Tells whether a text is a valid part key.
 *
 * @remarks
 * A key has 1 to {@link PartLimits.maxKeyLength} characters and consists of segments separated by `/`, none empty.
 * The first segment is the part's kind: a lower-case letter, then lower-case letters and digits, with single inner
 * hyphens. Every further segment uses `A-Z a-z 0-9 . _ , : -`.
 *
 * @example
 * ```ts
 * isPartKey("grid/layer-1/-3,4"); // true
 * isPartKey("Grid/0,0");          // false: the kind is lower-case
 * isPartKey("grid//0,0");         // false: an empty segment
 * ```
 *
 * @param key - the text
 * @returns `true` for a valid key
 * @category Document
 */
export function isPartKey(key: string): boolean {
  if (key.length === 0 || key.length > PART_LIMITS.maxKeyLength) {
    return false;
  }
  const segments = key.split("/");
  const [kind, ...rest] = segments;
  return kind !== undefined && KIND_PATTERN.test(kind) && rest.every((segment) => SEGMENT_PATTERN.test(segment));
}

/**
 * Returns the kind of a part key, its first segment.
 *
 * @example
 * ```ts
 * partKind("objects/512,0"); // "objects"
 * ```
 *
 * @param key - a valid part key
 * @returns the kind
 * @category Document
 */
export function partKind(key: string): string {
  const slash = key.indexOf("/");
  return slash < 0 ? key : key.slice(0, slash);
}

/** One part as the index of a document lists it, without its content. */
export interface PartIndexEntry {
  /** The key. */
  readonly key: string;
  /** The document version of the save that last wrote the part. */
  readonly revision: number;
  /** The SHA-256 of the stored JSON text, in lower-case hex. */
  readonly hash: string;
  /** The size of the stored JSON text in UTF-8 bytes. */
  readonly size: number;
  /** The data version the part is stored in; a read brings it to the current one. */
  readonly dataVersion: number;
}

/**
 * Which page of the index to read: `GET .../documents/{document}/parts?after=<key>&limit=<n>`.
 */
export interface PartIndexPage {
  /** The key after which the page starts, exclusive; absent for the first page. */
  readonly after?: string;
  /** The most parts the page lists, 1 to {@link PartLimits.maxIndexPage}; the server's maximum when absent. */
  readonly limit?: number;
}

/** The answer of `GET .../documents/{document}/parts`: one page of the parts of a document, sorted by key. */
export interface PartIndex {
  /** The document's summary. */
  readonly summary: DocumentSummaryView;
  /** The document version of the save that last changed the head. */
  readonly headRevision: number;
  /** The parts of the page, sorted by key. */
  readonly parts: readonly PartIndexEntry[];
  /** The key to pass as `after` for the next page, or `null` on the last page. */
  readonly next: string | null;
}

/**
 * The body of `POST .../documents/{document}/parts/restore`.
 *
 * @remarks
 * The server writes back what the part, or the head and every part, held at `at`, as a restore in the content
 * history, and answers like a save.
 *
 * @category Document
 */
export interface PartsRestoreRequest {
  /** The time to go back to, an ISO 8601 instant; not in the future and within the history's retention. */
  readonly at: string;
  /** The part to restore, {@link HEAD_CONFLICT} for the head alone, or absent for the head and every part. */
  readonly key?: string;
}

/**
 * The body of `POST .../documents/{document}/parts/read`.
 *
 * @category Document
 */
export interface PartsReadRequest {
  /** The keys to read; at most {@link PartLimits.maxKeysPerRead}. */
  readonly keys: readonly string[];
  /** Whether to read the head too. */
  readonly head: boolean;
}

/**
 * One part as a read returns it.
 *
 * @category Document
 */
export interface PartRead {
  /** The key. */
  readonly key: string;
  /** The content, in the current data version, in the server's canonical form. */
  readonly content: unknown;
  /** The document version of the save that last wrote the part. */
  readonly revision: number;
  /** The SHA-256 of the stored JSON text. */
  readonly hash: string;
  /** The id of the save that last wrote the part, `null` or absent when it had none. */
  readonly saveId?: string | null;
}

/**
 * The answer of `POST .../documents/{document}/parts/read`.
 *
 * @category Document
 */
export interface PartsRead {
  /** The document's summary. */
  readonly summary: DocumentSummaryView;
  /** The current data version, the one every returned content is in. */
  readonly dataVersion: number;
  /** The head with its revision and the id of the save that last changed it, or `null` when the request did not ask for it. */
  readonly head: { readonly content: unknown; readonly revision: number; readonly saveId?: string | null } | null;
  /** The parts that exist, sorted by key. */
  readonly parts: readonly PartRead[];
  /** The requested keys that name no part; their revision is `0`. */
  readonly absent: readonly string[];
  /** The requested keys left out because the answer reached {@link PartLimits.readBudgetBytes}; ask again for them. */
  readonly omitted: readonly string[];
}

/** One changed part in a save. */
export interface PartChange {
  /** The key. */
  readonly key: string;
  /** The new content, or `null` to remove the part. */
  readonly content: unknown;
  /** The revision the change is based on; `0` for a part believed not to exist. */
  readonly baseRevision: number;
}

/** The body of `PATCH .../documents/{document}/parts`. */
export interface PartChanges {
  /** The data version every sent content is in; the module's current one. */
  readonly dataVersion: number;
  /** The new head and the revision it is based on, or absent to leave the head alone. */
  readonly head?: { readonly content: unknown; readonly baseRevision: number };
  /** The changed parts; at most {@link PartLimits.maxPartsPerSave}, each key once. */
  readonly parts: readonly PartChange[];
  /**
   * An id for this save, 1 to 64 of `A-Z a-z 0-9 - _`, new for every save; the head and each part it writes keep it.
   * A store sends one only where a later reader needs it: for a save that decides against another person's value,
   * starting with `keep_`, so whoever's value it replaces can be told; and for a save that removes something from the
   * head or follows one that did, ending with short marks of what was removed, so a store that still moves something in
   * it recognizes the last state of it.
   */
  readonly saveId?: string;
}

/** One part as a save stored it. */
export interface SavedPart {
  /** The key. */
  readonly key: string;
  /** The stored content in the server's canonical form, or `null` when the save removed the part. */
  readonly content: unknown;
  /** The part's new revision, the document version after the save. */
  readonly revision: number;
  /** The SHA-256 of the stored JSON text, or `null` when the save removed the part. */
  readonly hash: string | null;
}

/** The answer of `PATCH .../documents/{document}/parts`. */
export interface PartsSaved {
  /** The document's summary after the save. */
  readonly summary: DocumentSummaryView;
  /** The head's revision after the save. */
  readonly headRevision: number;
  /** The stored head in the server's canonical form, or `null` when the save did not change it. */
  readonly head: unknown;
  /** The changed parts as stored. */
  readonly parts: readonly SavedPart[];
}

/** The outcome of reading a document's part index. */
export type PartIndexResult =
  | {
      /** The server sent the index. */
      readonly kind: "index";
      /** The index. */
      readonly index: PartIndex;
    }
  | ProblemResult;

/** The outcome of reading parts. */
export type PartsReadResult =
  | {
      /** The server sent the parts. */
      readonly kind: "parts";
      /** The parts. */
      readonly read: PartsRead;
    }
  | ProblemResult;

/** The outcome of saving parts. */
export type PartsSaveResult =
  | {
      /** The server stored the changes. */
      readonly kind: "saved";
      /** What it stored. */
      readonly saved: PartsSaved;
    }
  | ProblemResult;

/**
 * The bounds of an object search, as the server applies them.
 *
 * @category Document
 */
export interface ObjectSearchLimits {
  /** The longest query, in characters (code points). */
  readonly maxQueryLength: number;
  /** The most results one search returns. */
  readonly maxLimit: number;
  /** The number of results a search returns when it names no limit. */
  readonly defaultLimit: number;
  /** The most layers one search names; a search that names none searches every layer, however many there are. */
  readonly maxLayers: number;
  /** The longest name, class or display name a result carries, in characters; longer texts are cut. */
  readonly maxText: number;
  /** How many searches a person may run a second, over all their requests, beyond {@link ObjectSearchLimits.burst}. */
  readonly perSecond: number;
  /** How many searches a person may run at once before {@link ObjectSearchLimits.perSecond} applies. */
  readonly burst: number;
}

/**
 * The bounds of `POST .../documents/{document}/parts/objects/search`.
 *
 * @category Document
 */
export const OBJECT_SEARCH_LIMITS: ObjectSearchLimits = Object.freeze({
  maxQueryLength: 100,
  maxLimit: 200,
  defaultLimit: 50,
  maxLayers: 256,
  maxText: 255,
  perSecond: 5,
  burst: 10,
});

/**
 * The properties that hold an object's display name, in the order the server prefers them.
 *
 * @category Document
 */
export const OBJECT_DISPLAY_PROPERTIES: readonly string[] = Object.freeze(["displayName", "display_name", "title", "label"]);

/**
 * The body of `POST .../documents/{document}/parts/objects/search`.
 *
 * @remarks
 * The server searches every object of the kind it stores, not only those a client loaded, by name: an object matches
 * when its `name`, its class (`type`), its name in words (`chimney_market_inn` as `chimney market inn`) or its display
 * name contains `query`. The display name is the first non-blank text property of
 * {@link OBJECT_DISPLAY_PROPERTIES}, from properties stored as an object or as a list of `{ name, value }` entries.
 * Both sides are compared in Unicode normalization form NFC with their case folded, so `STRASSE` finds `Straße`. Other
 * properties, numbers and booleans are not searched.
 */
export interface ObjectSearchRequest {
  /** The name of an object kind of the document's type, the first segment of its bucket keys, such as `objects`. */
  readonly kind: string;
  /** The text to find: 1 to {@link ObjectSearchLimits.maxQueryLength} characters, not blank. */
  readonly query: string;
  /**
   * The layers to search, at most {@link ObjectSearchLimits.maxLayers}; absent for every layer of the kind, however
   * many there are; empty for none.
   */
  readonly layers?: readonly string[];
  /**
   * The most results, 1 to {@link ObjectSearchLimits.maxLimit}.
   *
   * @defaultValue 50
   */
  readonly limit?: number;
}

/** One object a search found: what a list of found objects shows. Read its bucket for the whole object. */
export interface ObjectSearchResult {
  /** The layer the object lies in. */
  readonly layer: string;
  /** The object's id, unique in its layer. */
  readonly id: string;
  /** The object's name as written, or `null` when it has none. */
  readonly name: string | null;
  /** The object's class, its field `type`, or `null` when it has none. */
  readonly type: string | null;
  /** The object's display name (see {@link OBJECT_DISPLAY_PROPERTIES}), or `null` when it has none. */
  readonly displayName: string | null;
  /** The x of the object's anchor. */
  readonly x: number;
  /** The y of the object's anchor. */
  readonly y: number;
}

/** The answer of `POST .../documents/{document}/parts/objects/search`. */
export interface ObjectSearchAnswer {
  /** The matching objects, at most the limit, by layer id and then by object id, character by character. */
  readonly results: readonly ObjectSearchResult[];
  /** Whether more objects match than the limit let through. */
  readonly truncated: boolean;
  /** The document version the answer was computed at. */
  readonly version: number;
  /**
   * The number of buckets of the searched layers whose content, or some of whose objects, the server could not read;
   * those objects are never found.
   */
  readonly skipped: number;
}

/** The outcome of searching objects. */
export type ObjectSearchOutcome =
  | {
      /** The server searched. */
      readonly kind: "found";
      /** What it found. */
      readonly found: ObjectSearchAnswer;
    }
  | ProblemResult;
