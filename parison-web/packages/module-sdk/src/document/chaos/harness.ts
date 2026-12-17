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
 * The chaos harness of the whole-document store: two or three people, each with a real store per browser tab, edit
 * one document on a shared fake server while the test delays, reorders, drops and fails their requests and
 * notifications, reloads their pages, moves the document between a person's tabs and holds their stores; a reference
 * model checks the invariants after every step and when everyone is driven to rest.
 *
 * @remarks
 * Test-only. A run is a list of {@link Op}s, generated from a seed or replayed; replaying the same list gives the
 * same run, which is what shrinking and the named regression tests rest on. An operation that does not apply any more
 * (its conflict is gone, nothing waits in the network) does nothing.
 *
 * @packageDocumentation
 */

import type { DocumentStoreRegistry, HostBridge } from "../../contracts/host.ts";
import type { DocumentBackup } from "../../contracts/protocol.ts";
import type { FakeHost } from "../../contracts/testing.ts";
import { createDocumentStoreRegistry } from "../../host/documents.ts";
import { createFakeHost, fakeHostBridge } from "../../testing/fakeHost.ts";
import { readBackups } from "../store/backup.ts";
import { ownVersionOf } from "../store/store.ts";
import { backupValues, StoreAdapter } from "./adapter.ts";
import { applyEdit, placePrefix, putAt, shapeNumbers, viewOf, type ChaosDocument, type DocumentView, type EditSpec } from "./docs.ts";
import { CHAOS_PROJECT, ChaosServer } from "./fakeServer.ts";
import { Model, type Violation } from "./model.ts";
import { Rng } from "./rng.ts";
import { ChaosClock, ChaosScheduler, settle } from "./scheduler.ts";
import { shrink } from "./shrink.ts";

/** The id of the document every run edits. */
const DOCUMENT = "d1";

/** The people of a run, in order; a run uses the first two or three. */
const PEOPLE = ["ada", "ben", "cyd"] as const;

/**
 * What the test does to a request or a notification that waits: deliver it, let the server process it while the
 * answer stays on its way, drop it, or answer it with a problem.
 */
export type NetAction = "deliver" | "process" | "drop" | "network" | "server" | "unauthenticated" | "forbidden";

/**
 * One step of a run.
 *
 * @remarks
 * `c` is the index of the tab: one per person, in the people's order, and after them the second tab of the first
 * person when the run has one. `pick` chooses among what is there when the step runs (the open conflicts, the waiting
 * deliveries), modulo their number.
 *
 * - `edit`: the person makes an edit; with `restore` it writes back a value as a restore from the content history
 *   does, which is saved at once.
 * - `undo`, `redo`: the person's undo history.
 * - `flush`: save now. `refresh`: re-read now. Neither is waited for.
 * - `decide`: "keep mine" or "take theirs" on an open conflict.
 * - `retype`: the person types a new value into the field at a conflict's place, which changes their held value; it
 *   applies to conflicts about one text or number.
 * - `review`: end a review by taking the server's content, or send again.
 * - `role`: the person loses or regains the right to edit (the store turns read-only and back).
 * - `resume`: the person signed in again after a save was answered "unauthenticated".
 * - `reload`: the page is reloaded: the store is closed with its backup written, optionally after starting a save,
 *   and a new store opens from the server's content. `restore`: restore the newest offered backup. `discard`:
 *   discard it.
 * - `revert`: the person discards every unsaved change of the tab and reloads the server's content.
 * - `claim`: the tab takes the document over from the person's other tab.
 * - `net`: what happens to one waiting request or notification.
 * - `tick`: time passes.
 */
export type Op =
  | { readonly t: "edit"; readonly c: number; readonly edit: EditSpec; readonly restore?: boolean }
  | { readonly t: "undo" | "redo" | "flush" | "refresh" | "resume" | "restore" | "discard" | "revert" | "claim"; readonly c: number }
  | { readonly t: "decide"; readonly c: number; readonly choice: "mine" | "theirs"; readonly pick: number }
  | { readonly t: "retype"; readonly c: number; readonly pick: number; readonly token: number }
  | { readonly t: "review"; readonly c: number; readonly action: "theirs" | "retry" }
  | { readonly t: "role"; readonly c: number; readonly edit: boolean }
  | { readonly t: "reload"; readonly c: number; readonly save: boolean }
  | { readonly t: "net"; readonly action: NetAction; readonly pick: number }
  | { readonly t: "tick"; readonly ms: number };

/**
 * A situation the generator can stay away from, so that a defect already found in it does not hide others.
 *
 * @remarks
 * - `editBeforeRestore`: a person edits while a backup is offered to them and restores it afterwards. With it avoided,
 *   a person who is offered a backup restores it before anything else.
 * - `duplicateKeys`: two people give two entries of a table the same key. With it avoided, every new key is unique.
 * - `repeatedIds`: an element is added under the key another element of its array has.
 * - `keyReuse`: a collision shape is given the number a shape the person knew had before.
 * - `editDuringRevert`: a person edits after asking to discard their changes and before the server's content came.
 *   With it avoided, the read of a revert is answered at once.
 * - `editDuringHandover`: a person goes on working in the tab that is giving the document up to their other tab.
 *   With it avoided, they wait until the other tab has it.
 */
