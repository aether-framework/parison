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
 * The in-memory host for tests.
 *
 * @packageDocumentation
 */

import type {
  CurrentUser,
  Permissions,
  PersonActivitiesState,
  PreferenceScope,
  PreferenceValues,
  ProjectLanguages,
  ProjectLanguagesState,
  ProjectRole,
  ProjectWork,
  ResumePoint,
  ShellPlace,
  ThemeState,
  UiLanguage,
  ViewIntent,
  ViewShortcutGroup,
  WorkingLanguage,
} from "../contracts/context.ts";
import type { ConfirmRequest, Toast } from "../contracts/feedback.ts";
import type {
  ContributionFailure,
  HostActivity,
  HostBridge,
  HostChannel,
  HostClock,
  HostLockOptions,
  HostLocks,
  RefusedContribution,
  RegistryModule,
  SlotRegistry,
} from "../contracts/host.ts";
import { forgetPersonalEntries, openPersonalStorage, waitingPersonalKeys } from "../host/personalStorage.ts";
import { createPersonGate, OTHER_PERSON_TYPE, type PersonGate } from "../host/personGate.ts";
import { createSlotRegistry, SHELL_SLOTS } from "../host/slots.ts";
import type { Catalog, CatalogsByLanguage, MessageValues } from "../contracts/messages.ts";
import type {
  DocumentRead,
  DocumentSummaryView,
  MigrationResult,
  ProblemKind,
  ProblemResult,
  ProgressFacetView,
  ReadResult,
  SaveResult,
  UsedLayerView,
  UserReferenceView,
} from "../contracts/protocol.ts";
import type {
  FakePerson,
  FakeClock,
  FakeDocumentSeed,
  FakeExtensionAnswer,
  FakeActionAnswer,
  FakeReferenceAnswer,
  FakeHistorySeed,
  FakeHost,
  FakeHostOptions,
  FakeModule,
  FakeModuleSeed,
  FakeModuleState,
  FakeObjectSearch,
  FakeOperation,
  FakePartSave,
  FakePreferenceWrite,
  FakeResumeReport,
  FakeSave,
  FakeServer,
  ScriptedProblem,
} from "../contracts/testing.ts";
import type {
  ObjectSearchOutcome,
  ObjectSearchRequest,
  PartChanges,
  PartIndexPage,
  PartIndexResult,
  PartsReadRequest,
  PartsReadResult,
  PartsRestoreRequest,
  PartsSaveResult,
} from "../contracts/parts.ts";
import { HEAD_CONFLICT, isPartKey, PART_LIMITS } from "../contracts/parts.ts";
import { SDK_VERSION } from "../contracts/version.ts";
import { readDocumentPreferenceScope } from "../context/preferences.ts";
import type { ContentChangeKind, ContentRevision, HistoryQuery, HistoryRetention, LastChange, LiveStroke, StrokeCells, StrokeQuery } from "../history/types.ts";
import type { FakeAssets, FakeComments, FakeSuggestions } from "../contracts/testing.ts";
import type { DescribedContribution } from "../contracts/extensions.ts";
import type { ReferenceUsesAnswer } from "../contracts/references.ts";
import { elementPaths } from "../document/parts/layersBack.ts";
import { MemoryAssets } from "./fakeAssets.ts";
import { MemoryComments } from "./fakeComments.ts";
import { MemorySuggestions } from "./fakeSuggestions.ts";
import type { EffectiveAccessView } from "../contracts/permissions.ts";
import { FakeJournal } from "./fakeHistory.ts";
import { leafChanges } from "../history/paths.ts";
import { searchStoredObjects } from "../grid/objectSearch.ts";
import { HostLive, MemoryLive } from "./fakeLive.ts";
import { applyFakePartOp, FAKE_PART_KINDS, fakeGridValues, fakeObject, type FakeWriters } from "./fakeParts.ts";
import type { LiveJson, LivePerson } from "../contracts/live.ts";

/**
 * The clock start of a fake host: 2026-01-01T00:00:00Z.
 */
const DEFAULT_NOW = 1_767_225_600_000;

/**
 * The history retention of a fake host: the server's defaults, 365 days and 200 changes per property.
 */
const DEFAULT_RETENTION: HistoryRetention = Object.freeze({ days: 365, maxPerPath: 200 });

/**
 * The preferences of a namespace with nothing stored.
 */
const NO_PREFERENCES: PreferenceValues = Object.freeze({});

/**
 * Returns the key the fake keeps a namespace's preferences under in its scope.
 *
 * @param scope - the scope
 * @param namespace - the namespace
 * @param documentId - the document, for the `document` scope
 * @returns the namespace, or for a document its id and the namespace joined by a slash
 * @throws Error if the scope is `document` and no document is given
 */
function preferenceKey(scope: PreferenceScope, namespace: string, documentId: string | undefined): string {
  if (scope !== "document") {
    return namespace;
  }
  if (documentId === undefined) {
    throw new Error(`The preferences of ${namespace} in the document scope need the document's id.`);
  }
  return `${documentId}/${namespace}`;
}

/**
 * Freezes the person's activities as views see them.
 *
 * @param activities - the chosen activities, or `null` for no choice
 * @returns the state
 */
function activitiesState(activities: readonly string[] | null): PersonActivitiesState {
  return Object.freeze({ status: "ready", activities: activities === null ? null : Object.freeze([...activities]) });
}

/**
 * Copies a project's languages into a frozen value.
 *
 * @param languages - the languages
 * @returns the frozen copy
 */
function freezeLanguages(languages: ProjectLanguages): ProjectLanguages {
  return Object.freeze({ source: languages.source, languages: Object.freeze([...languages.languages]) });
}

/**
 * The most timers `runAll` runs before it gives up.
 */
const RUN_ALL_LIMIT = 10_000;

/**
 * The person `FakeServer.edit` names when the test names nobody.
 */
const OTHER_USER: UserReferenceView = Object.freeze({ username: "ada", displayName: "Ada" });

/**
 * The status of each problem kind when a script names none.
 */
const PROBLEM_STATUS: Readonly<Record<ProblemKind, number>> = Object.freeze({
  "version-conflict": 409,
  "data-version": 409,
  "migration-failed": 409,
  "module-missing": 409,
  rejected: 422,
  unauthenticated: 401,
  forbidden: 403,
  "write-refused": 403,
  gone: 404,
  network: 0,
  server: 500,
});

/**
 * Lets every pending promise settle: waits for one macrotask, after which every chained microtask has run.
 *
 * @returns a promise that settles on the next macrotask
 */
function settle(): Promise<void> {
  // Node's setImmediate runs after the pending I/O callbacks without the 1 ms of a timer; browsers have only timers.
  const immediate = (globalThis as { readonly setImmediate?: (callback: () => void) => unknown }).setImmediate;
  return new Promise((resolve) => {
    if (typeof immediate === "function") {
      immediate(() => resolve());
    } else {
      setTimeout(resolve, 0);
    }
  });
}

/**
 * One scheduled timer of the fake clock.
 */
interface Timer {
  /** When the timer falls due. */
  readonly due: number;
  /** The scheduling order, which breaks ties. */
  readonly sequence: number;
  /** What to run. */
  readonly callback: () => void;
}

/**
 * The fake clock.
 */
class ManualClock implements FakeClock {
  /** The current instant. */
  private current: number;
  /** The waiting timers. */
  private timers: Timer[] = [];
  /** The next scheduling number. */
  private sequence = 0;
  /**
   * Wraps the steps of an advance, so that `renderView` can run them inside React's `act`; `null` runs them as they
   * are.
   */
  wrap: ((step: () => Promise<void>) => Promise<void>) | null = null;

  /**
   * Starts the clock.
   *
   * @param start - the first instant
   */
  constructor(start: number) {
    this.current = start;
  }

  /**
   * Returns the current instant.
   *
   * @returns milliseconds since the epoch
   */
  now(): number {
    return this.current;
  }

  /**
   * Schedules a callback.
   *
   * @param callback - what to run
   * @param delayMs - the delay
   * @returns a function that cancels the timer
   */
  schedule(callback: () => void, delayMs: number): () => void {
    const timer: Timer = { due: this.current + Math.max(0, delayMs), sequence: this.sequence++, callback };
    this.timers.push(timer);
    return () => {
      this.timers = this.timers.filter((candidate) => candidate !== timer);
    };
  }

  /**
   * Moves the clock and runs due timers, inside `act` when a view is rendered.
   *
   * @param ms - how far to move
   * @returns a promise that settles when every due timer ran
   */
  advance(ms: number): Promise<void> {
    const wrap = this.wrap;
    return wrap === null ? this.advanceRaw(ms) : wrap(() => this.advanceRaw(ms));
  }

  /**
   * Moves the clock and runs due timers, outside `act`.
   *
   * @param ms - how far to move
   * @returns a promise that settles when every due timer ran
   */
  async advanceRaw(ms: number): Promise<void> {
    const target = this.current + Math.max(0, ms);
    await settle();
    for (;;) {
      const next = this.nextTimer();
      if (next === null || next.due > target) {
        break;
      }
      this.timers = this.timers.filter((candidate) => candidate !== next);
      this.current = Math.max(this.current, next.due);
      next.callback();
      await settle();
    }
    this.current = target;
    await settle();
  }

  /**
   * Runs every timer until none is left.
   *
   * @returns a promise that settles when no timer is left
   * @throws Error if more than 10,000 timers ran
   */
  runAll(): Promise<void> {
    const run = async (): Promise<void> => {
      await settle();
      for (let count = 0; ; count++) {
        const next = this.nextTimer();
        if (next === null) {
          return;
        }
        if (count >= RUN_ALL_LIMIT) {
          throw new Error(`runAll stopped after ${RUN_ALL_LIMIT} timers: a timer reschedules itself forever.`);
        }
        this.timers = this.timers.filter((candidate) => candidate !== next);
        this.current = Math.max(this.current, next.due);
        next.callback();
        await settle();
      }
    };
    const wrap = this.wrap;
    return wrap === null ? run() : wrap(run);
  }

  /**
   * Returns the number of waiting timers.
   *
   * @returns the count
   */
  /**
   * Runs the timers scheduled now and those they schedule up to the last of them.
   *
   * @returns a promise that settles when they ran
   */
  runPending(): Promise<void> {
    const run = async (): Promise<void> => {
      await settle();
      let last: number | null = null;
      for (const timer of this.timers) {
        last = last === null ? timer.due : Math.max(last, timer.due);
      }
      if (last !== null) {
        await this.advanceRaw(last - this.current);
      }
    };
    const wrap = this.wrap;
    return wrap === null ? run() : wrap(run);
  }

  /**
   * Returns the number of timers waiting to run.
   *
   * @returns the count
   */
  pending(): number {
    return this.timers.length;
  }

  /**
   * Returns the timer that falls due first.
   *
   * @returns the timer, or `null` when none waits
   */
  private nextTimer(): Timer | null {
    let next: Timer | null = null;
    for (const timer of this.timers) {
      if (next === null || timer.due < next.due || (timer.due === next.due && timer.sequence < next.sequence)) {
        next = timer;
      }
    }
    return next;
  }
}

/**
 * A storage in memory with the methods of the browser's `Storage`.
 */
class MemoryStorage {
  /** The entries. */
  private readonly entries = new Map<string, string>();
  /** The keys in their order; `null` after a change. */
  private keys: readonly string[] | null = null;

  /**
   * Returns the number of entries.
   *
   * @returns the number of entries
   */
  get length(): number {
    return this.entries.size;
  }

  /**
   * Returns the key at a position.
   *
   * @param index - the position
   * @returns the key, or `null`
   */
  key(index: number): string | null {
    this.keys ??= [...this.entries.keys()];
    return this.keys[index] ?? null;
  }

  /**
   * Returns a value.
   *
   * @param key - the key
   * @returns the value, or `null`
   */
  getItem(key: string): string | null {
    return this.entries.get(key) ?? null;
  }

  /**
   * Stores a value.
   *
   * @param key - the key
   * @param value - the value
   */
  setItem(key: string, value: string): void {
    this.entries.set(String(key), String(value));
    this.keys = null;
  }

  /**
   * Removes a value.
   *
   * @param key - the key
   */
  removeItem(key: string): void {
    this.entries.delete(key);
    this.keys = null;
  }

  /**
   * Removes every value.
   */
  clear(): void {
    this.entries.clear();
    this.keys = null;
  }
}

/**
 * The tab channels shared by a host and its peers, by name.
 */
class ChannelBus {
  /** The open endpoints by channel name. */
  private readonly endpoints = new Map<string, Set<(message: unknown) => void>>();

  /**
   * Opens an endpoint of a channel.
   *
   * @param name - the channel's name
   * @param lose - decides which of the endpoint's messages get lost
   * @returns the endpoint
   */
  open(name: string, lose: (message: unknown) => boolean = () => false): HostChannel {
    let members = this.endpoints.get(name);
    if (members === undefined) {
      members = new Set();
      this.endpoints.set(name, members);
    }
    const channelMembers = members;
    const listeners = new Set<(message: unknown) => void>();
    const deliver = (message: unknown): void => {
      for (const listener of [...listeners]) {
        listener(message);
      }
    };
    channelMembers.add(deliver);
    let closed = false;
    return {
      postMessage: (message: unknown) => {
        if (closed || lose(message)) {
          return;
        }
        const copy = structuredClone(message);
        for (const member of [...channelMembers]) {
          if (member !== deliver) {
            queueMicrotask(() => member(copy));
          }
        }
      },
      subscribe: (listener: (message: unknown) => void) => {
        const entry = (message: unknown): void => listener(message);
        listeners.add(entry);
        return () => {
          listeners.delete(entry);
        };
      },
      close: () => {
        closed = true;
        channelMembers.delete(deliver);
        listeners.clear();
      },
    };
  }
}

