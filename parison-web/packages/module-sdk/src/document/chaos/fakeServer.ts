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
 * An in-memory server of one whole document that several stores share, each through a bridge of its own whose
 * requests and live notifications wait in a {@link ChaosScheduler} for the test to deliver, delay, reorder, fail or
 * drop them.
 *
 * @remarks
 * Test-only. The server behaves as the real one does for a whole document: a save names the version it was made
 * against and is stored only when that is the current one, otherwise it is refused as a version conflict without any
 * content, unless it repeats the newest stored save by its id and {@link ChaosServer.keepsIds} is set; every stored
 * save raises the version by one, also when the content is the same; a read with the current
 * version answers "unchanged"; every stored save is announced to everyone who listens, the saver included.
 *
 * @packageDocumentation
 */

import type { HostBridge } from "../../contracts/host.ts";
import type { DocumentRead, DocumentSummaryView, ProblemKind, ProblemResult, ReadResult, SaveResult, UserReferenceView } from "../../contracts/protocol.ts";
import type { ChaosClock, ChaosScheduler } from "./scheduler.ts";

/** The project of the chaos document. */
export const CHAOS_PROJECT = "project-1";

/**
 * One save the server stored.
 */
export interface StoredSave {
  /** The login name of who saved. */
  readonly by: string;
  /** The version the save made. */
  readonly version: number;
  /** The content before. */
  readonly before: unknown;
  /** The content after. */
  readonly after: unknown;
}

/**
 * Builds the answer of a request the test failed.
 *
 * @param fault - the problem kind
 * @returns the problem
 */
function problem(fault: string): ProblemResult {
  const status: Readonly<Record<string, number>> = { network: 0, server: 500, unauthenticated: 401, forbidden: 403, rejected: 422, "version-conflict": 409, gone: 404 };
  return { kind: "problem", problem: fault as ProblemKind, status: status[fault] ?? 500, message: fault };
}

/**
 * The server of one document.
 *
 * @example
 * ```ts
 * const server = new ChaosServer(scheduler, clock, { id: "d1", module: "chaos.map", type: "tileset", content });
 * const bridge = server.bridgeFor(fakeHostBridge(createFakeHost({ user: { username: "ada" } })));
 * ```
 */
export class ChaosServer {
  /** The document's id. */
  readonly id: string;
  /** Every stored save, in order. */
  readonly saves: StoredSave[] = [];
  /**
   * Whether the server keeps the id of the newest save, returns it with every read and answers a repeat of that save
   * as stored, as the real one does. Without it a store knows its own saves by author and content alone.
   */
  keepsIds = false;
  /** How many saves were refused as outdated. */
  refused = 0;
  /** Called after every stored save, before anyone is told. */
  onSaved: ((save: StoredSave) => void) | null = null;
  /**
   * Tells whether a content is refused, as the module's rules on the server would.
   *
   * @param content - the content
   * @returns the reason, or `null`
   */
  rejects: (content: unknown) => string | null = (content) => {
    void content;
    return null;
  };
  /**
   * Returns the form a content is stored in, as the module's codec on the server would write it.
   *
   * @param content - the content as sent
   * @returns the canonical content
   */
  canonical: (content: unknown) => unknown = (content) => content;

  /** The scheduler every request and notification waits in. */
  private readonly scheduler: ChaosScheduler;
  /** The clock. */
  private readonly clock: ChaosClock;
  /** The document's module. */
  private readonly module: string;
  /** The document's type. */
  private readonly type: string;
  /** The stored content. */
  private stored: unknown;
  /** The stored version. */
  private version = 0;
  /** The id of the newest save, or `null`. */
  private saveId: string | null = null;
  /** Who saved last. */
  private updatedBy: UserReferenceView | null = null;
  /** When the last save was stored. */
  private updatedAt: number;
  /** Who listens for announced saves, with the name the notifications are held under. */
  private listeners: { readonly owner: string; readonly listener: () => void }[] = [];