export type Situation = "editBeforeRestore" | "duplicateKeys" | "repeatedIds" | "keyReuse" | "editDuringRevert" | "editDuringHandover";

/**
 * What a run is made of.
 */
export interface RunConfig {
  /** The seed of the generated steps and of the choices made when everyone is driven to rest. */
  readonly seed: number;
  /** The document. */
  readonly document: ChaosDocument;
  /** How many people edit, 2 or 3. */
  readonly clients: 2 | 3;
  /**
   * Whether the first person has the document open in two browser tabs, of which one at a time owns the unsaved
   * changes.
   *
   * @defaultValue false
   */
  readonly twoTabs?: boolean;
  /** How many steps to generate. */
  readonly steps: number;
  /**
   * The situations the generator stays away from.
   *
   * @defaultValue none: everything is generated
   */
  readonly avoid?: readonly Situation[];
  /**
   * Whether people take changes back and leave while a save of theirs has no answer, far more often than otherwise,
   * on a server that keeps save ids as the real one does; at the end I7 is checked.
   *
   * @defaultValue false
   */
  readonly unsettled?: boolean;
  /**
   * Receives a line about every store after every step and every round of driving to rest, to read a failing run.
   *
   * @defaultValue nothing is traced
   */
  readonly trace?: (line: string) => void;
}

/**
 * A failed run.
 */
export interface Failure {
  /** The broken invariant with its place and detail. */
  readonly violation: Violation;
  /** The index of the step after which it showed, or `null` when it showed while everyone was driven to rest. */
  readonly step: number | null;
  /** Names the kind of failure, to tell two failures of one cause from two causes. */
  readonly kind: string;
}

/**
 * How much of what the chaos is after a run saw, to tell a run that held from one in which nothing happened.
 */
export interface RunStats {
  /** The saves the server stored. */
  saves: number;
  /** The saves the server refused as outdated. */
  refused: number;
  /** The conflicts that opened. */
  conflicts: number;
  /** The conflicts a person decided. */
  decisions: number;
  /** The edits refused because a conflict waits at their place. */
  locked: number;
  /** The values typed into the field of a conflict. */
  retyped: number;
  /** The backups restored. */
  restores: number;
  /** The times a store went into review. */
  reviews: number;
  /** The times a person discarded their changes because the server refused them for good. */
  discards: number;
  /** The requests and notifications that were dropped or failed. */
  faults: number;
  /** The times the document moved from one tab of a person to the other. */
  handovers: number;
}

/**
 * The outcome of a run.
 */
export interface RunResult {
  /** The steps that ran. */
  readonly ops: readonly Op[];
  /** What the run saw. */
  readonly stats: RunStats;
  /** The failure, or `null` when every invariant held. */
  readonly failure: Failure | null;
}

/**
 * One browser tab of a person.
 */
interface Client {
  /** The tab's name: the person's, with a mark for a second tab. */
  readonly name: string;
  /** The person's login name. */
  readonly person: string;
  /** The tab's fake host: role and toasts of its own; storage, channel and locks shared with the person's other tab. */
  readonly host: FakeHost;
  /** The bridge to the shared server. */
  readonly bridge: HostBridge;
  /** The registry of the current page. */
  registry: DocumentStoreRegistry;
  /** The current store. */
  adapter: StoreAdapter;
  /** Unmounts the view of the current store. */
  detach: () => void;
  /** The number of offered backups at the last look. */
  offers: number;
  /** The backups the person had at the last look. */
  backups: readonly DocumentView[];
  /** Whether the tab owned the document at the last look. */
  owned: boolean;
  /** The ids of the conflicts open at the last look. */
  open: ReadonlySet<string>;
  /** The places of the conflicts open at the last look. */
  places: readonly string[];
  /** Whether the store was in review at the last look. */
  reviewing: boolean;
  /** How many reverts of the tab still wait for the server's content. */
  reverting: number;
  /** How many times the tab asked for the document and has not got it yet. */
  claiming: number;
  /** The highest number a collision shape of each tile ever had in the tab's sight. */
  readonly shapes: Map<number, number>;
}

/**
 * Writes a value with its object keys in order, so two contents that differ only in key order compare equal.
 *
 * @param value - the value
 * @returns the JSON text
 */
function ordered(value: unknown): string {
  return JSON.stringify(value, (_key, each: unknown) =>
    typeof each === "object" && each !== null && !Array.isArray(each)
      ? Object.fromEntries(Object.entries(each as Record<string, unknown>).sort(([left], [right]) => (left < right ? -1 : left > right ? 1 : 0)))
      : each,
  );
}