/**
 * A request for a lock that waits or holds it.
 */
interface LockRequest {
  /** Called with the lock or with `null`. */
  readonly callback: (lock: object | null) => Promise<void>;
  /** Settles the request's promise. */
  readonly resolve: () => void;
  /** Rejects the request's promise. */
  readonly reject: (error: unknown) => void;
}

/**
 * The Web Locks of a host and its peers: exclusive locks by name, granted in the order they were requested.
 *
 * @remarks
 * Grants, refusals and rejections happen in microtasks, as the browser's are asynchronous, so a test sees them after
 * the next clock step.
 */
class MemoryLocks implements HostLocks {
  /** The holder of each held lock. */
  private readonly held = new Map<string, LockRequest>();
  /** The waiting requests of each lock, in order. */
  private readonly waiting = new Map<string, LockRequest[]>();

  /**
   * Requests a lock.
   *
   * @param name - the lock's name
   * @param options - the request's options
   * @param callback - called with the lock, or `null` for `ifAvailable` when it is taken
   * @returns a promise of the request's end
   */
  request(name: string, options: HostLockOptions, callback: (lock: object | null) => Promise<void>): Promise<void> {
    return new Promise<void>((resolve, reject) => {
      const request: LockRequest = { callback, resolve, reject };
      if (options.signal?.aborted === true) {
        reject(abortError());
        return;
      }
      const busy = this.held.has(name) || (this.waiting.get(name)?.length ?? 0) > 0;
      if (options.steal === true) {
        const holder = this.held.get(name);
        if (holder !== undefined) {
          this.held.delete(name);
          queueMicrotask(() => holder.reject(abortError()));
        }
        this.grant(name, request);
        return;
      }
      if (!busy) {
        this.grant(name, request);
        return;
      }
      if (options.ifAvailable === true) {
        queueMicrotask(() => {
          callback(null).then(resolve, reject);
        });
        return;
      }
      const queue = this.waiting.get(name) ?? [];
      queue.push(request);
      this.waiting.set(name, queue);
      options.signal?.addEventListener(
        "abort",
        () => {
          const current = this.waiting.get(name) ?? [];
          if (current.includes(request)) {
            this.waiting.set(name, current.filter((candidate) => candidate !== request));
            reject(abortError());
          }
        },
        { once: true },
      );
    });
  }

  /**
   * Grants a lock and releases it when the callback's promise settles.
   *
   * @param name - the lock's name
   * @param request - the request
   */
  private grant(name: string, request: LockRequest): void {
    this.held.set(name, request);
    queueMicrotask(() => {
      let held: Promise<void>;
      try {
        held = request.callback({ name, mode: "exclusive" });
      } catch (error: unknown) {
        held = Promise.reject(error);
      }
      held.then(
        () => {
          this.release(name, request);
          request.resolve();
        },
        (error: unknown) => {
          this.release(name, request);
          request.reject(error);
        },
      );
    });
  }

  /**
   * Releases a lock its holder held, unless it was stolen, and grants it to the next waiting request.
   *
   * @param name - the lock's name
   * @param request - the holder
   */
  private release(name: string, request: LockRequest): void {
    if (this.held.get(name) !== request) {
      return;
    }
    this.held.delete(name);
    const queue = this.waiting.get(name) ?? [];
    const next = queue.shift();
    if (next !== undefined) {
      this.grant(name, next);
    }
  }
}

/**
 * Creates the error a withdrawn or stolen lock request rejects with.
 *
 * @returns an `AbortError`
 */
function abortError(): Error {
  return new DOMException("The lock request was aborted.", "AbortError");
}

/**
 * One document on the fake server.
 */
interface StoredDocument {
  /** The summary. */
  summary: DocumentSummaryView;
  /** The content, kept as a private copy. */
  content: unknown;
  /** The migration of the latest upgrade, or `null`. */
  migrate: ((content: unknown, fromDataVersion: number) => unknown) | null;
  /** The revisions of a document stored in parts, or `null` for any other document. */
  revisions: PartRevisions | null;
}

/**
 * The revisions of a document stored in parts: the document version of the save that last wrote each.
 */
interface PartRevisions {
  /** The head's revision. */
  head: number;
  /** Each existing part's revision, by key. */
  readonly parts: Map<string, number>;
  /** Every state the whole form had, oldest first, for restores: the fake keeps one state per change. */
  readonly states: { readonly at: number; readonly content: unknown }[];
}

/**
 * Returns the length of a value's JSON text in UTF-8 bytes, as the server measures parts.
 *
 * @param value - the value
 * @returns the length in bytes
 */
function utf8Size(value: unknown): number {
  return new TextEncoder().encode(JSON.stringify(value) ?? "").length;
}

/**
 * The whole form of a document stored in parts.
 */
interface WholeParts {
  /** The head. */
  readonly head: unknown;
  /** The parts by key. */
  readonly parts: Record<string, unknown>;
}

/**
 * Reads the whole form of a document stored in parts.
 *
 * @param content - the stored content
 * @returns the head and the parts; an empty part map when the content has none
 */
function wholeParts(content: unknown): WholeParts {
  const record = typeof content === "object" && content !== null ? (content as Record<string, unknown>) : {};
  const parts = record.parts;
  return {
    head: record.head ?? null,
    parts: typeof parts === "object" && parts !== null && !Array.isArray(parts) ? (parts as Record<string, unknown>) : {},
  };
}

/**
 * Returns a short, stable hash of a value's JSON text, standing in for the server's SHA-256.
 *
 * @param value - the value
 * @returns the hash as hex
 */
function fakeHash(value: unknown): string {
  const text = JSON.stringify(value) ?? "";
  let hash = 0x811c9dc5;
  for (let index = 0; index < text.length; index++) {
    hash = Math.imul(hash ^ text.charCodeAt(index), 0x01000193) >>> 0;
  }
  return hash.toString(16).padStart(8, "0");
}

/**
 * The fake server.
 */
class MemoryServer implements FakeServer {
  /** The documents. */
  private readonly documents = new Map<string, StoredDocument>();
  /** The ids of deleted documents. */
  private readonly removed = new Set<string>();
  /** The queued failures per operation. */
  private readonly failures = new Map<FakeOperation, ScriptedProblem[]>();
  /** The write rules of documents stored in parts: which parts (and `@head`) a writer may not change. */
  private readonly partRules = new Map<string, (key: string, by: UserReferenceView) => boolean>();
  /** The write rules of documents: which places a writer may not change, as the server's write guard decides. */
  private readonly rules = new Map<string, (path: string, by: UserReferenceView) => boolean>();
  /** The gates of held operations. */
  private readonly gates = new Map<FakeOperation, { readonly wait: Promise<void>; readonly open: () => void }>();
  /** The saves handled. */
  private readonly saveLog: FakeSave[] = [];
  /** The saves of parts handled. */
  private readonly partSaveLog: FakePartSave[] = [];
  /**
   * The id of the save that last wrote each part and the head (`@head`) of a document, with the revision it wrote;
   * a later write without an id leaves a revision the id no longer matches.
   */
  private readonly partSaveIds = new Map<string, Map<string, { readonly id: string; readonly revision: number }>>();
  /** The object searches received. */
  private readonly searchLog: FakeObjectSearch[] = [];
  /** The part keys whose saves the server refuses. */
  private readonly refusedParts = new Set<string>();
  /** The uses of the objects of layers, by layer id. */
  layerUses: FakeReferenceAnswer = {};
  /** Who wrote which cells of live grids last. */
  private readonly liveWriters: FakeWriters = new Map();
  /** The stroke journal per document, oldest first, as the server keeps it for live edits. */
  private readonly strokeJournal = new Map<string, LiveStroke[]>();
  /** The cells each journaled grid stroke wrote, as column, row, the value before its first write and the last one. */
  private readonly strokeCells = new Map<string, Map<string, [number, number, number, number]>>();
  /** Numbers the journal's entries. */
  private counter = 0;
  /** Hears of changes to parts outside the live channel. */
  private partsListener: ((documentId: string, keys?: readonly string[]) => void) | null = null;
  /** The read budget of parts, in UTF-8 bytes. */
  private readBudget: number = PART_LIMITS.readBudgetBytes;
  /** The content history of every document. */
  private readonly journal = new FakeJournal();
  /** The reads handled. */
  private reads = 0;
  /** The next generated document number. */
  private nextId = 1;
  /** The clock that stamps changes. */
  private readonly clock: FakeClock;
  /** Turns stored content into the canonical form. */
  private readonly canonicalize: (content: unknown) => unknown;
  /** Counts the changes to the set of documents and to their summaries. */
  private revisionCount = 0;
  /** Called after every such change. */
  private readonly changeListeners = new Set<() => void>();

  /**
   * Creates an empty server.
   *
   * @param clock - the clock that stamps changes
   * @param canonicalize - turns stored content into the canonical form
   */
  constructor(clock: FakeClock, canonicalize: (content: unknown) => unknown = (content) => content) {
    this.clock = clock;
    this.canonicalize = canonicalize;
  }

  /**
   * Returns how often the documents or their summaries changed.
   *
   * @returns the count
   */
  get revision(): number {
    return this.revisionCount;
  }

  /**
   * Listens for changes to the documents and their summaries.
   *
   * @param listener - called after each change
   * @returns a function that stops listening
   */
  onChange(listener: () => void): () => void {
    this.changeListeners.add(listener);
    return () => {
      this.changeListeners.delete(listener);
    };
  }

  /**
   * Records a change and tells the listeners.
   */
  private changed(): void {
    this.revisionCount += 1;
    for (const listener of [...this.changeListeners]) {
      listener();
    }
  }

  /**
   * Returns every save handled.
   *
   * @returns every save handled
   */
  get saves(): readonly FakeSave[] {
    return [...this.saveLog];
  }

  /**
   * Returns the number of reads handled.
   *
   * @returns the number of reads handled
   */
  get readCount(): number {
    return this.reads;
  }

  /**
   * Adds a document.
   *
   * @param seed - the document
   * @returns the document as read
   * @throws Error if the id exists
   */
  add(seed: FakeDocumentSeed): DocumentRead {
    const id = seed.id ?? `document-${this.nextId++}`;
    if (this.documents.has(id)) {
      throw new Error(`The fake server has a document ${id} already.`);
    }
    this.removed.delete(id);
    this.documents.set(id, {
      summary: {
        id,
        module: seed.module,
        type: seed.type,
        name: seed.name ?? "Document",
        version: seed.version ?? 0,
        dataVersion: seed.dataVersion ?? 1,
        updatedAt: this.instant(),
        updatedBy: null,
        progress: [...(seed.progress ?? [])],
        work: [...(seed.work ?? [])],
        folder: seed.folder ?? null,
        location: seed.location ?? "",
      },
      content: structuredClone(seed.content),
      migrate: null,
      revisions:
        seed.parted === true
          ? {
              head: seed.version ?? 0,
              parts: new Map(Object.keys(wholeParts(seed.content).parts).map((key) => [key, seed.version ?? 0])),
              states: [{ at: this.clock.now(), content: structuredClone(seed.content) }],
            }
          : null,
    });
    this.changed();
    return this.readOf(id);
  }

  /**
   * Returns the summaries of every document.
   *
   * @returns the summaries
   */
  list(): readonly DocumentSummaryView[] {
    return [...this.documents.values()].map((stored) => ({ ...stored.summary, progress: [...stored.summary.progress] }));
  }

  /**
   * Replaces the progress of a document.
   *
   * @param documentId - the document
   * @param progress - the facets
   * @throws Error if the document does not exist
   */
  setProgress(documentId: string, progress: readonly ProgressFacetView[]): void {
    const stored = this.require(documentId);
    stored.summary = { ...stored.summary, progress: [...progress] };
    this.changed();
  }

  /**
   * Returns a document without counting a read.
   *
   * @param documentId - the document
   * @returns the document, or `null`
   */
  get(documentId: string): DocumentRead | null {
    return this.documents.has(documentId) ? this.readOf(documentId) : null;
  }

  /**
   * Returns a document as the shell opens it, without counting a read: whole, or, when it is stored in parts, with
   * its head alone (`{ head, parts: {} }` and `parts: "head"`), as the server answers the shell.
   *
   * @param documentId - the document
   * @returns the document as opened
   * @throws Error if the document does not exist
   */
  opened(documentId: string): DocumentRead {
    const read = this.readOf(documentId);
    if (this.require(documentId).revisions === null) {
      return read;
    }
    return { summary: read.summary, content: { head: wholeParts(read.content).head, parts: {} }, parts: "head" };
  }

  /**
   * Changes a document as another user would.
   *
   * @param documentId - the document
   * @param update - computes the new content
   * @param by - who changed it; Ada by default
   * @returns the changed document
   * @throws Error if the document does not exist
   */
  edit(documentId: string, update: (content: unknown) => unknown, by: UserReferenceView = OTHER_USER): DocumentRead {
    const stored = this.require(documentId);
    const before = stored.content;
    stored.content = structuredClone(this.canonicalize(update(structuredClone(stored.content))));
    this.touch(stored, by);
    this.revise(stored, before);
    this.journal.record(documentId, before, stored.content, this.journalContext(stored, by, "edit"));
    return this.readOf(documentId);
  }

  /**
   * Returns a document's content history, newest first.
   *
   * @param documentId - the document
   * @returns the changes
   */
  history(documentId: string): readonly ContentRevision[] {
    const stored = this.documents.get(documentId);
    return stored === undefined ? [] : this.journal.all(documentId, stored.summary.dataVersion);
  }