  /**
   * Creates the server with its document.
   *
   * @param scheduler - holds every request and notification
   * @param clock - the shared clock
   * @param document - the document's id, module, type and first content
   */
  constructor(scheduler: ChaosScheduler, clock: ChaosClock, document: { readonly id: string; readonly module: string; readonly type: string; readonly content: unknown }) {
    this.scheduler = scheduler;
    this.clock = clock;
    this.id = document.id;
    this.module = document.module;
    this.type = document.type;
    this.stored = structuredClone(document.content);
    this.updatedAt = clock.now();
  }

  /**
   * Returns the stored content.
   *
   * @returns the content; do not modify it
   */
  get content(): unknown {
    return this.stored;
  }

  /**
   * Returns the stored version.
   *
   * @returns the number of saves stored
   */
  get current(): number {
    return this.version;
  }

  /**
   * Reads the document as a page load does, without the scheduler.
   *
   * @returns the read, with a copy of the content
   */
  read(): DocumentRead {
    const summary: DocumentSummaryView = {
      id: this.id,
      module: this.module,
      type: this.type,
      name: "Chaos",
      version: this.version,
      dataVersion: 1,
      updatedAt: new Date(this.updatedAt).toISOString(),
      updatedBy: this.updatedBy,
      progress: [],
      work: [],
      ...(this.keepsIds ? { saveId: this.saveId } : {}),
    };
    return { summary, content: structuredClone(this.stored) };
  }

  /**
   * Stores a save when it was made against the current version, and announces it.
   *
   * @param by - who saves
   * @param content - the content
   * @param version - the version the save was made against
   * @param saveId - the save's id
   * @returns the stored document, or the refusal
   */
  save(by: UserReferenceView, content: unknown, version: number, saveId?: string): SaveResult {
    if (this.keepsIds && saveId !== undefined && saveId === this.saveId) {
      return { kind: "saved", read: this.read() };
    }
    if (version !== this.version) {
      this.refused++;
      return problem("version-conflict");
    }
    if (this.rejects(content) !== null) {
      return problem("rejected");
    }
    const before = this.stored;
    this.stored = structuredClone(this.canonical(content));
    this.version++;
    this.saveId = saveId ?? null;
    this.updatedBy = by;
    this.updatedAt = this.clock.now();
    const save: StoredSave = { by: by.username, version: this.version, before, after: this.stored };
    this.saves.push(save);
    this.onSaved?.(save);
    for (const { owner, listener } of [...this.listeners]) {
      void this.scheduler.submit({
        kind: "notify",
        owner,
        process: () => {
          if (this.listeners.some((each) => each.listener === listener)) {
            listener();
          }
        },
        fail: () => undefined,
      });
    }
    return { kind: "saved", read: this.read() };
  }

  /**
   * Makes the bridge of one person: a host's bridge whose clock, reads, saves and live notifications are this
   * server's.
   *
   * @param base - the bridge of the person's own fake host, which keeps their storage, role, toasts and tabs
   * @returns the bridge
   */
  bridgeFor(base: HostBridge): HostBridge {
    const user = base.currentUser();
    const owner = user.username;
    const by: UserReferenceView = { username: user.username, displayName: user.displayName } as UserReferenceView;
    return {
      ...base,
      clock: this.clock,
      readDocument: (_projectId, _documentId, ifNoneMatch): Promise<ReadResult> =>
        this.scheduler.submit<ReadResult>({
          kind: "read",
          owner,
          process: () => (ifNoneMatch === this.version ? { kind: "unchanged" } : { kind: "read", read: this.read() }),
          fail: problem,
        }),
      saveContent: (_projectId, _documentId, content, version, _dataVersion, _kind, saveId): Promise<SaveResult> =>
        this.scheduler.submit<SaveResult>({ kind: "save", owner, process: () => this.save(by, content, version, saveId), fail: problem }),
      live: () =>
        ({
          subscribeChanges: (_projectId: string, _documentId: string, listener: () => void): (() => void) => {
            const entry = { owner, listener };
            this.listeners.push(entry);
            return () => {
              this.listeners = this.listeners.filter((each) => each !== entry);
            };
          },
        }) as never,
    };
  }
}