/**
 * The people, their stores, the server and the model of one run.
 */
class World {
  /** The document. */
  private readonly document: ChaosDocument;
  /** The shared clock. */
  private readonly clock = new ChaosClock();
  /** Holds every request and notification. */
  private readonly scheduler = new ChaosScheduler();
  /** The server. */
  private readonly server: ChaosServer;
  /** The tabs. */
  readonly clients: Client[];
  /** The reference model. */
  readonly model: Model;
  /**
   * What stood out about the store a violation happened in, in the look that found it; it tells failures of one
   * cause from those of another.
   */
  circumstance = "";
  /** What the run saw. */
  readonly stats: RunStats = { saves: 0, refused: 0, conflicts: 0, decisions: 0, locked: 0, retyped: 0, restores: 0, reviews: 0, discards: 0, faults: 0, handovers: 0 };
  /** The next unique number for a typed value. */
  private tokens = 1000;
  /** The situations the generator stays away from. */
  private readonly avoid: readonly Situation[];
  /** Whether the run is about saves without an answer. */
  private readonly unsettled: boolean;
  /** Receives the trace, or `undefined`. */
  private readonly trace: ((line: string) => void) | undefined;

  /**
   * Opens the document in every tab.
   *
   * @param config - the run
   */
  constructor(config: RunConfig) {
    this.document = config.document;
    this.trace = config.trace;
    this.avoid = config.avoid ?? [];
    this.unsettled = config.unsettled === true;
    this.server = new ChaosServer(this.scheduler, this.clock, { id: DOCUMENT, module: config.document.type.module, type: config.document.type.name, content: config.document.initial });
    this.server.keepsIds = this.unsettled;
    this.server.rejects = config.document.rejects;
    this.server.canonical = config.document.canonical;
    const people = PEOPLE.slice(0, config.clients);
    const hosts = people.map((person) => createFakeHost({ user: { username: person, displayName: person }, now: this.clock.now() }));
    const tabs = [
      ...people.map((person, index) => ({ name: person as string, person: person as string, host: hosts[index] as FakeHost })),
      ...(config.twoTabs === true ? [{ name: `${people[0] as string}'`, person: people[0] as string, host: createFakeHost({ peer: hosts[0] as FakeHost }) }] : []),
    ];
    this.model = new Model(tabs.map((tab) => ({ tab: tab.name, person: tab.person })), this.view(config.document.initial));
    this.server.onSaved = (save) => {
      const sound = this.model.violation === null;
      this.model.serverSaved(save.by, this.view(save.before).flat, this.view(save.after).flat);
      this.model.serverRemoved(this.view(save.before), this.view(save.after));
      if (sound && this.model.violation !== null && this.document.twice(save.after)) {
        this.circumstance = "an element added twice";
      }
    };
    this.clients = tabs.map((tab) => {
      const client: Client = {
        ...tab,
        bridge: this.server.bridgeFor(fakeHostBridge(tab.host)),
        registry: null as never,
        adapter: null as never,
        detach: () => undefined,
        offers: 0,
        backups: [],
        owned: true,
        open: new Set(),
        places: [],
        reviewing: false,
        reverting: 0,
        claiming: 0,
        shapes: new Map(),
      };
      this.open(client);
      return client;
    });
  }

  /**
   * Reads a content of the run's document for the model.
   *
   * @param content - the content
   * @returns its places and orders
   */
  private view(content: unknown): DocumentView {
    return viewOf(this.document, content);
  }

  /**
   * Opens a new page in a tab: a new registry and a store from the server's content, with a view mounted.
   *
   * @param client - the tab
   */
  private open(client: Client): void {
    client.registry = createDocumentStoreRegistry(client.bridge);
    const store = client.registry.open(CHAOS_PROJECT, this.server.read(), this.document.type);
    client.adapter = new StoreAdapter(store);
    client.detach = store.attachView();
    client.offers = client.adapter.backupCount();
    client.owned = client.adapter.owns();
    client.open = new Set();
    client.places = [];
    client.reviewing = false;
    client.reverting = 0;
  }