  /**
   * Adds a scripted change to a document's history.
   *
   * @param documentId - the document
   * @param seed - the change
   * @param user - the person a seed without `by` is attributed to
   * @throws Error if the document does not exist
   */
  addHistory(documentId: string, seed: FakeHistorySeed, user: UserReferenceView = OTHER_USER): void {
    const stored = this.require(documentId);
    this.journal.add(documentId, seed, {
      at: this.clock.now(),
      revision: stored.summary.version,
      dataVersion: stored.summary.dataVersion,
      user,
    });
    this.changed();
  }

  /**
   * Answers a history read.
   *
   * @param documentId - the document
   * @param query - the path, cursor and page size
   * @param signal - aborts the request
   * @returns the page, newest first
   * @throws Error with a `status` when the document does not exist, the cursor is unknown or a failure was scripted
   */
  async readHistory(documentId: string, query: HistoryQuery, signal: AbortSignal | undefined): Promise<readonly ContentRevision[]> {
    const stored = await this.historyRequest(documentId, signal);
    try {
      return this.journal.page(documentId, query, stored.summary.dataVersion);
    } catch (error) {
      throw Object.assign(new Error(error instanceof Error ? error.message : String(error)), { status: 422 });
    }
  }

  /**
   * Answers a read of the latest changes.
   *
   * @param documentId - the document
   * @param prefix - the history path
   * @param signal - aborts the request
   * @returns the latest change by path
   * @throws Error with a `status` when the document does not exist or a failure was scripted
   */
  async readLastChanges(documentId: string, prefix: string, signal: AbortSignal | undefined): Promise<ReadonlyMap<string, LastChange>> {
    await this.historyRequest(documentId, signal);
    return this.journal.latest(documentId, prefix);
  }

  /**
   * Passes the gate and the scripted failures of a history read.
   *
   * @param documentId - the document
   * @param signal - aborts the request
   * @returns the stored document
   * @throws Error with a `status` when the request fails
   */
  private async historyRequest(documentId: string, signal: AbortSignal | undefined): Promise<StoredDocument> {
    await this.pass("history");
    if (signal?.aborted === true) {
      throw abortError();
    }
    const failure = this.takeFailure("history");
    if (failure !== null) {
      throw Object.assign(new Error(failure.message), { status: failure.status });
    }
    const stored = this.documents.get(documentId);
    if (stored === undefined) {
      throw Object.assign(new Error(`The fake server has no document ${documentId}.`), { status: 404 });
    }
    return stored;
  }

  /**
   * Returns what the journal needs to know about a stored change.
   *
   * @param stored - the document, after the change
   * @param user - who changed it
   * @param kind - why
   * @returns the context
   */
  private journalContext(stored: StoredDocument, user: UserReferenceView | null, kind: ContentChangeKind) {
    return { revision: stored.summary.version, dataVersion: stored.summary.dataVersion, at: this.clock.now(), user, kind } as const;
  }

  /**
   * Deletes a document.
   *
   * @param documentId - the document
   */
  remove(documentId: string): void {
    this.documents.delete(documentId);
    this.journal.remove(documentId);
    this.removed.add(documentId);
    this.changed();
  }

  /**
   * Upgrades a document to a new data version.
   *
   * @param documentId - the document
   * @param dataVersion - the new data version
   * @param migrate - the migration
   * @returns the migrated document
   * @throws Error if the document does not exist or the data version is not higher
   */
  upgrade(documentId: string, dataVersion: number, migrate: (content: unknown, fromDataVersion: number) => unknown): DocumentRead {
    const stored = this.require(documentId);
    if (dataVersion <= stored.summary.dataVersion) {
      throw new Error(`The data version ${dataVersion} is not higher than ${stored.summary.dataVersion}.`);
    }
    stored.content = structuredClone(this.canonicalize(migrate(structuredClone(stored.content), stored.summary.dataVersion)));
    stored.migrate = migrate;
    stored.summary = { ...stored.summary, dataVersion };
    this.touch(stored, stored.summary.updatedBy);
    return this.readOf(documentId);
  }

  /**
   * Sets which parts of a document stored in parts a writer may not change, or lifts the rule.
   *
   * @param documentId - the document
   * @param refuse - tells for a part key (or `@head`) and the writer whether the server refuses the change, or `null`
   */
  restrictParts(documentId: string, refuse: ((key: string, by: UserReferenceView) => boolean) | null): void {
    if (refuse === null) {
      this.partRules.delete(documentId);
    } else {
      this.partRules.set(documentId, refuse);
    }
  }

  /**
   * Sets which places of a document a writer may not change, or lifts the rule.
   *
   * @param documentId - the document
   * @param refuse - tells for a leaf's history path and the writer whether the server refuses the change, or `null`
   */
  restrict(documentId: string, refuse: ((path: string, by: UserReferenceView) => boolean) | null): void {
    if (refuse === null) {
      this.rules.delete(documentId);
    } else {
      this.rules.set(documentId, refuse);
    }
  }

  /**
   * Queues a failure.
   *
   * @param operation - the operation
   * @param problem - the failure
   */
  failNext(operation: FakeOperation, problem: ScriptedProblem): void {
    const queue = this.failures.get(operation) ?? [];
    queue.push(problem);
    this.failures.set(operation, queue);
  }

  /**
   * Holds the requests of an operation.
   *
   * @param operation - the operation
   * @returns the release function
   */
  hold(operation: FakeOperation): () => void {
    const existing = this.gates.get(operation);
    if (existing !== undefined) {
      return existing.open;
    }
    let resolve: () => void = () => undefined;
    const wait = new Promise<void>((done) => {
      resolve = done;
    });
    let released = false;
    const open = (): void => {
      if (released) {
        return;
      }
      released = true;
      if (this.gates.get(operation)?.open === open) {
        this.gates.delete(operation);
      }
      resolve();
    };
    this.gates.set(operation, { wait, open });
    return open;
  }

  /**
   * Answers a read.
   *
   * @param documentId - the document
   * @param ifNoneMatch - the version the caller has, or `null`
   * @param signal - aborts the request
   * @returns the outcome
   */
  async read(documentId: string, ifNoneMatch: number | null, signal: AbortSignal | undefined): Promise<ReadResult> {
    await this.pass("read");
    if (signal?.aborted === true) {
      return problemOf("network", { problem: "network", message: "The request was aborted." });
    }
    this.reads++;
    const failure = this.takeFailure("read");
    if (failure !== null) {
      return failure;
    }
    const stored = this.documents.get(documentId);
    if (stored === undefined) {
      return problemOf("gone", { problem: "gone" });
    }
    if (ifNoneMatch !== null && ifNoneMatch === stored.summary.version) {
      return { kind: "unchanged" };
    }
    return { kind: "read", read: this.opened(documentId) };
  }

  /**
   * Answers a save.
   *
   * @param documentId - the document
   * @param content - the content
   * @param version - the version sent
   * @param dataVersion - the data version sent
   * @param by - who saves
   * @param kind - why the content changes
   * @param saveId - the id the client gave this save; a repeat of the save that produced the newest version is
   *   answered as saved, without a new version
   * @returns the outcome
   */
  async save(
    documentId: string,
    content: unknown,
    version: number,
    dataVersion: number,
    by: UserReferenceView,
    kind: ContentChangeKind = "edit",
    saveId?: string,
  ): Promise<SaveResult> {
    await this.pass("save");
    const record = (problem: ProblemKind | null): void => {
      this.saveLog.push({ documentId, content: structuredClone(content), version, dataVersion, at: this.clock.now(), problem, kind });
    };
    const failure = this.takeFailure("save");
    if (failure !== null) {
      record(failure.problem);
      return failure;
    }
    const stored = this.documents.get(documentId);
    if (stored === undefined) {
      record("gone");
      return problemOf("gone", { problem: "gone" });
    }
    if (dataVersion !== stored.summary.dataVersion) {
      record("data-version");
      return problemOf("data-version", {
        problem: "data-version",
        message: `The content is in data version ${dataVersion}; the module expects ${stored.summary.dataVersion}.`,
      });
    }
    if (saveId !== undefined && stored.summary.saveId === saveId) {
      // The save that produced the newest version, sent again because its answer was lost.
      return { kind: "saved", read: this.readOf(documentId) };
    }
    if (version !== stored.summary.version) {
      record("version-conflict");
      return problemOf("version-conflict", {
        problem: "version-conflict",
        message: `The version ${version} is outdated; the document is at ${stored.summary.version}.`,
      });
    }
    const rule = this.rules.get(documentId);
    if (rule !== undefined) {
      // As the server's write guard: every changed leaf is checked, and one refused leaf refuses the whole save.
      const refused = leafChanges(stored.content, this.canonicalize(structuredClone(content))).filter((change) => rule(change.path, by));
      if (refused.length > 0) {
        record("write-refused");
        return {
          ...problemOf("write-refused", { problem: "write-refused", message: "You may not change every place this save changes." }),
          refused: refused.map((change) => ({ path: change.path })),
        };
      }
    }
    const before = stored.content;
    stored.content = structuredClone(this.canonicalize(structuredClone(content)));
    this.touch(stored, by, saveId);
    this.revise(stored, before);
    this.journal.record(documentId, before, stored.content, this.journalContext(stored, by, kind));
    record(null);
    // As the real server, a whole save tells everyone who has the document open to read it again.
    this.partsListener?.(documentId);
    return { kind: "saved", read: this.readOf(documentId) };
  }

  /**
   * Answers a migration request.
   *
   * @param documentId - the document whose type's migration applies
   * @param content - the content
   * @param dataVersion - its data version
   * @returns the outcome
   */
  async migrateContent(documentId: string, content: unknown, dataVersion: number): Promise<MigrationResult> {
    await this.pass("migrate");
    const failure = this.takeFailure("migrate");
    if (failure !== null) {
      return failure;
    }
    const stored = this.documents.get(documentId);
    if (stored === undefined) {
      return problemOf("gone", { problem: "gone" });
    }
    const current = stored.summary.dataVersion;
    if (dataVersion > current) {
      return problemOf("data-version", { problem: "data-version", message: `The data version ${dataVersion} is newer than ${current}.` });
    }
    const migrated = dataVersion === current || stored.migrate === null ? content : stored.migrate(structuredClone(content), dataVersion);
    return { kind: "migrated", content: structuredClone(this.canonicalize(structuredClone(migrated))), dataVersion: current };
  }

  /**
   * Waits while an operation is held.
   *
   * @param operation - the operation
   * @returns a promise that settles when the operation may pass
   */
  private async pass(operation: FakeOperation): Promise<void> {
    const gate = this.gates.get(operation);
    if (gate !== undefined) {
      await gate.wait;
    }
  }

  /**
   * Takes the next queued failure of an operation.
   *
   * @param operation - the operation
   * @returns the failure as a result, or `null`
   */
  private takeFailure(operation: FakeOperation): ProblemResult | null {
    const next = this.failures.get(operation)?.shift();
    return next === undefined ? null : problemOf(next.problem, next);
  }

  /**
   * Returns a stored document.
   *
   * @param documentId - the document
   * @returns the document
   * @throws Error if it does not exist
   */
  private require(documentId: string): StoredDocument {
    const stored = this.documents.get(documentId);
    if (stored === undefined) {
      throw new Error(`The fake server has no document ${documentId}.`);
    }
    return stored;
  }

  /**
   * Returns every save of parts handled.
   *
   * @returns every save of parts handled
   */
  get partSaves(): readonly FakePartSave[] {
    return [...this.partSaveLog];
  }

  /**
   * Returns every object search received.
   *
   * @returns every object search received, refused ones included
   */
  get searches(): readonly FakeObjectSearch[] {
    return [...this.searchLog];
  }

  /**
   * Searches the objects of a document stored in parts as the server does.
   *
   * @param documentId - the document
   * @param request - the search
   * @param signal - aborts the request
   * @returns the outcome
   */
  async searchObjects(documentId: string, request: ObjectSearchRequest, signal?: AbortSignal): Promise<ObjectSearchOutcome> {
    this.searchLog.push({ documentId, request: structuredClone(request) });
    const stored = await this.partRequest(documentId, signal);
    if ("kind" in stored) {
      return stored;
    }
    return searchStoredObjects(wholeParts(stored.document.content).parts, request, stored.document.summary.version);
  }

  /**
   * Changes one part as another user would.
   *
   * @param documentId - the document
   * @param key - the part's key, or `@head` for the head
   * @param update - computes the new content; `undefined` removes the part
   * @param by - who changed it
   * @param saveId - the id of that person's save, such as a `keep_…` id for a decision; none by default
   * @throws Error if the document does not exist or is not stored in parts
   */
  editPart(documentId: string, key: string, update: (content: unknown) => unknown, by: UserReferenceView = OTHER_USER, saveId?: string): void {
    const stored = this.requireParted(documentId);
    const before = stored.content;
    const whole = wholeParts(stored.content);
    if (key === HEAD_CONFLICT) {
      // The head, as another user's save of it.
      stored.content = structuredClone(this.canonicalize({ head: update(structuredClone(whole.head)), parts: whole.parts }));
    } else {
      const next = update(structuredClone(whole.parts[key]));
      const parts = Object.fromEntries(Object.entries(whole.parts).filter(([existing]) => existing !== key));
      if (next !== undefined) {
        parts[key] = next;
      }
      stored.content = structuredClone(this.canonicalize({ head: whole.head, parts }));
    }
    this.touch(stored, by, saveId);
    this.revise(stored, before);
    if (saveId !== undefined && stored.revisions !== null) {
      const ids = this.partSaveIds.get(documentId) ?? new Map<string, { readonly id: string; readonly revision: number }>();
      ids.set(key, { id: saveId, revision: key === HEAD_CONFLICT ? stored.revisions.head : (stored.revisions.parts.get(key) ?? 0) });
      this.partSaveIds.set(documentId, ids);
    }
    this.journal.record(documentId, before, stored.content, this.journalContext(stored, by, "edit"));
    this.partsListener?.(documentId, [key]);
  }

  /**
   * Answers a read of one page of the part index.
   *
   * @param documentId - the document
   * @param page - where the page starts and how long it is
   * @param signal - aborts the request
   * @returns the outcome
   */
  async readPartIndex(documentId: string, page: PartIndexPage | undefined, signal: AbortSignal | undefined): Promise<PartIndexResult> {
    const stored = await this.partRequest(documentId, signal);
    if ("kind" in stored) {
      return stored;
    }
    const limit = page?.limit ?? PART_LIMITS.maxIndexPage;
    if (limit < 1 || limit > PART_LIMITS.maxIndexPage) {
      return problemOf("rejected", { problem: "rejected", message: "The page limit is out of range." });
    }
    const whole = wholeParts(stored.document.content);
    const after = page?.after;
    const sorted = Object.keys(whole.parts)
      .sort()
      .filter((key) => after === undefined || key > after);
    const next = sorted.length > limit ? (sorted[limit - 1] ?? null) : null;
    const parts = sorted
      .slice(0, limit)
      .map((key) => ({
        key,
        revision: stored.revisions.parts.get(key) ?? 0,
        hash: fakeHash(whole.parts[key]),
        size: utf8Size(whole.parts[key]),
        dataVersion: stored.document.summary.dataVersion,
      }));
    return { kind: "index", index: { summary: this.readOf(documentId).summary, headRevision: stored.revisions.head, parts, next } };
  }

  /**
   * Answers a read of parts.
   *
   * @param documentId - the document
   * @param request - the keys and whether to read the head
   * @param signal - aborts the request
   * @returns the outcome
   */
  async readParts(documentId: string, request: PartsReadRequest, signal: AbortSignal | undefined): Promise<PartsReadResult> {
    const stored = await this.partRequest(documentId, signal);
    if ("kind" in stored) {
      return stored;
    }
    if (request.keys.length > PART_LIMITS.maxKeysPerRead || request.keys.some((key) => !isPartKey(key))) {
      return problemOf("rejected", { problem: "rejected", message: "The keys are invalid or too many." });
    }
    this.reads++;
    const whole = wholeParts(stored.document.content);
    const keys = [...new Set(request.keys)];
    const chosen: string[] = [];
    const absent: string[] = [];
    const omitted: string[] = [];
    let budget = this.readBudget;
    for (const key of keys) {
      if (!Object.hasOwn(whole.parts, key)) {
        absent.push(key);
        continue;
      }
      const size = utf8Size(whole.parts[key]);
      if (omitted.length === 0 && (chosen.length === 0 || size <= budget)) {
        chosen.push(key);
        budget -= size;
      } else {
        omitted.push(key);
      }
    }
    return {
      kind: "parts",
      read: {
        summary: this.readOf(documentId).summary,
        dataVersion: stored.document.summary.dataVersion,
        head: request.head ? { content: structuredClone(whole.head), revision: stored.revisions.head, saveId: this.partSaveId(documentId, HEAD_CONFLICT, stored.revisions.head) } : null,
        parts: chosen.sort().map((key) => ({
          key,
          content: structuredClone(whole.parts[key]),
          revision: stored.revisions.parts.get(key) ?? 0,
          hash: fakeHash(whole.parts[key]),
          saveId: this.partSaveId(documentId, key, stored.revisions.parts.get(key) ?? 0),
        })),
        absent,
        omitted,
      },
    };
  }

  /**
   * Returns the id of the save that wrote a part or the head at a revision.
   *
   * @param documentId - the document
   * @param key - the part key, or `@head`
   * @param revision - the revision it has now
   * @returns the id, or `null` when the save that wrote it had none
   */
  private partSaveId(documentId: string, key: string, revision: number): string | null {
    const known = this.partSaveIds.get(documentId)?.get(key);
    return known !== undefined && known.revision === revision ? known.id : null;
  }

  /**
   * Lists the layers a save would drop from the head although documents use their objects, as the server refuses it.
   *
   * @param before - the stored head
   * @param after - the head the save brings
   * @returns the layers, in the order of the stored head
   */
  private usedLayers(before: unknown, after: unknown): readonly UsedLayerView[] {
    const uses = this.layerUses;
    if (uses === "failing") {
      return [];
    }
    const kept = elementPaths(after);
    return [...elementPaths(before).keys()].flatMap((id) => {
      const answer = uses[String(id)];
      return answer === undefined || !answer.inUse || kept.has(id) ? [] : [{ kind: "objects", layer: String(id), documents: answer.documents }];
    });
  }

  /**
   * Answers a save of parts: all or nothing, refused with the outdated keys when a revision differs.
   *
   * @param documentId - the document
   * @param changes - the changes
   * @param by - who saves
   * @param kind - why the content changes
   * @returns the outcome
   */
  async saveParts(documentId: string, changes: PartChanges, by: UserReferenceView, kind: ContentChangeKind = "edit"): Promise<PartsSaveResult> {
    const record = (problem: ProblemKind | null): void => {
      this.partSaveLog.push({ documentId, changes: structuredClone(changes), at: this.clock.now(), problem });
    };
    const stored = await this.partRequest(documentId, undefined);
    if ("kind" in stored) {
      record(stored.problem);
      return stored;
    }
    const { document, revisions } = stored;
    const keys = changes.parts.map((change) => change.key);
    if (changes.parts.length > PART_LIMITS.maxPartsPerSave || keys.some((key) => !isPartKey(key)) || new Set(keys).size !== keys.length) {
      record("rejected");
      return problemOf("rejected", { problem: "rejected", message: "The keys are invalid, repeated or too many." });
    }
    if (changes.dataVersion !== document.summary.dataVersion) {
      record("data-version");
      return problemOf("data-version", { problem: "data-version" });
    }
    const large = changes.parts.find((change) => change.content !== null && change.content !== undefined && utf8Size(change.content) > PART_LIMITS.maxPartBytes);
    if (large !== undefined) {
      record("rejected");
      return problemOf("rejected", { problem: "rejected", status: 413, message: `The part ${large.key} is larger than allowed.` });
    }
    const refused = changes.head !== undefined && this.refusedParts.has(HEAD_CONFLICT) ? { key: HEAD_CONFLICT } : changes.parts.find((change) => this.refusedParts.has(change.key));
    if (refused !== undefined) {
      record("rejected");
      return problemOf("rejected", { problem: "rejected", status: 422, message: `The part ${refused.key} is not valid.` });
    }
    const rule = this.partRules.get(documentId);
    if (rule !== undefined) {
      // As the server's write guard: one refused part refuses the whole save, which names every refused part.
      const refusedKeys = [...(changes.head === undefined ? [] : [HEAD_CONFLICT]), ...keys].filter((key) => rule(key, by));
      if (refusedKeys.length > 0) {
        record("write-refused");
        return {
          ...problemOf("write-refused", { problem: "write-refused", message: "You may not change every part this save changes." }),
          refused: refusedKeys.map((key) => (key === HEAD_CONFLICT ? { path: "/head" } : { part: key, objectId: null })),
        };
      }
    }
    const conflicts: string[] = [];
    if (changes.head !== undefined && changes.head.baseRevision !== revisions.head) {
      conflicts.push(HEAD_CONFLICT);
    }
    for (const change of changes.parts) {
      if (change.baseRevision !== (revisions.parts.get(change.key) ?? 0)) {
        conflicts.push(change.key);
      }
    }
    if (conflicts.length > 0) {
      record("version-conflict");
      return { ...problemOf("version-conflict", { problem: "version-conflict" }), conflicts };
    }
    const whole = wholeParts(document.content);
    const used = changes.head === undefined ? [] : this.usedLayers(whole.head, changes.head.content);
    if (used.length > 0) {
      record("rejected");
      return { ...problemOf("rejected", { problem: "rejected", status: 409, message: "Objects of the layer are in use." }), usedLayers: used };
    }
    const removed = new Set(changes.parts.filter((change) => change.content === null || change.content === undefined).map((change) => change.key));
    const parts = Object.fromEntries(Object.entries(whole.parts).filter(([key]) => !removed.has(key)));
    for (const change of changes.parts) {
      if (!removed.has(change.key)) {
        parts[change.key] = structuredClone(change.content);
      }
    }
    record(null);
    const result = await this.store(documentId, document, { head: changes.head === undefined ? whole.head : structuredClone(changes.head.content), parts }, changes.parts.map((change) => change.key), changes.head !== undefined, by, kind);
    if (changes.saveId !== undefined && result.kind === "saved") {
      const ids = this.partSaveIds.get(documentId) ?? new Map<string, { readonly id: string; readonly revision: number }>();
      for (const part of result.saved.parts) {
        ids.set(part.key, { id: changes.saveId, revision: part.revision });
      }
      if (changes.head !== undefined) {
        ids.set(HEAD_CONFLICT, { id: changes.saveId, revision: result.saved.headRevision });
      }
      this.partSaveIds.set(documentId, ids);
    }
    return result;
  }

  /**
   * Answers a restore of parts: writes back what the part, the head alone, or the head and every part held at a time.
   *
   * @param documentId - the document
   * @param request - the time and the key
   * @param by - who restores
   * @returns the outcome, shaped like a save's
   */
  async restoreParts(documentId: string, request: PartsRestoreRequest, by: UserReferenceView): Promise<PartsSaveResult> {
    const stored = await this.partRequest(documentId, undefined);
    if ("kind" in stored) {
      return stored;
    }
    const at = Date.parse(request.at);
    if (Number.isNaN(at) || at > this.clock.now() || (request.key !== undefined && request.key !== HEAD_CONFLICT && !isPartKey(request.key))) {
      return problemOf("rejected", { problem: "rejected", message: "The time or the key is not valid." });
    }
    const { document, revisions } = stored;
    const state = [...revisions.states].reverse().find((candidate) => candidate.at <= at);
    const then = wholeParts(state?.content ?? { head: null, parts: {} });
    const now = wholeParts(document.content);
    const restored = new Map<string, unknown>(Object.entries(now.parts));
    let head = now.head;
    let keys: string[];
    if (request.key === HEAD_CONFLICT) {
      head = structuredClone(then.head);
      keys = [];
    } else {
      if (request.key === undefined) {
        head = structuredClone(then.head);
        keys = [...new Set([...Object.keys(now.parts), ...Object.keys(then.parts)])];
      } else {
        keys = [request.key];
      }
      for (const key of keys) {
        restored.delete(key);
        if (Object.hasOwn(then.parts, key)) {
          restored.set(key, structuredClone(then.parts[key]));
        }
      }
    }
    const parts = Object.fromEntries(restored);
    return this.store(documentId, document, { head, parts }, keys, request.key === undefined || request.key === HEAD_CONFLICT, by, "restore");
  }

  /**
   * Stores a new whole form of a parted document as the server does: nothing when nothing changed, else one new
   * version that becomes the revision of every changed part and of a changed head.
   *
   * @param documentId - the document
   * @param document - the stored document
   * @param next - the new head and parts
   * @param keys - the keys the request named, answered in key order
   * @param withHead - whether the answer carries the head
   * @param by - who changes it
   * @param kind - why the content changes
   * @param live - whether a live operation changes it, which the live channel hears of by itself
   * @returns the answer
   */
  private store(
    documentId: string,
    document: StoredDocument,
    next: WholeParts,
    keys: readonly string[],
    withHead: boolean,
    by: UserReferenceView,
    kind: ContentChangeKind,
    live = false,
  ): PartsSaveResult {
    if (!live) {
      this.partsListener?.(documentId, [...keys, HEAD_CONFLICT]);
    }
    const before = document.content;
    const content = structuredClone(this.canonicalize(next));
    if (JSON.stringify(content) !== JSON.stringify(before)) {
      document.content = content;
      this.touch(document, by);
      this.revise(document, before);
      this.journal.record(documentId, before, document.content, this.journalContext(document, by, kind));
    }
    const revisions = document.revisions as PartRevisions;
    const stored = wholeParts(document.content);
    return {
      kind: "saved",
      saved: {
        summary: this.readOf(documentId).summary,
        headRevision: revisions.head,
        head: withHead ? structuredClone(stored.head) : null,
        parts: [...keys].sort().map((key) =>
          Object.hasOwn(stored.parts, key)
            ? { key, content: structuredClone(stored.parts[key]), revision: revisions.parts.get(key) ?? 0, hash: fakeHash(stored.parts[key]) }
            : { key, content: null, revision: 0, hash: null },
        ),
      },
    };
  }