  /**
   * Makes up the next step from what the people see now.
   *
   * @param rng - the random choices
   * @returns the step
   */
  generate(rng: Rng): Op {
    const c = rng.int(this.clients.length);
    const client = this.clients[c] as Client;
    const waiting = this.scheduler.pending().length;
    const conflicts = client.adapter.conflicts().length;
    const offered = client.adapter.backupCount() > 0;
    if (this.avoid.includes("editBeforeRestore") && offered) {
      return rng.chance(0.5) || waiting === 0 ? { t: "restore", c } : { t: "net", action: "deliver", pick: rng.int(waiting) };
    }
    const second = this.clients.some((other) => other !== client && other.person === client.person);
    if (this.unsettled && this.scheduler.pending().some((each) => each.kind === "save" && each.owner === client.person) && rng.chance(0.5)) {
      return rng.weighted<() => Op>([
        [10, () => ({ t: "undo", c })],
        [4, () => ({ t: "redo", c })],
        [3, () => ({ t: "reload", c, save: rng.chance(0.3) })],
        [2, () => ({ t: "flush", c })],
        [2, () => ({ t: "tick", ms: 20_000 })],
        [3, () => ({ t: "net", action: rng.chance(0.5) ? "drop" : "network", pick: rng.int(waiting) })],
        [4, () => ({ t: "net", action: "process", pick: rng.int(waiting) })],
      ])();
    }
    const context = {
      token: () => this.tokens++,
      unique: this.avoid.includes("duplicateKeys"),
      repeat: !this.avoid.includes("repeatedIds"),
      shapeFloor: (tile: number) => (this.avoid.includes("keyReuse") ? (client.shapes.get(tile) ?? 0) : 0),
    };
    return rng.weighted<() => Op>([
      [40, () => ({ t: "edit", c, edit: this.document.generate(client.adapter.held(), rng, context), ...(rng.chance(0.04) ? { restore: true } : {}) })],
      [waiting > 0 ? 30 : 0, () => ({
        t: "net",
        action: rng.weighted<NetAction>([[14, "deliver"], [5, "process"], [3, "drop"], [3, "network"], [1, "server"], [1, "unauthenticated"], [1, "forbidden"]]),
        pick: rng.int(waiting),
      })],
      [10, () => ({ t: "tick", ms: rng.weighted([[2, 100], [6, 800], [2, 4_000], [1, 20_000], [1, 30_000]]) })],
      [4, () => ({ t: "flush", c })],
      [3, () => ({ t: "refresh", c })],
      [5, () => ({ t: "undo", c })],
      [2, () => ({ t: "redo", c })],
      [conflicts > 0 ? 4 : 0, () => ({ t: "retype", c, pick: rng.int(conflicts), token: this.tokens++ })],
      [conflicts > 0 ? 8 : 0, () => ({ t: "decide", c, choice: rng.chance(0.5) ? "mine" : "theirs", pick: rng.int(conflicts) })],
      [client.adapter.inReview() ? 4 : 0, () => ({ t: "review", c, action: rng.chance(0.5) ? "theirs" : "retry" })],
      [1.5, () => ({ t: "role", c, edit: !client.adapter.canEdit() })],
      [client.adapter.saveState().status === "signedOut" ? 4 : 0.3, () => ({ t: "resume", c })],
      [2, () => ({ t: "reload", c, save: rng.chance(0.5) })],
      [offered ? 6 : 0, () => ({ t: "restore", c })],
      [offered ? 0.7 : 0, () => ({ t: "discard", c })],
      [0.5, () => ({ t: "revert", c })],
      [second ? (client.adapter.owns() ? 0.5 : 5) : 0, () => ({ t: "claim", c })],
    ])();
  }

  /**
   * Runs one step and checks the invariants.
   *
   * @param op - the step
   * @returns a promise that settles when the step's immediate effects are over
   */
  async apply(op: Op): Promise<void> {
    if (op.t === "net") {
      const waiting = this.scheduler.pending();
      const delivery = waiting[op.pick % Math.max(1, waiting.length)];
      if (delivery !== undefined) {
        if (op.action === "deliver" || (op.action === "process" && delivery.state === "processed")) {
          this.scheduler.deliver(delivery.id);
        } else if (op.action === "process") {
          this.scheduler.process(delivery.id);
        } else if (op.action === "drop" || delivery.kind === "notify") {
          this.stats.faults++;
          this.scheduler.drop(delivery.id);
        } else {
          this.stats.faults++;
          // A save the server stored is never answered as forbidden: only its answer can be lost.
          this.scheduler.fail(delivery.id, this.unsettled && delivery.state === "processed" ? "network" : op.action);
        }
      }
    } else if (op.t === "tick") {
      await this.clock.advance(op.ms);
    } else {
      const client = this.clients[op.c];
      if (client !== undefined) {
        this.act(client, op);

      }
    }
    await settle();
    this.observe();
  }

  /**
   * Lists where a person's values are safe beside a tab's own version: the tab's saved content first (the other
   * side of a conflict), then the person's other tabs, their backups, and the server while the tab is behind it.
   *
   * @param client - the tab
   * @returns the contents
   */
  private safe(client: Client): DocumentView[] {
    const others = this.clients.filter((other) => other !== client && other.person === client.person);
    return [
      this.view(client.adapter.content()),
      ...others.flatMap((other) => [this.view(other.adapter.held()), this.view(other.adapter.content())]),
      ...this.backupsOf(client),
      ...(client.adapter.version() < this.server.current ? [this.view(this.server.content)] : []),
    ];
  }