  /**
   * Applies a live operation on a grid or an object set to a document stored in parts, as the real server's handlers
   * do: stored at once, one new version, the payload for the others with the version as `rev` and, for cells painted
   * over, the notice `over`. Module rules are not applied.
   *
   * @param documentId - the document
   * @param kind - the operation's kind
   * @param data - its payload
   * @param by - who sent it
   * @param late - whether it was made without a connection, so its painting leaves newer painting of others
   * @returns the payload for the others, a refusal, or `null` for an operation of another kind
   */
  applyLive(
    documentId: string,
    kind: string,
    data: LiveJson,
    by: LivePerson,
    late = false,
  ): { readonly data: LiveJson; readonly echo?: LiveJson; readonly notices: ReadonlyMap<string, LiveJson> } | { readonly reason: string } | null {
    if (!FAKE_PART_KINDS.has(kind)) {
      return null;
    }
    const stored = this.documents.get(documentId);
    if (stored === undefined || stored.revisions === null) {
      return { reason: "not-found" };
    }
    const whole = wholeParts(stored.content);
    const before = kind.startsWith("grid.") ? fakeGridValues(whole.parts, data) : [];
    const outcome = applyFakePartOp(whole.parts, kind, data, by, this.liveWriters, this.readOf(documentId).summary.version + 1, late);
    if ("reason" in outcome) {
      return outcome;
    }
    const parts: Record<string, unknown> = Object.fromEntries(Object.entries(whole.parts).filter(([key]) => !outcome.parts.has(key)));
    for (const [key, content] of outcome.parts) {
      if (content !== undefined) {
        parts[key] = content;
      }
    }
    this.store(documentId, stored, { head: whole.head, parts }, [...outcome.parts.keys()], false, { username: by.username, displayName: by.displayName }, "edit", true);
    const answer = { data: { ...outcome.data, rev: this.readOf(documentId).summary.version }, notices: outcome.notices };
    const left = new Set<string>();
    const covered = ((outcome.echo as { readonly covered?: readonly number[] } | undefined)?.covered ?? []);
    for (let at = 0; at + 2 < covered.length; at += 3) {
      for (let column = 0; column < (covered[at + 2] ?? 0); column++) {
        left.add(`${String((covered[at] ?? 0) + column)},${String(covered[at + 1])}`);
      }
    }
    this.recordStroke(documentId, kind, data, by, before.filter(([x, y]) => !left.has(`${String(x)},${String(y)}`)));
    return outcome.echo === undefined ? answer : { ...answer, echo: outcome.echo };
  }

  /**
   * Reads the object a live operation names, as it is stored now.
   *
   * @param documentId - the document
   * @param data - the operation's payload
   * @returns the object, or `null` when the document has none of that id there
   */
  readLiveObject(documentId: string, data: LiveJson): LiveJson {
    const stored = this.documents.get(documentId);
    return stored === undefined ? null : fakeObject(wholeParts(stored.content).parts, data);
  }

  /**
   * Records an applied live operation in the stroke journal, as the server does: one entry per stroke id, extended by
   * each slice of the same stroke.
   *
   * @param documentId - the document
   * @param kind - the operation's kind
   * @param data - its payload
   * @param by - who sent it
   * @param written - the cells it wrote, as x, y, the value before and the value after
   */
  private recordStroke(documentId: string, kind: string, data: LiveJson, by: LivePerson, written: readonly (readonly [number, number, number, number])[] = []): void {
    const op = (typeof data === "object" && data !== null && !Array.isArray(data) ? data : {}) as Readonly<Record<string, LiveJson>>;
    const number = (value: LiveJson | undefined): number => (typeof value === "number" ? value : 0);
    let count = 1;
    let box = { minX: number(op.x), minY: number(op.y), maxX: number(op.x), maxY: number(op.y) };
    const shaped = (b: { minX: number; minY: number; maxX: number; maxY: number }): LiveStroke["box"] => ({ x: b.minX, y: b.minY, width: b.maxX - b.minX + 1, height: b.maxY - b.minY + 1 });
    if (kind === "grid.set" && Array.isArray(op.cells)) {
      const cells = op.cells as readonly number[];
      count = Math.floor(cells.length / 3);
      const xs = cells.filter((_, index) => index % 3 === 0);
      const ys = cells.filter((_, index) => index % 3 === 1);
      box = { minX: Math.min(...xs), minY: Math.min(...ys), maxX: Math.max(...xs), maxY: Math.max(...ys) };
    } else if (kind === "grid.fill" || kind === "grid.clear") {
      count = number(op.width) * number(op.height);
      box = { minX: number(op.x), minY: number(op.y), maxX: number(op.x) + number(op.width) - 1, maxY: number(op.y) + number(op.height) - 1 };
    }
    const names: Readonly<Record<string, string>> = { "grid.set": "paint", "grid.fill": "fill", "grid.clear": "clear" };
    const name = names[kind] ?? kind.slice(kind.indexOf(".") + 1);
    const target = `${typeof op.part === "string" ? op.part : ""}/${typeof op.layer === "string" ? op.layer : ""}`;
    const stroke = typeof op.stroke === "string" ? op.stroke : `fake-${String(this.counter++)}`;
    const entries = this.strokeJournal.get(documentId) ?? [];
    this.strokeJournal.set(documentId, entries);
    const at = this.instant();
    const revision = this.readOf(documentId).summary.version;
    const index = entries.findIndex((entry) => entry.stroke === stroke && entry.kind === name && entry.target === target);
    const known = index < 0 ? undefined : entries[index];
    const id = known?.id ?? `stroke-${String(this.counter++)}`;
    const cells = this.strokeCells.get(id) ?? new Map<string, [number, number, number, number]>();
    this.strokeCells.set(id, cells);
    for (const [x, y, old, value] of written) {
      const key = `${String(x)},${String(y)}`;
      const seen = cells.get(key);
      cells.set(key, [x, y, seen === undefined ? old : seen[2], value]);
    }
    if (known === undefined) {
      entries.push({ id, stroke, kind: name, target, count, box: shaped(box), revision, startedAt: at, at, user: { username: by.username, displayName: by.displayName } });
      return;
    }
    entries[index] = {
      ...known,
      count: known.count + count,
      box: shaped({
        minX: Math.min(known.box.x, box.minX),
        minY: Math.min(known.box.y, box.minY),
        maxX: Math.max(known.box.x + known.box.width - 1, box.maxX),
        maxY: Math.max(known.box.y + known.box.height - 1, box.maxY),
      }),
      revision,
      at,
    };
  }

  /**
   * Reads a page of a document's stroke journal, newest first by the time a stroke started.
   *
   * @param documentId - the document
   * @param query - the page
   * @returns the strokes
   */
  async readStrokes(documentId: string, query: StrokeQuery): Promise<readonly LiveStroke[]> {
    await this.historyRequest(documentId, undefined);
    const newest = [...(this.strokeJournal.get(documentId) ?? [])].reverse();
    const at = query.before === undefined ? -1 : newest.findIndex((entry) => entry.id === query.before);
    if (query.before !== undefined && at < 0) {
      // As the server answers 422 for a cursor that names no stroke.
      throw Object.assign(new Error(`The document has no stroke ${query.before}`), { status: 422 });
    }
    const from = at + 1;
    return newest.slice(from, from + query.limit);
  }

  /**
   * Reads the cells a grid stroke changed, each as it was before the stroke's first slice and after its last one.
   *
   * @param documentId - the document
   * @param strokeId - the journal entry's id
   * @returns the cells
   * @throws Error with a `status` of 404 for an unknown stroke
   */
  async readStrokeCells(documentId: string, strokeId: string): Promise<StrokeCells> {
    await this.historyRequest(documentId, undefined);
    const entry = (this.strokeJournal.get(documentId) ?? []).find((stroke) => stroke.id === strokeId);
    if (entry === undefined) {
      throw Object.assign(new Error(`The document has no stroke ${strokeId}`), { status: 404 });
    }
    // As the server: the states a stroke's cells are read from are exact for a day less one thinning window.
    if (Date.parse(entry.startedAt) < this.clock.now() - (24 * 60 - 10) * 60_000) {
      throw Object.assign(new Error(`The stroke ${strokeId} is too old to read its cells`), { status: 410 });
    }
    const cells = [...(this.strokeCells.get(strokeId)?.values() ?? [])].filter(([, , old, value]) => old !== value);
    return { id: strokeId, target: entry.target, cells: cells.flat() };
  }

  /**
   * Sets what hears of changes to parts outside the live channel, as the live channel does on the real server.
   *
   * @param listener - called with the document and the keys that changed, or without keys when anything may have
   */
  onPartsChanged(listener: (documentId: string, keys?: readonly string[]) => void): void {
    this.partsListener = listener;
  }

  /**
   * Makes the server refuse saves of a part as the module would refuse invalid content, with a `rejected` 422.
   *
   * @param key - the part key, or `@head` to refuse every save that changes the head
   */
  refusePart(key: string): void {
    this.refusedParts.add(key);
  }

  /**
   * Sets the size at which reads of parts stop and list the rest as omitted, as the server's read budget.
   *
   * @param bytes - the budget in UTF-8 bytes
   */
  setReadBudget(bytes: number): void {
    this.readBudget = bytes;
  }

  /**
   * Passes the gate and the scripted failures of a part request and finds the document.
   *
   * @param documentId - the document
   * @param signal - aborts the request
   * @returns the document and its revisions, or the problem
   */
  private async partRequest(
    documentId: string,
    signal: AbortSignal | undefined,
  ): Promise<{ readonly document: StoredDocument; readonly revisions: PartRevisions } | ProblemResult> {
    await this.pass("parts");
    if (signal?.aborted === true) {
      return problemOf("network", { problem: "network", message: "The request was aborted." });
    }
    const failure = this.takeFailure("parts");
    if (failure !== null) {
      return failure;
    }
    const document = this.documents.get(documentId);
    if (document === undefined) {
      return problemOf("gone", { problem: "gone" });
    }
    if (document.revisions === null) {
      return problemOf("rejected", { problem: "rejected", message: `The document ${documentId} is not stored in parts.` });
    }
    return { document, revisions: document.revisions };
  }

  /**
   * Returns a stored document that is stored in parts.
   *
   * @param documentId - the document
   * @returns the document
   * @throws Error if it does not exist or is not stored in parts
   */
  private requireParted(documentId: string): StoredDocument {
    const stored = this.require(documentId);
    if (stored.revisions === null) {
      throw new Error(`The fake document ${documentId} is not stored in parts; add it with parted: true.`);
    }
    return stored;
  }

  /**
   * Gives every part and the head that a stored change changed the document's new version as revision.
   *
   * @param stored - the document after the change
   * @param before - its content before the change
   */
  private revise(stored: StoredDocument, before: unknown): void {
    const revisions = stored.revisions;
    if (revisions === null) {
      return;
    }
    const earlier = wholeParts(before);
    const later = wholeParts(stored.content);
    const version = stored.summary.version;
    if (JSON.stringify(earlier.head) !== JSON.stringify(later.head)) {
      revisions.head = version;
    }
    for (const key of new Set([...Object.keys(earlier.parts), ...Object.keys(later.parts)])) {
      if (!Object.hasOwn(later.parts, key)) {
        revisions.parts.delete(key);
      } else if (!Object.hasOwn(earlier.parts, key) || JSON.stringify(earlier.parts[key]) !== JSON.stringify(later.parts[key])) {
        revisions.parts.set(key, version);
      }
    }
    revisions.states.push({ at: this.clock.now(), content: structuredClone(stored.content) });
  }

  /**
   * Records a stored change: raises the version and stamps time and person.
   *
   * @param stored - the document
   * @param by - who changed it
   * @param saveId - the id of the save that makes the change; every other change leaves the version without one
   */
  private touch(stored: StoredDocument, by: UserReferenceView | null, saveId?: string): void {
    const summary: { -readonly [Key in keyof DocumentSummaryView]: DocumentSummaryView[Key] } = { ...stored.summary, version: stored.summary.version + 1, updatedAt: this.instant(), updatedBy: by };
    delete summary.saveId;
    stored.summary = saveId === undefined ? summary : { ...summary, saveId };
    this.changed();
  }

  /**
   * Returns a document as a read, with a fresh copy of its content.
   *
   * @param documentId - the document
   * @returns the read
   */
  private readOf(documentId: string): DocumentRead {
    const stored = this.require(documentId);
    return { summary: { ...stored.summary, progress: [...stored.summary.progress] }, content: structuredClone(stored.content) };
  }

  /**
   * Returns the clock's instant as ISO 8601.
   *
   * @returns the instant
   */
  private instant(): string {
    return new Date(this.clock.now()).toISOString();
  }
}

/**
 * Builds a problem result from a script.
 *
 * @param problem - the kind
 * @param script - the scripted status and message
 * @returns the result
 */
function problemOf(problem: ProblemKind, script: ScriptedProblem): ProblemResult {
  return {
    kind: "problem",
    problem,
    status: script.status ?? PROBLEM_STATUS[problem],
    message: script.message ?? `The fake server answered ${problem}.`,
    ...(script.retryAfterMs === undefined ? {} : { retryAfterMs: script.retryAfterMs }),
  };
}

/**
 * What a host shares with its peers.
 */
interface SharedWorld {
  /** The clock. */
  readonly clock: ManualClock;
  /** The server. */
  readonly server: MemoryServer;
  /** The storage, or `null`. */
  readonly storage: Storage | null;
  /** The tab channels. */
  readonly bus: ChannelBus;
  /** The Web Locks, or `null`. */
  readonly locks: MemoryLocks | null;
  /** The live server. */
  readonly live: MemoryLive;
  /** What modules keep for each tab alone. */
  readonly tabs: Set<Storage>;
  /** How often each person signed out. */
  readonly signOuts: Map<string, number>;
  /** Who is signed in, for a browser whose tabs share one session; `undefined` while every host has its own. */
  session: string | null | undefined;
}

/**
 * The fake host and its bridge.
 */