  /**
   * Reads the person's backups that count for a tab: all of them while one is offered to the tab, and, for a person
   * with two tabs, at any time, because a backup one tab left is offered to the other a moment later.
   *
   * @param client - the tab
   * @returns each backup's content, its content with the person's values of open conflicts, and its content with
   *   their values and orders of open conflicts
   */
  private backupsOf(client: Client): DocumentView[] {
    const shared = this.clients.some((other) => other !== client && other.person === client.person);
    if (!shared && client.adapter.backupCount() === 0) {
      return [];
    }
    return readBackups(client.host.storage, client.person, DOCUMENT).flatMap((stored) => this.viewsOf(stored.backup));
  }

  /**
   * Reads what a backup holds for its person.
   *
   * @param backup - the backup
   * @returns its content, its content with the person's values of open conflicts, and its content with their values and
   *   orders of open conflicts
   */
  private viewsOf(backup: DocumentBackup): DocumentView[] {
    const kept = backupValues(backup);
    // The third view is the person's own version as the store reads it back, the orders they kept at conflicts
    // included: an order is a value of theirs too, and a backup that keeps it keeps it safe.
    return [this.view(kept.content), this.view(kept.held.reduce((content, each) => putAt(content, each.path, each.mine), kept.content)), this.view(ownVersionOf(backup))];
  }

  /**
   * Runs a step in a tab.
   *
   * @param client - the tab
   * @param op - the step
   */
  private act(client: Client, op: Exclude<Op, { readonly t: "net" | "tick" }>): void {
    const adapter = client.adapter;
    const waits = ["edit", "undo", "redo", "decide", "retype", "restore", "flush", "revert"].includes(op.t);
    if (waits && this.avoid.includes("editDuringHandover") && this.clients.some((other) => other !== client && other.person === client.person && other.claiming > 0)) {
      // The person waits until the tab they asked to take the document has it.
      return;
    }
    if (client.reverting > 0 && this.avoid.includes("editDuringRevert") && ["edit", "undo", "redo", "decide", "retype", "restore"].includes(op.t)) {
      // The person waits for the content they asked for before they go on.
      return;
    }
    const before = this.view(adapter.held());
    const other = this.view(adapter.content());
    switch (op.t) {
      case "edit": {
        const report = adapter.change((current) => applyEdit(current, op.edit), op.restore === true);
        const after = this.view(adapter.held());
        if (report.outcome === "locked") {
          this.stats.locked++;
        }
        this.model.worked(client.name, before, after, adapter.backupCount() > 0);
        const given = report.given === undefined ? before : this.view(report.given);
        this.model.edited(client.name, report.outcome === "applied", given, report.result === undefined ? given : this.view(report.result), before, after, other, this.view(this.server.content));
        return;
      }
      case "undo":
      case "redo": {
        if (op.t === "undo") {
          adapter.undo();
        } else {
          adapter.redo();
        }
        this.model.history(client.name, op.t, before, this.view(adapter.held()), other);
        this.model.worked(client.name, before, this.view(adapter.held()), adapter.backupCount() > 0);
        return;
      }
      case "decide": {
        const conflicts = adapter.conflicts();
        const conflict = conflicts[op.pick % Math.max(1, conflicts.length)];
        if (conflict === undefined) {
          return;
        }
        adapter.decide(conflict.id, op.choice);
        this.stats.decisions++;
        this.model.settled(client.name, placePrefix(conflict.path));
        const after = this.view(adapter.held());
        if (op.choice === "mine") {
          this.model.keptMine(client.name, other, this.view(adapter.content()), placePrefix(conflict.path), before, after);
        } else {
          this.model.tookTheirs(client.name, placePrefix(conflict.path), before, after);
        }
        return;
      }
      case "retype": {
        const conflicts = adapter.conflicts();
        const conflict = conflicts[op.pick % Math.max(1, conflicts.length)];
        if (conflict === undefined || (typeof conflict.mine !== "string" && typeof conflict.mine !== "number") || typeof conflict.theirs !== typeof conflict.mine) {
          return;
        }
        if (adapter.setMine(conflict.id, typeof conflict.mine === "number" ? op.token : `t${String(op.token)}`)) {
          this.stats.retyped++;
          this.model.settled(client.name, placePrefix(conflict.path));
          this.model.heldSet(client.name, before, this.view(adapter.held()), other, this.view(adapter.content()));
        }
        return;
      }
      case "review":
        if (!adapter.inReview()) {
          return;
        }
        if (op.action === "theirs") {
          adapter.reviewTakeTheirs();
          this.model.settled(client.name, null);
          this.model.tookTheirs(client.name, "", before, this.view(adapter.held()));
        } else {
          adapter.reviewRetry();
        }
        return;
      case "flush":
        adapter.flush();
        return;
      case "refresh":
        adapter.refresh();
        return;
      case "restore":
        adapter.restoreBackup();
        return;
      case "discard": {
        const offered = adapter.offered();
        if (offered !== null) {
          adapter.discardBackup();
          this.model.settled(client.name, null);
          // A copy the person's other tab still shows is discarded with the backup, so it does not count as kept.
          const kept = [before, other, ...this.backupsOf(client), this.view(this.server.content)];
          this.model.discardedBackup(client.name, this.viewsOf(offered), kept);
          // Nothing was restored: the look after this step forgives no order as it does after a restore.
          client.offers = adapter.backupCount();
        }
        return;
      }
      case "revert":
        // Only the tab that owns the document has changes to discard; the other one just reads again.
        if (adapter.owns()) {
          this.stats.discards++;
          this.model.settled(client.name, null);
          this.model.discarded(client.name);
        }
        client.reverting++;
        void adapter.revert().then(() => {
          if (client.adapter === adapter) {
            client.reverting--;
          }
        });
        return;
      case "claim":
        client.claiming++;
        void adapter.claim().then(() => {
          client.claiming--;
        });
        return;
      case "resume":
        client.registry.resume();
        return;
      case "role":
        client.host.setRole(op.edit ? "EDITOR" : "VIEWER");
        return;
      case "reload":
        if (op.save) {
          adapter.flush();
        }
        if (!adapter.canEdit() && !adapter.dirty() && this.scheduler.pending().some((each) => each.kind === "save" && each.owner === client.person)) {
          // Nobody who may not edit can take back a save on its way: leaving while one is, they leave it as it comes.
          this.model.settled(client.name, null);
        }
        client.detach();
        void client.registry.close(DOCUMENT, { save: false });
        this.open(client);
        this.model.reloaded(client.name, this.view(client.adapter.held()));
        return;
    }
  }