class MemoryHost implements FakeHost {
  /** What the host shares with its peers. */
  readonly world: SharedWorld;
  /** The bridge that records into this host. */
  readonly bridge: HostBridge;
  /** The slot registry of the host's project. */
  readonly slots: SlotRegistry;
  /** Whether the host's person is at the browser. */
  readonly gate: PersonGate;
  /** What modules keep for this tab alone; another page of the same tab takes it over. */
  tabStorage = new MemoryStorage() as unknown as Storage;
  /** This host's connection to the live server. */
  readonly live: HostLive;
  /** The project's files, the host's side. */
  private readonly assetStore: MemoryAssets;
  /** The project's files, the test's side. */
  readonly assets: FakeAssets;
  /** The documents' comments, the host's side. */
  private readonly commentStore: MemoryComments;
  /** The documents' comments, the test's side. */
  readonly comments: FakeComments;
  /** The documents' suggestions, the host's side. */
  private readonly suggestionStore: MemorySuggestions;
  /** The documents' suggestions, the test's side. */
  readonly suggestions: FakeSuggestions;
  /** The effective access, or `null` for the role alone. */
  private access: EffectiveAccessView | null = null;
  /** The modules added, by id, in the order they were first added. */
  private readonly fakeModules = new Map<string, Required<FakeModuleSeed>>();
  /** The user. */
  private readonly user: CurrentUser;
  /** The role in every project. */
  private role: ProjectRole;
  /** The language. */
  private languageValue: UiLanguage;
  /** The theme. */
  private themeValue: ThemeState;
  /** How confirmations are answered. */
  private readonly answer: (request: ConfirmRequest) => boolean;
  /** The toasts shown. */
  private readonly toastLog: Toast[] = [];
  /** The confirmations asked. */
  private readonly confirmLog: ConfirmRequest[] = [];
  /** The summaries reported saved. */
  private readonly savedLog: DocumentSummaryView[] = [];
  /** The permission refreshes. */
  private readonly refreshLog: string[] = [];
  /** The reads of the project's documents the views asked for. */
  private readonly workRefreshLog: string[] = [];
  /** The working language. */
  private workingLanguageValue: WorkingLanguage;
  /** The project work last handed out, with the server revision it was made at. */
  private workSnapshot: { readonly revision: number; readonly work: ProjectWork } | null = null;
  /** How often the session was reported expired. */
  private expired = 0;
  /** The registered catalogs by namespace. */
  private readonly catalogs = new Map<string, CatalogsByLanguage>();
  /** This tab's view of the clock, with its skew and throttling. */
  private readonly tabClock: HostClock;
  /** Decides which messages this tab sends get lost. */
  private readonly loseMessage: (message: unknown) => boolean;
  /**
   * The stored preferences by scope and namespace; a `document` preference is kept under the document id and the
   * namespace, joined by a slash.
   */
  private readonly preferenceStore: Record<PreferenceScope, Map<string, PreferenceValues>> = {
    project: new Map(),
    person: new Map(),
    document: new Map(),
  };
  /** The preference changes, in order. */
  private readonly preferenceLog: FakePreferenceWrite[] = [];
  /** The resume points reported, in order. */
  private readonly resumeLog: FakeResumeReport[] = [];
  /** The documents views asked to open, in order. */
  private readonly openLog: { readonly documentId: string; readonly intent: ViewIntent | null }[] = [];
  /** The pages of the shell views asked to open, in order. */
  private readonly placeLog: ShellPlace[] = [];
  /** What the fake server answers per described point. */
  private readonly extensionAnswers = new Map<string, FakeExtensionAnswer>();
  /** The described points read, in order. */
  private readonly extensionLog: string[] = [];
  /** What the fake server answers per reference kind. */
  private readonly referenceAnswers = new Map<string, FakeReferenceAnswer>();
  /** How the fake server runs actions, by action id. */
  private readonly actionAnswers = new Map<string, FakeActionAnswer>();
  /** The inputs the fake server received, by action id. */
  private readonly actionInputs = new Map<string, unknown[]>();
  /** The reference uses read, in order. */
  private readonly referenceLog: { readonly kind: string; readonly target: string }[] = [];
  /** The intent of the latest opening of each document. */
  private readonly intents = new Map<string, ViewIntent | null>();
  /** The listeners of openings, by document. */
  private readonly intentListeners = new Map<string, Set<() => void>>();
  /** The project's languages as views see them. */
  private languagesValue: ProjectLanguagesState;
  /** The person's activities as views see them. */
  private activitiesValue: PersonActivitiesState;
  /** The shortcuts each document's view reported last. */
  private readonly shortcutsByDocument = new Map<string, readonly ViewShortcutGroup[]>();
  /** How long the server keeps the content history, or `null` when it does not say. */
  private readonly retention: HistoryRetention | null;
  /** The listeners by topic. */
  private readonly listeners = {
    preferences: new Set<() => void>(),
    projectLanguages: new Set<() => void>(),
    personActivities: new Set<() => void>(),
    permissions: new Set<() => void>(),
    workingLanguage: new Set<() => void>(),
    language: new Set<() => void>(),
    theme: new Set<() => void>(),
    activity: new Set<(activity: HostActivity) => void>(),
  };

  /**
   * Creates a host.
   *
   * @param options - the options
   */
  constructor(options: FakeHostOptions) {
    const peer = options.peer === undefined ? null : asMemoryHost(options.peer);
    if (peer !== null) {
      this.world = peer.world;
    } else {
      const clock = new ManualClock(options.now ?? DEFAULT_NOW);
      this.world = {
        clock,
        server: new MemoryServer(clock, options.canonicalize),
        storage:
          typeof options.storage === "object" ? options.storage : options.storage === "none" ? null : (new MemoryStorage() as unknown as Storage),
        bus: new ChannelBus(),
        locks: options.locks === "none" ? null : new MemoryLocks(),
        live: new MemoryLive(),
        tabs: new Set(),
        signOuts: new Map(),
        session: undefined,
      };
      const server = this.world.server;
      this.world.live.setHandler(
        (documentId, op, late) => server.applyLive(documentId, op.kind, op.data, op.by, late),
        (documentId, data) => server.readLiveObject(documentId, data),
      );
      const live = this.world.live;
      server.onPartsChanged((documentId, keys) => live.stale(documentId, keys));
    }
    const skew = options.clockSkewMs ?? 0;
    const throttle = options.timerThrottleMs ?? 0;
    const minimumDelay = typeof throttle === "function" ? throttle : (): number => throttle;
    const shared = this.world.clock;
    this.tabClock =
      skew === 0 && options.timerThrottleMs === undefined
        ? // An object of its own for every tab, as every page has.
          { now: () => shared.now(), schedule: (callback: () => void, delayMs: number) => shared.schedule(callback, delayMs) }
        : {
            now: () => shared.now() + skew,
            schedule: (callback: () => void, delayMs: number) => shared.schedule(callback, Math.max(delayMs, minimumDelay())),
          };
    this.loseMessage = options.loseMessage ?? ((): boolean => false);
    const baseUser: CurrentUser = peer?.user ?? { username: "mira", displayName: "Mira", administrator: false };
    this.user = Object.freeze({ ...baseUser, ...options.user });
    this.role = options.role ?? "EDITOR";
    this.workingLanguageValue = options.workingLanguage ?? peer?.workingLanguageValue ?? null;
    for (const scope of ["project", "person"] as const) {
      for (const [namespace, values] of Object.entries(options.preferences?.[scope] ?? {})) {
        this.preferenceStore[scope].set(namespace, Object.freeze({ ...values }));
      }
    }
    this.languagesValue = Object.freeze({
      status: "ready",
      languages: freezeLanguages(options.projectLanguages ?? { source: null, languages: [] }),
    });
    this.activitiesValue = activitiesState(options.personActivities ?? null);
    this.languageValue = options.language ?? "en";
    const retention = options.historyRetention === undefined ? DEFAULT_RETENTION : options.historyRetention;
    this.retention = retention === null ? null : Object.freeze({ days: retention.days, maxPerPath: retention.maxPerPath });
    this.themeValue = Object.freeze({ scheme: "light", reducedMotion: false, reducedTransparency: false, ...options.theme });
    const confirm = options.confirm ?? true;
    this.answer = typeof confirm === "function" ? confirm : () => confirm;
    this.live = new HostLive(this.world.live, () =>
      Object.freeze({ id: `user-${this.user.username}`, username: this.user.username, displayName: this.user.displayName }));
    this.assetStore = new MemoryAssets(options.assets ?? [], options.pickAsset ?? null, () => this.role !== "VIEWER" && this.role !== "COMMENTER");
    this.assets = this.assetStore.controls();
    this.commentStore = new MemoryComments(
      () => ({ username: this.user.username, displayName: this.user.displayName }),
      () => this.role !== "VIEWER",
      () => this.role === "ADMIN" || this.role === "OWNER",
    );
    this.comments = this.commentStore.controls();
    this.suggestionStore = new MemorySuggestions(() => `user-${this.user.username}`);
    this.suggestions = this.suggestionStore.controls();
    for (const [pointId, answer] of Object.entries(options.extensions ?? {})) {
      this.setExtensions(pointId, answer);
    }
    if (options.layerUses !== undefined) {
      this.setLayerUses(options.layerUses);
    }
    for (const [kind, answer] of Object.entries(options.references ?? {})) {
      this.setReferences(kind, answer);
    }
    const { storage, signOuts } = this.world;
    this.gate = createPersonGate({
      clock: this.tabClock,
      lastSignOut: (username) => String(signOuts.get(username) ?? 0),
      storage: (username, module, open, wanted) =>
        (storage === null ? null : openPersonalStorage(wanted?.lifetime === "tab" ? this.tabStorage : storage, username, module, open, wanted)),
    });
    this.gate.name(this.user.username);
    this.world.tabs.add(this.tabStorage);
    this.bridge = this.createBridge();
    this.slots = createSlotRegistry({ shellSlots: SHELL_SLOTS, now: () => this.tabClock.now() });
    for (const module of options.modules ?? []) {
      this.addModule(module);
    }
  }

  /**
   * Plays the end of the person's session.
   *
   * @returns the controls
   */
  get person(): FakePerson {
    const { gate } = this;
    const { username } = this.user;
    const areas = (): (Storage | null)[] => [this.world.storage, ...this.world.tabs];
    return {
      username,
      presence: () => gate.presence(),
      leave: () => gate.leave(),
      comeBack: () => gate.back(),
      waiting: () => areas().reduce((count, area) => count + waitingPersonalKeys(area, username).length, 0),
      signOut: () => {
        this.world.signOuts.set(username, (this.world.signOuts.get(username) ?? 0) + 1);
        gate.end();
        for (const area of areas()) {
          forgetPersonalEntries(area, username, waitingPersonalKeys(area, username));
        }
      },
      close: () => gate.close(),
    };
  }

  /**
   * Returns the contributions the slot registry refused.
   *
   * @returns the refusals
   */
  get refusedContributions(): readonly RefusedContribution[] {
    return this.slots.snapshot().refused;
  }

  /**
   * Returns the failures reported against contributions.
   *
   * @returns the failures
   */
  get contributionFailures(): readonly ContributionFailure[] {
    return this.slots.snapshot().failures;
  }

  /**
   * Returns the contributions switched off for the session.
   *
   * @returns their keys and slots
   */
  get switchedOffContributions(): readonly string[] {
    return this.slots.snapshot().switchedOff;
  }

  /**
   * Installs and enables a module, or replaces the module of the same id, and registers its strings.
   *
   * @param module - the definition or seed
   */
  addModule(module: FakeModule): void {
    const seed: FakeModuleSeed = "definition" in module ? module : { definition: module };
    const definition = seed.definition;
    this.fakeModules.set(definition.id, {
      definition,
      version: seed.version ?? "1.0.0",
      displayName: seed.displayName ?? definition.id,
      enabled: seed.enabled ?? true,
      state: seed.state ?? "loaded",
    });
    if (definition.messages !== undefined) {
      this.bridge.registerMessages(definition.messages.namespace ?? definition.id, definition.messages.catalogs);
    }
    this.syncSlots();
  }

  /**
   * Turns a module on or off in the project.
   *
   * @param moduleId - the module id
   * @param enabled - whether it is enabled
   */
  setModuleEnabled(moduleId: string, enabled: boolean): void {
    const module = this.fakeModule(moduleId, "setModuleEnabled");
    this.fakeModules.set(moduleId, { ...module, enabled });
    this.syncSlots();
  }

  /**
   * Changes where a module's UI stands.
   *
   * @param moduleId - the module id
   * @param state - the new state
   */
  setModuleState(moduleId: string, state: FakeModuleState): void {
    const module = this.fakeModule(moduleId, "setModuleState");
    this.fakeModules.set(moduleId, { ...module, state });
    this.syncSlots();
  }

  /**
   * Tells whether a module of that id was added.
   *
   * @param moduleId - the module id
   * @returns `true` when it was
   */
  hasModule(moduleId: string): boolean {
    return this.fakeModules.has(moduleId);
  }

  /**
   * Returns an added module.
   *
   * @param moduleId - the module id
   * @param method - the calling method, for the error message
   * @returns the module
   * @throws Error if no module of that id was added
   */
  private fakeModule(moduleId: string, method: string): Required<FakeModuleSeed> {
    const module = this.fakeModules.get(moduleId);
    if (module === undefined) {
      throw new Error(`${method}: no module "${moduleId}" was added to the fake host; add it with addModule or the modules option.`);
    }
    return module;
  }

  /**
   * Feeds the enabled modules to the slot registry.
   */
  private syncSlots(): void {
    const modules: RegistryModule[] = [];
    for (const module of this.fakeModules.values()) {
      if (!module.enabled) {
        continue;
      }
      modules.push({
        id: module.definition.id,
        version: module.version,
        displayName: module.displayName,
        state: module.state,
        ...(module.state === "loaded" ? { definition: module.definition } : {}),
        ...(module.state === "failed" ? { error: new Error(`The UI of ${module.definition.id} failed to load.`) } : {}),
      });
    }
    this.slots.update(FAKE_PROJECT_ID, modules);
  }

  /**
   * Returns the clock.
   *
   * @returns the clock
   */
  get clock(): FakeClock {
    return this.world.clock;
  }

  /**
   * Returns the server.
   *
   * @returns the server
   */
  get server(): FakeServer {
    return this.world.server;
  }

  /**
   * Returns the toasts shown.
   *
   * @returns the toasts shown
   */
  get toasts(): readonly Toast[] {
    return [...this.toastLog];
  }

  /**
   * Returns the confirmations asked.
   *
   * @returns the confirmations asked
   */
  get confirmations(): readonly ConfirmRequest[] {
    return [...this.confirmLog];
  }

  /**
   * Returns the backup storage.
   *
   * @returns the backup storage
   */
  get storage(): Storage | null {
    return this.world.storage;
  }

  /**
   * Returns how often the session was reported expired.
   *
   * @returns how often the session was reported expired
   */
  get sessionExpiredCount(): number {
    return this.expired;
  }

  /**
   * Returns the summaries reported saved.
   *
   * @returns the summaries reported saved
   */
  get savedSummaries(): readonly DocumentSummaryView[] {
    return [...this.savedLog];
  }

  /**
   * Returns the projects of the permission refreshes.
   *
   * @returns the projects of the permission refreshes
   */
  get permissionRefreshes(): readonly string[] {
    return [...this.refreshLog];
  }

  /**
   * Returns the reads of the project's documents the views asked for.
   *
   * @returns the projects, in order
   */
  get projectWorkRefreshes(): readonly string[] {
    return [...this.workRefreshLog];
  }

  /**
   * Returns the working language.
   *
   * @returns the BCP 47 tag, or `null`
   */
  get workingLanguage(): WorkingLanguage {
    return this.workingLanguageValue;
  }

  /**
   * Changes the working language.
   *
   * @param language - the BCP 47 tag, or `null`
   */
  setWorkingLanguage(language: WorkingLanguage): void {
    if (Object.is(language, this.workingLanguageValue)) {
      return;
    }
    this.workingLanguageValue = language;
    notify(this.listeners.workingLanguage);
  }

  /**
   * Returns every preference change, in order.
   *
   * @returns the changes
   */
  get preferenceWrites(): readonly FakePreferenceWrite[] {
    return [...this.preferenceLog];
  }

  /**
   * Returns every resume point reported, in order.
   *
   * @returns the reports
   */
  get resumePoints(): readonly FakeResumeReport[] {
    return [...this.resumeLog];
  }

  /**
   * Returns every document views asked to open, in order.
   *
   * @returns the openings
   */
  get openedDocuments(): readonly { readonly documentId: string; readonly intent: ViewIntent | null }[] {
    return [...this.openLog];
  }

  /**
   * Returns every page of the shell views asked to open, in order.
   *
   * @returns the pages
   */
  get openedPlaces(): readonly ShellPlace[] {
    return [...this.placeLog];
  }

  /**
   * Returns every described point views read, in order.
   *
   * @returns the point ids
   */
  get extensionReads(): readonly string[] {
    return [...this.extensionLog];
  }

  /**
   * Returns every reference target views asked about, in order.
   *
   * @returns the kinds and targets
   */
  get referenceReads(): readonly { readonly kind: string; readonly target: string }[] {
    return [...this.referenceLog];
  }

  /**
   * Changes what the fake server answers for a described point.
   *
   * @param pointId - the point id
   * @param answer - the contributions, `"failing"`, or `null` for an unknown point
   */
  setExtensions(pointId: string, answer: FakeExtensionAnswer | null): void {
    if (answer === null) {
      this.extensionAnswers.delete(pointId);
    } else {
      this.extensionAnswers.set(pointId, answer === "failing" ? answer : Object.freeze(answer.map((item) => Object.freeze({ ...item }))));
    }
  }

  /**
   * Changes what the fake server answers for a reference kind.
   *
   * @param kind - the reference kind
   * @param answer - the uses by target, `"failing"`, or `null` for an unknown kind
   */
  setReferences(kind: string, answer: FakeReferenceAnswer | null): void {
    if (answer === null) {
      this.referenceAnswers.delete(kind);
    } else {
      this.referenceAnswers.set(kind, answer === "failing" ? answer : Object.freeze({ ...answer }));
    }
  }

  /**
   * Changes which documents use the objects of layers.
   *
   * @param answer - the uses by layer id, or `"failing"`
   */
  setLayerUses(answer: FakeReferenceAnswer): void {
    this.world.server.layerUses = answer === "failing" ? answer : Object.freeze({ ...answer });
  }

  /**
   * Changes how the fake server runs an action.
   *
   * @param actionId - the action's id
   * @param answer - how the server runs it, or `null` for an action no module offers
   */
  setAction(actionId: string, answer: FakeActionAnswer | null): void {
    if (answer === null) {
      this.actionAnswers.delete(actionId);
    } else {
      this.actionAnswers.set(actionId, answer);
    }
  }

  /**
   * Returns the inputs the fake server received for an action.
   *
   * @param actionId - the action's id
   * @returns the inputs, oldest first
   */
  actionRuns(actionId: string): readonly unknown[] {
    return [...(this.actionInputs.get(actionId) ?? [])];
  }

  /**
   * Runs an action as the fake server would, with input and output crossing the wire as JSON.
   *
   * @param actionId - the action's id
   * @param input - the input
   * @returns the output
   * @throws Error, as a rejected promise, for an action no module offers or one whose answer throws
   */
  private async runAction(actionId: string, input: unknown): Promise<unknown> {
    if (this.gate.presence() !== "here") {
      throw Object.assign(new Error("Signed out."), { status: 401 });
    }
    const sent: unknown = JSON.parse(JSON.stringify(input ?? null));
    const inputs = this.actionInputs.get(actionId) ?? [];
    inputs.push(sent);
    this.actionInputs.set(actionId, inputs);
    await Promise.resolve();
    if (this.world.session !== undefined && this.world.session !== this.user.username) {
      // The server refuses a request that names somebody else than its session, and the host learns that its person left.
      this.gate.leave();
      throw Object.assign(new Error("The session belongs to somebody else."), { status: 401, type: OTHER_PERSON_TYPE });
    }
    const answer = this.actionAnswers.get(actionId);
    if (answer === undefined) {
      throw new Error(`The project's modules offer no action ${actionId}.`);
    }
    const output = await answer(sent);
    return JSON.parse(JSON.stringify(output ?? null));
  }

  /**
   * Answers a read of described contributions as the server would.
   *
   * @param pointId - the point id
   * @returns the contributions ordered by contributor id, or `null` for an unknown point
   * @throws Error, as a rejected promise, for a failing point
   */
  private async readExtensions(pointId: string): Promise<readonly DescribedContribution[] | null> {
    this.extensionLog.push(pointId);
    await Promise.resolve();
    const answer = this.extensionAnswers.get(pointId);
    if (answer === undefined) {
      return null;
    }
    if (answer === "failing") {
      throw new Error(`The fake server fails to read the point ${pointId}`);
    }
    return [...answer].sort((left, right) => (left.contributor < right.contributor ? -1 : left.contributor > right.contributor ? 1 : 0));
  }

  /**
   * Answers a read of the uses of layers as the server would.
   *
   * @param layers - the layer ids
   * @returns the uses of the layers together
   * @throws Error, as a rejected promise, if the options make the reads fail
   */
  private async readLayerUses(layers: readonly string[]): Promise<ReferenceUsesAnswer> {
    await Promise.resolve();
    const answers = this.world.server.layerUses;
    if (answers === "failing") {
      throw new Error("The fake server fails to read the uses of layers");
    }
    const found = layers.flatMap((layer) => answers[layer] ?? []);
    return {
      inUse: found.some((answer) => answer.inUse),
      documents: [...new Map(found.flatMap((answer) => answer.documents).map((document) => [document.id, document])).values()],
      inTrash: found.some((answer) => answer.inTrash),
    };
  }

  /**
   * Answers a read of reference uses as the server would.
   *
   * @param kind - the reference kind
   * @param target - the target
   * @returns the uses, or `null` for an unknown kind
   * @throws Error, as a rejected promise, for a failing kind
   */
  private async readReferenceUses(kind: string, target: string): Promise<ReferenceUsesAnswer | null> {
    this.referenceLog.push({ kind, target });
    await Promise.resolve();
    const answer = this.referenceAnswers.get(kind);
    if (answer === undefined) {
      return null;
    }
    if (answer === "failing") {
      throw new Error(`The fake server fails to read the uses of ${kind}`);
    }
    return answer[target] ?? { inUse: false, documents: [], inTrash: false };
  }

  /**
   * Returns the stored preferences of one namespace.
   *
   * @param scope - `project`, `person` or `document`
   * @param namespace - the namespace
   * @param documentId - the document, for the `document` scope
   * @returns the values; empty when none are stored
   * @throws Error if the scope is `document` and no document is given
   */
  preferences(scope: PreferenceScope, namespace: string, documentId?: string): PreferenceValues {
    return this.preferenceStore[scope].get(preferenceKey(scope, namespace, documentId)) ?? NO_PREFERENCES;
  }

  /**
   * Replaces the stored preferences of one namespace and notifies their listeners.
   *
   * @param scope - `project`, `person` or `document`
   * @param namespace - the namespace
   * @param values - the new values
   * @param documentId - the document, for the `document` scope
   * @throws Error if the scope is `document` and no document is given
   */
  setPreferences(scope: PreferenceScope, namespace: string, values: PreferenceValues, documentId?: string): void {
    this.preferenceStore[scope].set(preferenceKey(scope, namespace, documentId), Object.freeze({ ...values }));
    notify(this.listeners.preferences);
  }

  /**
   * Opens a document as the shell would and tells the views of it.
   *
   * @param documentId - the document
   * @param intent - what to open it on, or `null`
   */
  openDocument(documentId: string, intent: ViewIntent | null): void {
    this.intents.set(documentId, intent === null ? null : Object.freeze({ ...intent }));
    const listeners = this.intentListeners.get(documentId);
    if (listeners !== undefined) {
      notify(listeners);
    }
  }

  /**
   * Changes the project's languages and notifies their listeners.
   *
   * @param languages - the new languages
   */
  setProjectLanguages(languages: ProjectLanguages): void {
    this.languagesValue = Object.freeze({ status: "ready", languages: freezeLanguages(languages) });
    notify(this.listeners.projectLanguages);
  }

  /**
   * Returns the shortcuts a view of a document reported last.
   *
   * @param documentId - the document
   * @returns the groups, or `null` when no view reports any
   */
  shortcutsOf(documentId: string): readonly ViewShortcutGroup[] | null {
    return this.shortcutsByDocument.get(documentId) ?? null;
  }

  /**
   * Changes the person's activities and notifies their listeners.
   *
   * @param activities - the new activities, or `null` for no choice
   */
  setPersonActivities(activities: readonly string[] | null): void {
    this.activitiesValue = activitiesState(activities);
    notify(this.listeners.personActivities);
  }

  /**
   * Returns the project's work as the server's documents stand; the same object until the server changes.
   *
   * @returns the work
   */
  private currentWork(): ProjectWork {
    const revision = this.world.server.revision;
    if (this.workSnapshot === null || this.workSnapshot.revision !== revision) {
      this.workSnapshot = { revision, work: Object.freeze({ status: "ready", documents: this.world.server.list() }) };
    }
    return this.workSnapshot.work;
  }

  /**
   * Changes the role.
   *
   * @param role - the role
   */
  setRole(role: ProjectRole): void {
    this.role = role;
    notify(this.listeners.permissions);
  }

  /**
   * Changes the effective access.
   *
   * @param access - the access, or `null` for the role alone
   */
  setEffectiveAccess(access: EffectiveAccessView | null): void {
    this.access = access;
    notify(this.listeners.permissions);
  }

  /**
   * Changes the language.
   *
   * @param language - the language
   */
  setLanguage(language: UiLanguage): void {
    this.languageValue = language;
    notify(this.listeners.language);
  }

  /**
   * Changes the theme.
   *
   * @param theme - the parts to change
   */
  setTheme(theme: Partial<ThemeState>): void {
    this.themeValue = Object.freeze({ ...this.themeValue, ...theme });
    notify(this.listeners.theme);
  }

  /**
   * Reports an activity.
   *
   * @param activity - the activity
   */
  emitActivity(activity: HostActivity): void {
    for (const listener of [...this.listeners.activity]) {
      listener(activity);
    }
  }