  /**
   * Lets the model look at every tab, and reports an error thrown inside a store.
   */
  private observe(): void {
    if (this.trace !== undefined) {
      this.trace(`  server v${String(this.server.saves.length)}; waiting ${this.scheduler.pending().map((each) => `${each.kind}:${each.owner}${each.state === "processed" ? "*" : ""}`).join(" ") || "nothing"}`);
      for (const client of this.clients) {
        this.trace(`  ${client.name}: ${client.adapter.describe()} ${JSON.stringify(client.adapter.conflicts().map((conflict) => ({ at: placePrefix(conflict.path), mine: conflict.mine, theirs: conflict.theirs })))}`);
      }
    }
    const server = this.view(this.server.content);
    for (const client of this.clients) {
      for (const [tile, highest] of shapeNumbers(client.adapter.held())) {
        client.shapes.set(tile, Math.max(client.shapes.get(tile) ?? 0, highest));
      }
      const offers = client.adapter.backupCount();
      const restored = offers < client.offers;
      const sound = this.model.violation === null;
      this.model.observe(client.name, this.view(client.adapter.held()), server, this.safe(client), restored ? client.backups : null);
      if (sound && this.model.violation !== null) {
        const element = `${this.model.violation.place.split("/").slice(0, 2).join("/")}/`;
        this.circumstance = this.clients.some((each) => this.document.twice(each.adapter.held())) || this.document.twice(this.server.content)
          ? "an element added twice"
          : restored
            ? "after a restored backup"
            : client.places.filter((place) => place.startsWith(element)).length > 1
              ? "several conflicts in one element"
              : this.clients.some((other) => other !== client && other.person === client.person)
                ? "two tabs"
                : "";
      }
      if (restored) {
        this.stats.restores++;
      }
      client.offers = offers;
      client.backups = this.backupsOf(client);
      if (client.adapter.owns() && !client.owned) {
        this.stats.handovers++;
      }
      client.owned = client.adapter.owns();
      const open = new Set(client.adapter.conflicts().map((conflict) => conflict.id));
      this.stats.conflicts += [...open].filter((id) => !client.open.has(id)).length;
      client.open = open;
      client.places = client.adapter.conflicts().map((conflict) => placePrefix(conflict.path));
      if (client.adapter.inReview() && !client.reviewing) {
        this.stats.reviews++;
      }
      client.reviewing = client.adapter.inReview();
      const fault = client.adapter.fault();
      if (fault !== null) {
        this.model.report({ invariant: "fault", client: client.name, place: "", detail: fault });
      }
    }
  }

  /**
   * Delivers everything that waits and lets time pass, a few seconds at a time, delivering in between.
   *
   * @param ms - how much time passes
   * @returns a promise that settles when the time passed
   */
  private async pass(ms: number): Promise<void> {
    for (let passed = 0; passed < ms; passed += 2_000) {
      await this.scheduler.deliverAll();
      await this.clock.advance(2_000);
    }
    await this.scheduler.deliverAll();
    await settle();
    this.observe();
  }