  /**
   * Builds the bridge.
   *
   * @returns the bridge
   */
  private createBridge(): HostBridge {
    const subscribeTo =
      (set: Set<() => void>) =>
      (listener: () => void): (() => void) => {
        const entry = (): void => listener();
        set.add(entry);
        return () => {
          set.delete(entry);
        };
      };
    const server = this.world.server;
    const by = (): UserReferenceView => ({ username: this.user.username, displayName: this.user.displayName });
    const liveHost = this.live.asHost();
    return {
      sdkVersion: SDK_VERSION,
      clock: this.gate.clock,
      currentUser: () => this.user,
      person: () => this.gate.person(),
      permissions: (): Permissions => ({ role: this.role, canEdit: this.role !== "VIEWER" && this.role !== "COMMENTER", canComment: this.role !== "VIEWER" }),
      subscribePermissions: (_projectId: string, listener: () => void) => subscribeTo(this.listeners.permissions)(listener),
      refreshPermissions: (projectId: string) => {
        this.refreshLog.push(projectId);
      },
      workingLanguage: () => this.workingLanguageValue,
      subscribeWorkingLanguage: (_projectId: string, listener: () => void) => subscribeTo(this.listeners.workingLanguage)(listener),
      setWorkingLanguage: (_projectId: string, language: WorkingLanguage) => {
        this.setWorkingLanguage(language);
      },
      preferences: (projectId: string | null, namespace: string) => {
        const document = readDocumentPreferenceScope(projectId);
        return document === null
          ? this.preferences(projectId === null ? "person" : "project", namespace)
          : this.preferences("document", namespace, document.documentId);
      },
      subscribePreferences: (_projectId: string | null, listener: () => void) =>
        subscribeTo(this.listeners.preferences)(listener),
      setPreference: (projectId: string | null, namespace: string, key: string, value: unknown, module: string | null) => {
        const documentId = readDocumentPreferenceScope(projectId)?.documentId;
        const scope: PreferenceScope = documentId !== undefined ? "document" : projectId === null ? "person" : "project";
        this.preferenceLog.push({ scope, namespace, key, value, module, ...(documentId === undefined ? {} : { documentId }) });
        const kept = Object.entries(this.preferences(scope, namespace, documentId)).filter(([own]) => own !== key);
        this.setPreferences(scope, namespace, Object.fromEntries(value === undefined ? kept : [...kept, [key, value]]), documentId);
      },
      viewIntent: (documentId: string) => this.intents.get(documentId) ?? null,
      subscribeViewIntent: (documentId: string, listener: () => void) => {
        let listeners = this.intentListeners.get(documentId);
        if (listeners === undefined) {
          listeners = new Set();
          this.intentListeners.set(documentId, listeners);
        }
        return subscribeTo(listeners)(listener);
      },
      openDocument: (documentId: string, intent: ViewIntent | null) => {
        this.openLog.push({ documentId, intent });
        this.openDocument(documentId, intent);
      },
      openPlace: (place: ShellPlace) => {
        this.placeLog.push(place);
      },
      reportResumePoint: (_projectId: string, documentId: string, module: string, point: ResumePoint | null) => {
        this.resumeLog.push({ documentId, module, point });
      },
      reportShortcuts: (documentId: string, _module: string, groups: readonly ViewShortcutGroup[] | null) => {
        if (groups === null) {
          this.shortcutsByDocument.delete(documentId);
        } else {
          this.shortcutsByDocument.set(documentId, groups);
        }
      },
      personActivities: () => this.activitiesValue,
      subscribePersonActivities: (_projectId: string, listener: () => void) =>
        subscribeTo(this.listeners.personActivities)(listener),
      projectLanguages: () => this.languagesValue,
      subscribeProjectLanguages: (_projectId: string, listener: () => void) =>
        subscribeTo(this.listeners.projectLanguages)(listener),
      projectWork: () => this.currentWork(),
      subscribeProjectWork: (_projectId: string, listener: () => void) => server.onChange(listener),
      refreshProjectWork: (projectId: string) => {
        this.workRefreshLog.push(projectId);
      },
      language: () => this.languageValue,
      subscribeLanguage: subscribeTo(this.listeners.language),
      theme: () => this.themeValue,
      subscribeTheme: subscribeTo(this.listeners.theme),
      subscribeActivity: (listener: (activity: HostActivity) => void) => {
        const entry = (activity: HostActivity): void => listener(activity);
        this.listeners.activity.add(entry);
        return () => {
          this.listeners.activity.delete(entry);
        };
      },
      toast: (toast: Toast) => {
        this.toastLog.push(toast);
      },
      confirm: (request: ConfirmRequest) => {
        this.confirmLog.push(request);
        return Promise.resolve(this.answer(request));
      },
      registerMessages: (namespace: string, catalogs: CatalogsByLanguage) => {
        this.catalogs.set(namespace, catalogs);
      },
      translate: (namespace: string, key: string, values?: MessageValues, language?: UiLanguage) =>
        translate(this.catalogs.get(namespace), key, values, language ?? this.languageValue),
      hasMessages: (namespace: string) => this.catalogs.has(namespace),
      readDocument: (_projectId: string, documentId: string, ifNoneMatch: number | null, signal?: AbortSignal) =>
        server.read(documentId, ifNoneMatch, signal),
      saveContent: (_projectId: string, documentId: string, content: unknown, version: number, dataVersion: number, kind?: ContentChangeKind, saveId?: string) =>
        server.save(documentId, content, version, dataVersion, by(), kind, saveId),
      readHistory: (_projectId: string, documentId: string, query: HistoryQuery, signal?: AbortSignal) =>
        server.readHistory(documentId, query, signal),
      readLastChanges: (_projectId: string, documentId: string, prefix: string, signal?: AbortSignal) =>
        server.readLastChanges(documentId, prefix, signal),
      readHistoryRetention: () => Promise.resolve(this.retention),
      readStrokes: (_projectId: string, documentId: string, query: StrokeQuery) => server.readStrokes(documentId, query),
      readStrokeCells: (_projectId: string, documentId: string, strokeId: string) => server.readStrokeCells(documentId, strokeId),
      migrateContent: (_projectId: string, documentId: string, content: unknown, dataVersion: number) =>
        server.migrateContent(documentId, content, dataVersion),
      readPartIndex: (_projectId: string, documentId: string, page?: PartIndexPage, signal?: AbortSignal) =>
        server.readPartIndex(documentId, page, signal),
      readParts: (_projectId: string, documentId: string, request: PartsReadRequest, signal?: AbortSignal) =>
        server.readParts(documentId, request, signal),
      savePartChanges: (_projectId: string, documentId: string, changes: PartChanges, kind?: ContentChangeKind) =>
        server.saveParts(documentId, changes, by(), kind),
      restoreParts: (_projectId: string, documentId: string, request: PartsRestoreRequest) =>
        server.restoreParts(documentId, request, by()),
      searchObjects: (_projectId: string, documentId: string, request: ObjectSearchRequest, signal?: AbortSignal) =>
        server.searchObjects(documentId, request, signal),
      documentSaved: (summary: DocumentSummaryView) => {
        this.savedLog.push(summary);
      },
      sessionExpired: () => {
        this.expired++;
      },
      storage: () => this.world.storage,
      channel: (name: string) => this.world.bus.open(name, this.loseMessage),
      locks: () => this.world.locks,
      live: () => liveHost,
      assets: () => this.assetStore,
      comments: () => this.commentStore,
      suggestions: () => this.suggestionStore,
      effectiveAccess: () => this.access,
      readExtensions: (_projectId: string, pointId: string) => this.readExtensions(pointId),
      readReferenceUses: (_projectId: string, kind: string, target: string) => this.readReferenceUses(kind, target),
      readLayerUses: (_projectId: string, _documentId: string, _kind: string, layers: readonly string[]) => this.readLayerUses(layers),
      runAction: (_projectId: string, actionId: string, _version: number, input: unknown) =>
        this.runAction(actionId, input),
    };
  }
}

/**
 * Calls every listener of a set.
 *
 * @param listeners - the listeners
 */
function notify(listeners: ReadonlySet<() => void>): void {
  for (const listener of [...listeners]) {
    listener();
  }
}

/**
 * Translates a key as the shell does: the language's catalog, then English, `{{name}}` placeholders and plural forms
 * by `Intl.PluralRules` with i18next's suffixes.
 *
 * @param catalogs - the namespace's catalogs, or `undefined`
 * @param key - the key, levels joined with dots
 * @param values - the placeholders
 * @param language - the language
 * @returns the text, or the key when no catalog has it
 */
function translate(catalogs: CatalogsByLanguage | undefined, key: string, values: MessageValues | undefined, language: string): string {
  if (catalogs === undefined) {
    return key;
  }
  for (const candidate of [language, "en"]) {
    const catalog = catalogs[candidate];
    if (catalog === undefined) {
      continue;
    }
    const count = values?.["count"];
    const keys = typeof count === "number" ? [`${key}_${new Intl.PluralRules(candidate).select(count)}`, `${key}_other`, key] : [key];
    for (const name of keys) {
      const text = lookup(catalog, name);
      if (text !== null) {
        return text.replace(/\{\{\s*(\w+)\s*\}\}/g, (match: string, name: string) => {
          const value = values?.[name];
          return value === undefined ? match : String(value);
        });
      }
    }
  }
  return key;
}

/**
 * Finds a text in a catalog by its dotted key.
 *
 * @param catalog - the catalog
 * @param key - the key
 * @returns the text, or `null`
 */
function lookup(catalog: Catalog, key: string): string | null {
  let current: string | Catalog | undefined = catalog;
  for (const part of key.split(".")) {
    if (typeof current !== "object") {
      return null;
    }
    current = current[part];
  }
  return typeof current === "string" ? current : null;
}

/**
 * Returns the implementation behind a fake host.
 *
 * @param host - the host
 * @returns the implementation
 * @throws Error if the host was not made by {@link createFakeHost}
 */
function asMemoryHost(host: FakeHost): MemoryHost {
  if (!(host instanceof MemoryHost)) {
    throw new Error("The host was not made by createFakeHost.");
  }
  return host;
}

/**
 * Says who is signed in for a host and all its peers, which then share one session as the tabs of a browser do.
 *
 * @param host - one of the hosts
 * @param username - the person, or `null` for nobody
 */
export function shareSession(host: FakeHost, username: string | null): void {
  asMemoryHost(host).world.session = username;
}

/**
 * Gives a host the storage of the tab an earlier page of that tab had.
 *
 * @param host - the new page's host
 * @param earlier - the earlier page's host
 */
export function continueTab(host: FakeHost, earlier: FakeHost): void {
  asMemoryHost(host).tabStorage = asMemoryHost(earlier).tabStorage;
}

/**
 * Creates an in-memory host: a fake clock, a scripted server, an in-memory backup storage, a tab channel and a record
 * of every toast, confirmation, saved summary and permission refresh.
 *
 * @remarks
 * Nothing in it touches the network, the real clock or the browser's storage, so tests built on it are
 * deterministic. It runs under `node --test` as well as in a DOM test runner.
 *
 * The user is `mira` ("Mira"), changes made with `server.edit` are Ada's unless the test names someone else, and
 * every role from `EDITOR` up can edit. `refreshPermissions` only records the project; change the role with
 * `setRole`. Messages between a host and its peers arrive asynchronously, as `BroadcastChannel` delivers them; an
 * `advance` of the clock lets them arrive.
 *
 * `clock.runAll()` cannot finish while a view is mounted, because a mounted view re-reads its document every 30
 * seconds, and while two tabs share a document, whose owner renews its lease every 2 seconds; move the clock with
 * `advance` then.
 *
 * @example
 * ```ts
 * const host = createFakeHost({ language: "de" });
 * host.server.add({ id: "d1", module: "acme.tilemap", type: "map", content });
 * const view = await renderView(mapEditor, { content, host });
 * const secondTab = createFakeHost({ peer: host });
 * ```
 *
 * @param options - the user, role, language, theme, clock start, storage, confirmation answers and peer
 * @returns the host
 * @throws Error if `peer` was not made by this function
 */
export function createFakeHost(options: FakeHostOptions = {}): FakeHost {
  return new MemoryHost(options);
}

/**
 * Returns the bridge behind a fake host, for tests of a host's side: the SDK's own, `renderView`, and the shell's.
 *
 * @remarks
 * A host test hands the bridge to the host's own parts, such as a document store registry of
 * `@parison/module-sdk/host`, and drives the fake host to play the server and other people. A module's tests never
 * need it: they reach the host through `renderView` and the fake host's own members.
 *
 * @param host - a host made by {@link createFakeHost}
 * @returns the bridge that records into the host
 * @throws Error if the host was not made by {@link createFakeHost}
 */
export function fakeHostBridge(host: FakeHost): HostBridge {
  return asMemoryHost(host).bridge;
}

/**
 * The project of the fake host, the one every rendered view and contribution belongs to.
 */
export const FAKE_PROJECT_ID = "project-1";

/**
 * Returns the slot registry behind a fake host, for `renderView` and `renderContribution`.
 *
 * @remarks
 * Internal to the SDK.
 *
 * @param host - a host made by {@link createFakeHost}
 * @returns the registry
 * @throws Error if the host was not made by {@link createFakeHost}
 */
export function fakeHostSlots(host: FakeHost): SlotRegistry {
  return asMemoryHost(host).slots;
}

/**
 * Tells whether a module was added to a fake host.
 *
 * @remarks
 * Internal to the SDK.
 *
 * @param host - a host made by {@link createFakeHost}
 * @param moduleId - the module id
 * @returns `true` when it was
 * @throws Error if the host was not made by {@link createFakeHost}
 */
export function fakeHostHasModule(host: FakeHost, moduleId: string): boolean {
  return asMemoryHost(host).hasModule(moduleId);
}

/**
 * Lets `renderView` run the clock's steps inside React's `act`.
 *
 * @remarks
 * Internal to the SDK.
 *
 * @param host - a host made by {@link createFakeHost}
 * @param wrap - runs a step inside `act`, or `null` to run steps as they are
 * @throws Error if the host was not made by {@link createFakeHost}
 */
export function setClockWrapper(host: FakeHost, wrap: ((step: () => Promise<void>) => Promise<void>) | null): void {
  asMemoryHost(host).world.clock.wrap = wrap;
}

/**
 * Moves a host's clock outside React's `act`, for user-event's own pauses, which it already wraps.
 *
 * @remarks
 * Internal to the SDK.
 *
 * @param host - a host made by {@link createFakeHost}
 * @param ms - how far to move
 * @returns a promise that settles when every due timer ran
 * @throws Error if the host was not made by {@link createFakeHost}
 */
export function advanceUnwrapped(host: FakeHost, ms: number): Promise<void> {
  return asMemoryHost(host).world.clock.advanceRaw(ms);
}