  /**
   * Drives everyone to rest and checks that all show what the server holds.
   *
   * @remarks
   * The network heals, everyone may edit and is signed in, every review and conflict is decided by a seeded choice,
   * everything is saved and every offered backup is restored, round after round. Every round lasts longer than the
   * longest retry pause and the request bound. After a bounded number of rounds, a store that is still not at rest
   * breaks I5, and contents that differ break I3.
   *
   * @param rng - the choices
   * @returns a promise that settles when everyone rests or the rounds are used up
   */
  async quiesce(rng: Rng): Promise<void> {
    this.scheduler.auto = true;
    for (let round = 0; round < 8 && this.model.violation === null; round++) {
      this.trace?.(`driving everyone to rest, round ${String(round)}`);
      for (const client of this.clients) {
        this.act(client, { t: "role", c: 0, edit: true });
        this.act(client, { t: "resume", c: 0 });
        this.act(client, { t: "restore", c: 0 });
      }
      // A person whose document no tab owns takes it in the first one.
      for (const person of new Set(this.clients.map((client) => client.person))) {
        const tabs = this.clients.filter((client) => client.person === person);
        if (!tabs.some((client) => client.adapter.owns())) {
          this.act(tabs[0] as Client, { t: "claim", c: 0 });
        }
      }
      await this.pass(8_000);
      this.trace?.("deciding");
      for (const client of this.clients) {
        this.act(client, { t: "review", c: 0, action: round > 1 || rng.chance(0.5) ? "theirs" : "retry" });
        for (let count = 0; count < 40 && client.adapter.conflicts().length > 0; count++) {
          // "Keep mine" can be refused for a moment; after a few rounds the other value is taken, which always ends.
          this.act(client, { t: "decide", c: 0, choice: round < 4 && rng.chance(0.5) ? "mine" : "theirs", pick: count });
        }
        if (client.adapter.refused() && client.adapter.conflicts().length === 0) {
          // The server refuses the content for good (a key repeats another): only the person can go on, and this
          // one discards their changes, which is their decision about every value in them.
          this.act(client, { t: "revert", c: 0 });
        }
        this.act(client, { t: "flush", c: 0 });
      }
      await this.pass(36_000);
      if (this.rests()) {
        if (this.unsettled) {
          this.model.ended(this.view(this.server.content));
        }
        return;
      }
    }
    if (this.model.violation !== null) {
      return;
    }
    const restless = this.clients.find((client) => !this.atRest(client));
    if (restless !== undefined) {
      this.model.report({ invariant: "I5", client: restless.name, place: "", detail: `with the network healed and every conflict decided, the store does not come to rest: ${restless.adapter.describe()}` });
      return;
    }
    const server = this.view(this.server.content).flat;
    for (const client of this.clients) {
      const shown = this.view(client.adapter.content()).flat;
      const place = [...new Set([...server.keys(), ...shown.keys()])].find((each) => server.get(each) !== shown.get(each));
      if (place !== undefined || ordered(client.adapter.content()) !== ordered(this.server.content)) {
        this.model.report({
          invariant: "I3",
          client: client.name,
          place: place ?? "(order)",
          detail: place === undefined
            ? "at rest, the store shows another order of elements than the server holds"
            : `at rest, the store shows ${shown.get(place) ?? "<absent>"} where the server holds ${server.get(place) ?? "<absent>"}`,
        });
        return;
      }
    }
  }

  /**
   * Tells whether nothing of a tab's person waits in it: the owning tab has everything saved, the other tab of a
   * person is read-only with nothing of its own.
   *
   * @param client - the tab
   * @returns `true` when the tab is at rest
   */
  private atRest(client: Client): boolean {
    if (client.adapter.owns()) {
      return client.adapter.quiet();
    }
    const state = client.adapter.saveState();
    return state.status === "readOnly" && state.reason === "otherTab" && client.adapter.conflicts().length === 0;
  }

  /**
   * Tells whether everyone is at rest with the server's content.
   *
   * @returns `true` when nothing waits anywhere and all contents are the server's
   */
  private rests(): boolean {
    return this.scheduler.pending().length === 0
      && this.clients.every((client) => this.atRest(client) && ordered(client.adapter.content()) === ordered(this.server.content));
  }

  /**
   * Returns what the server holds.
   *
   * @returns the server's content
   */
  get stored(): unknown {
    return this.server.content;
  }

  /**
   * Tells how many saves the server stored.
   *
   * @returns the number of stored saves
   */
  get saves(): number {
    return this.server.saves.length;
  }

  /**
   * Tells how many saves the server refused as outdated.
   *
   * @returns the number of version conflicts
   */
  get refusals(): number {
    return this.server.refused;
  }

  /**
   * Closes every store, so nothing of the run lives on.
   */
  dispose(): void {
    for (const client of this.clients) {
      client.detach();
      void client.registry.close(DOCUMENT, { save: false });
    }
  }
}

/**
 * Names the kind of a violation.
 *
 * @param violation - the violation
 * @param circumstance - what stood out when it was found, or an empty text
 * @returns the invariant, what stood out, and the last part of the place's name
 */
function kindOf(violation: Violation, circumstance: string): string {
  const field = violation.place.split("/").filter((part) => !/\d/.test(part) && !part.startsWith("~")).at(-1) ?? "";
  return [violation.invariant, circumstance === "" ? field : `(${circumstance})`].join(" ").trim();
}

/**
 * Runs the chaos: generates the steps of a seed, or replays given ones, then drives everyone to rest.
 *
 * @param config - the seed, the document, the people and the number of steps
 * @param replay - the steps to run instead of generating them
 * @returns the steps that ran and the failure, if an invariant broke
 */
export async function run(config: RunConfig, replay?: readonly Op[]): Promise<RunResult> {
  const world = new World(config);
  const rng = new Rng(config.seed);
  const ops: Op[] = [];
  let step: number | null = null;
  try {
    const count = replay?.length ?? config.steps;
    for (let index = 0; index < count && world.model.violation === null; index++) {
      const op = replay?.[index] ?? world.generate(rng);
      ops.push(op);
      config.trace?.(`${String(index)} ${JSON.stringify(op)}`);
      await world.apply(op);
      if (world.model.violation !== null) {
        step = index;
      }
    }
    if (world.model.violation === null) {
      await world.quiesce(new Rng(config.seed ^ 0x5eed));
    }
  } catch (error: unknown) {
    world.model.report({ invariant: "fault", client: "", place: "", detail: error instanceof Error ? (error.stack ?? error.message) : String(error) });
  } finally {
    config.trace?.(`server at the end: ${JSON.stringify(world.stored)}`);
    world.dispose();
  }
  const violation = world.model.violation;
  world.stats.saves = world.saves;
  world.stats.refused = world.refusals;
  return { ops, stats: world.stats, failure: violation === null ? null : { violation, step, kind: kindOf(violation, world.circumstance) } };
}

/**
 * Shrinks a failed run to the fewest steps that still break the same kind of invariant.
 *
 * @remarks
 * Steps are dropped in chunks and one by one until dropping any single step makes the failure go away; then every
 * step that only moves the network or the clock is tried against the plain delivery of the oldest waiting request,
 * which reads more easily. The budget bounds the replays; with the default, runs of a few hundred steps come out
 * minimal.
 *
 * @param config - the run
 * @param result - the failed run
 * @param budget - the most replays to spend
 * @returns the shrunk run
 */
export async function shrinkRun(config: RunConfig, result: RunResult, budget = 4_000): Promise<RunResult> {
  const kind = result.failure?.kind;
  if (kind === undefined) {
    return result;
  }
  let spent = 0;
  const fails = async (candidate: readonly Op[]): Promise<boolean> => {
    spent++;
    return (await run(config, candidate)).failure?.kind === kind;
  };
  let ops = await shrink(result.ops, fails, budget);
  // Simpler steps where they do as well: a fault that is not needed becomes a delivery, a pick the first in line.
  for (let index = 0; index < ops.length && spent < budget; index++) {
    const op = ops[index] as Op;
    const simpler: Op | null = op.t === "net" && (op.action !== "deliver" || op.pick !== 0) ? { t: "net", action: "deliver", pick: 0 } : null;
    if (simpler !== null) {
      const candidate = [...ops.slice(0, index), simpler, ...ops.slice(index + 1)];
      if (await fails(candidate)) {
        ops = candidate;
      }
    }
  }
  if (spent < budget) {
    ops = await shrink(ops, fails, budget - spent);
  }
  return run(config, ops);
}

/**
 * Writes a failed run as a message: the seed, the step, the broken invariant and the steps to replay.
 *
 * @param config - the run
 * @param result - the failed run
 * @returns the message
 */
export function describeFailure(config: RunConfig, result: RunResult): string {
  const failure = result.failure;
  if (failure === null) {
    return "no failure";
  }
  const people: string[] = PEOPLE.slice(0, config.clients);
  const tabs = [...people, ...(config.twoTabs === true ? [`${people[0] ?? ""}'`] : [])];
  const steps = result.ops.map((op, index) => `  ${String(index).padStart(2)} ${"c" in op ? (tabs[op.c] ?? "?") : "---"} ${JSON.stringify(op)}`);
  return [
    `${failure.violation.invariant} broken for ${failure.violation.client || "the run"} at ${failure.violation.place || "(no place)"}`,
    `  ${failure.violation.detail}`,
    `  document=${config.document.name} clients=${String(config.clients)}${config.twoTabs === true ? " twoTabs" : ""}${config.unsettled === true ? " unsettled" : ""} seed=${String(config.seed)} step=${failure.step === null ? "driving everyone to rest" : String(failure.step)}`,
    `  steps (${String(result.ops.length)}):`,
    ...steps,
  ].join("\n");
}
