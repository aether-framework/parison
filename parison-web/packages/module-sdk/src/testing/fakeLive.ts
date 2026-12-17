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
 * The fake host's live channel: an in-memory server shared by a host and its peers, and each host's connection to it.
 *
 * @packageDocumentation
 */

import type {
  LiveAck,
  LiveHost,
  LiveJson,
  LiveOp,
  LivePerson,
  LiveStatus,
  LiveStream,
  LiveStreamEvent,
  LivePeer,
  PresenceState,
} from "../contracts/live.ts";
import type { FakeLive, FakeLiveOp, FakeLivePeer, FakeLivePersonSeed, FakePeerOptions } from "../contracts/testing.ts";
import { LIVE_TIMING } from "../host/live.ts";

/** What an operation kind looks like, as the real channel checks it. */
const KIND_PATTERN = /^[a-z][a-z0-9.-]{0,63}$/;

/** What a handler of the fake server decided about an accepted operation. */
interface FakeVerdict {
  /** The payload the others receive. */
  readonly data: LiveJson;
  /** What only the sender's acknowledgment carries. */
  readonly echo?: LiveJson;
  /** A notice per person id. */
  readonly notices?: ReadonlyMap<string, LiveJson>;
}

/** What the fake server answers: it always knows whether it applied an operation. */
type ServerAnswer = Exclude<LiveAck, { readonly status: "unknown" }>;

/** No peers. */
const NO_PEERS: readonly LivePeer[] = Object.freeze([]);

/** No people. */
const NO_PEOPLE: ReadonlyMap<string, readonly LivePerson[]> = new Map();

/**
 * One connection on a document of the memory server.
 */
interface Seat {
  /** The connection. */
  readonly connection: string;
  /** The person. */
  readonly person: LivePerson;
  /** The host the connection belongs to, or `null` for a joined peer. */
  readonly host: HostLive | null;
  /** The state of each module that published one. */
  readonly states: Map<string, PresenceState>;
}

/**
 * The live server shared by a fake host and its peers.
 */
export class MemoryLive {
  /** The seats per document. */
  private readonly seats = new Map<string, Map<string, Seat>>();
  /** The last sequence number per document. */
  private readonly sequences = new Map<string, number>();
  /** The connected hosts. */
  private readonly hosts = new Set<HostLive>();
  /** What each operation that landed was answered, by document, participant and id. */
  private readonly landed = new Map<string, Extract<LiveAck, { readonly status: "accepted" }>>();
  /** The reason for rejecting the next operation, or `null`. */
  private rejection: string | null = null;
  /** Counts connections, for their ids. */
  private connections = 0;
  /** Applies operations of the kinds the fake server stores, or `null`. */
  private handler: ((documentId: string, op: Omit<LiveOp, "seq">, late: boolean) => FakeVerdict | { readonly reason: string } | null) | null = null;
  /** Reads what an object operation's target is now, or `null`. */
  private readObject: ((documentId: string, data: LiveJson) => LiveJson) | null = null;

  /**
   * Sets what applies operations before they are sequenced, as the real server's handlers do.
   *
   * @param handler - returns the payload the others receive with what only the sender and single people learn, a
   *   refusal, or `null` to pass the operation on unchanged
   * @param readObject - returns the object an object operation names as it is stored now, `null` once it is gone; the
   *   answer to a repeated object operation carries it
   */
  setHandler(
    handler: (documentId: string, op: Omit<LiveOp, "seq">, late: boolean) => FakeVerdict | { readonly reason: string } | null,
    readObject: (documentId: string, data: LiveJson) => LiveJson,
  ): void {
    this.handler = handler;
    this.readObject = readObject;
  }

  /**
   * Tells every host's streams on a document to read it again, as the server does after a change outside the live
   * channel.
   *
   * @param documentId - the document
   * @param keys - the parts that changed, or `undefined` when anything may have
   */
  stale(documentId: string, keys?: readonly string[]): void {
    for (const host of [...this.hosts]) {
      host.resync(documentId, keys);
    }
  }

  /**
   * Returns a new connection id.
   *
   * @returns the id
   */
  nextConnection(): string {
    this.connections += 1;
    return `connection-${this.connections}`;
  }

  /**
   * Registers a host's connection.
   *
   * @param host - the host
   */
  attach(host: HostLive): void {
    this.hosts.add(host);
  }

  /**
   * Seats a connection on a document, or updates what it published.
   *
   * @param documentId - the document
   * @param seat - the seat
   */
  seat(documentId: string, seat: Seat): void {
    let table = this.seats.get(documentId);
    if (table === undefined) {
      table = new Map();
      this.seats.set(documentId, table);
    }
    table.set(seat.connection, seat);
    this.changed(documentId);
  }

  /**
   * Removes a connection from a document.
   *
   * @param documentId - the document
   * @param connection - the connection
   */
  unseat(documentId: string, connection: string): void {
    if (this.seats.get(documentId)?.delete(connection) === true) {
      this.changed(documentId);
    }
  }

  /**
   * Returns the seat of a connection on a document.
   *
   * @param documentId - the document
   * @param connection - the connection
   * @returns the seat, or `undefined`
   */
  seatOf(documentId: string, connection: string): Seat | undefined {
    return this.seats.get(documentId)?.get(connection);
  }

  /**
   * Returns the seats of a document other than a connection's own.
   *
   * @param documentId - the document
   * @param connection - the connection that asks
   * @returns the other seats
   */
  othersOn(documentId: string, connection: string): readonly Seat[] {
    return [...(this.seats.get(documentId)?.values() ?? [])].filter((seat) => seat.connection !== connection);
  }

  /**
   * Returns every document with seats.
   *
   * @returns the document ids with their seats
   */
  tables(): ReadonlyMap<string, ReadonlyMap<string, Seat>> {
    return this.seats;
  }

  /**
   * Makes the next operation fail.
   *
   * @param reason - the reason
   */
  rejectNext(reason: string): void {
    this.rejection = reason;
  }

  /**
   * Sequences an operation and hands it to every other connection's streams on the document.
   *
   * @param documentId - the document
   * @param from - the sending connection
   * @param op - the operation without its sequence number
   * @param late - whether it waited without a connection, or its sender says so
   * @returns the answer
   */
  accept(documentId: string, from: string, op: Omit<LiveOp, "seq">, late = false): ServerAnswer {
    if (this.rejection !== null) {
      const reason = this.rejection;
      this.rejection = null;
      return { status: "rejected", reason };
    }
    // As the server: one that landed changes nothing. Cells hear their first answer, an object edit the object as it
    // is now, as others may have changed or deleted it since.
    const key = JSON.stringify([documentId, op.by.participant ?? op.by.id, op.id]);
    const first = this.landed.get(key);
    if (first !== undefined) {
      const now = op.kind.startsWith("objects.") && this.readObject !== null ? { data: { object: this.readObject(documentId, op.data) } } : {};
      return { ...first, ...now, repeated: true };
    }
    let applied = op;
    const handled = this.handler === null ? null : this.handler(documentId, op, late);
    if (handled !== null && "reason" in handled) {
      return { status: "rejected", reason: handled.reason };
    }
    if (handled !== null) {
      applied = { ...op, data: handled.data };
    }
    const seq = (this.sequences.get(documentId) ?? 0) + 1;
    this.sequences.set(documentId, seq);
    const sequenced: LiveOp = Object.freeze({ ...applied, seq });
    for (const host of [...this.hosts]) {
      if (host.connection !== from) {
        host.deliver(documentId, sequenced);
      }
      const notice = handled?.notices?.get(host.personId());
      if (notice !== undefined) {
        host.notify(documentId, op.kind, notice, op.by);
      }
    }
    const answer = { status: "accepted" as const, seq, ...(handled?.echo === undefined ? {} : { data: handled.echo }) };
    this.landed.set(key, answer);
    return answer;
  }

  /**
   * Tells every host that the seats of a document changed.
   *
   * @param documentId - the document
   */
  private changed(documentId: string): void {
    for (const host of [...this.hosts]) {
      host.seatsChanged(documentId);
    }
  }
}

/**
 * Sorts peers as the real channel does: by display name, then by connection.
 *
 * @param seats - the seats
 * @returns the peers
 */
function peersOf(seats: readonly Seat[]): readonly LivePeer[] {
  if (seats.length === 0) {
    return NO_PEERS;
  }
  const peers = seats.map((seat): LivePeer =>
    Object.freeze({ connection: seat.connection, person: seat.person, states: Object.freeze(Object.fromEntries(seat.states)) }));
  peers.sort((left, right) =>
    left.person.displayName.localeCompare(right.person.displayName) || (left.connection < right.connection ? -1 : left.connection > right.connection ? 1 : 0));
  return Object.freeze(peers);
}

/**
 * A stream opened by a host's view.
 */
interface HostStream {
  /** The document. */
  readonly documentId: string;
  /** The listener. */
  readonly listener: (event: LiveStreamEvent) => void;
}

/**
 * An operation of a host waiting for its connection.
 */
interface QueuedOp {
  /** The document. */
  readonly documentId: string;
  /** The stream. */
  readonly stream: HostStream;
  /** The record of it. */
  readonly record: { -readonly [K in keyof FakeLiveOp]: FakeLiveOp[K] };
  /** Whether it waited without a connection, or its sender says so. */
  late: boolean;
  /** Settles the promise. */
  readonly settle: (ack: LiveAck) => void;
}

/**
 * One fake host's connection: the {@link LiveHost} its bridge hands out, and the {@link FakeLive} a test drives.
 */
export class HostLive implements FakeLive {
  /** This connection's id. */
  readonly connection: string;
  /** The server. */
  private readonly server: MemoryLive;
  /** The person this host is. */
  private readonly person: () => LivePerson;
  /** The connection's state. */
  private statusValue: LiveStatus = "online";
  /** The listeners of the state. */
  private readonly statusListeners = new Set<() => void>();
  /** The documents held open, with how many hold each, and their project. */
  private readonly holds = new Map<string, { count: number; readonly projectId: string }>();
  /** The listeners of peers per document. */
  private readonly peerListeners = new Map<string, Set<() => void>>();
  /** The listeners of changes outside the channel per document. */
  private readonly changeListeners = new Map<string, Set<() => void>>();
  /** The peers last handed out per document. */
  private readonly peerCache = new Map<string, readonly LivePeer[]>();
  /** The listeners of people per project. */
  private readonly peopleListeners = new Map<string, Set<() => void>>();
  /** The people last handed out per project. */
  private readonly peopleCache = new Map<string, ReadonlyMap<string, readonly LivePerson[]>>();
  /** What this host published per document. */
  private readonly own = new Map<string, Map<string, PresenceState>>();
  /** The open streams. */
  private readonly streams = new Set<HostStream>();
  /**
   * Other connections' operations that came while this host was offline, in sequence order: the server catches a
   * reconnecting client up with them before it handles the client's waiting operations.
   */
  private readonly missed: { readonly documentId: string; readonly op: LiveOp }[] = [];
  /** The operations sent per document. */
  private readonly sentLog = new Map<string, FakeLiveOp[]>();
  /** The operations waiting for the connection. */
  private readonly queue: QueuedOp[] = [];

  /**
   * Creates a host's connection.
   *
   * @param server - the shared server
   * @param person - returns the person this host is
   */
  constructor(server: MemoryLive, person: () => LivePerson) {
    this.server = server;
    this.person = person;
    this.connection = server.nextConnection();
    server.attach(this);
  }

  /**
   * Returns the connection's state; see {@link FakeLive.status}.
   *
   * @returns the state
   */
  get status(): LiveStatus {
    return this.statusValue;
  }

  /**
   * Returns the host as the bridge's live channel, with `status` as a function.
   *
   * @returns the channel
   */
  asHost(): LiveHost {
    return {
      status: () => this.statusValue,
      subscribeStatus: (listener) => this.subscribeStatus(listener),
      peers: (projectId, documentId) => this.peers(projectId, documentId),
      subscribePeers: (projectId, documentId, listener) => this.subscribePeers(projectId, documentId, listener),
      subscribeChanges: (projectId, documentId, listener) => this.subscribeChanges(projectId, documentId, listener),
      publish: (projectId, documentId, module, state) => this.publish(projectId, documentId, module, state),
      people: (projectId) => this.people(projectId),
      subscribePeople: (projectId, listener) => this.subscribePeople(projectId, listener),
      openStream: (projectId, documentId, listener) => this.openStream(projectId, documentId, listener),
    };
  }

  /**
   * Listens for changes of the connection's state.
   *
   * @param listener - called after each change
   * @returns a function that stops listening
   */
  subscribeStatus(listener: () => void): () => void {
    const entry = (): void => listener();
    this.statusListeners.add(entry);
    return () => {
      this.statusListeners.delete(entry);
    };
  }

  /**
   * Returns the other connections on a document.
   *
   * @param _projectId - the project
   * @param documentId - the document
   * @returns the peers
   */
  peers(_projectId: string, documentId: string): readonly LivePeer[] {
    return this.peerCache.get(documentId) ?? NO_PEERS;
  }

  /**
   * Holds a document open and listens for changes of its peers.
   *
   * @param projectId - the project
   * @param documentId - the document
   * @param listener - called after each change
   * @returns a function that stops listening
   */
  subscribePeers(projectId: string, documentId: string, listener: () => void): () => void {
    let listeners = this.peerListeners.get(documentId);
    if (listeners === undefined) {
      listeners = new Set();
      this.peerListeners.set(documentId, listeners);
    }
    const set = listeners;
    const entry = (): void => listener();
    set.add(entry);
    this.hold(projectId, documentId);
    let active = true;
    return () => {
      if (!active) {
        return;
      }
      active = false;
      set.delete(entry);
      this.release(documentId);
    };
  }

  /**
   * Holds a document open and hears when it changed outside the channel; see `LiveHost.subscribeChanges`. The fake
   * subscription stands at once, so nothing is missed and the listener is not called on subscribing.
   *
   * @param projectId - the project
   * @param documentId - the document
   * @param listener - called when the document should be read again
   * @returns a function that stops listening
   */
  subscribeChanges(projectId: string, documentId: string, listener: () => void): () => void {
    let listeners = this.changeListeners.get(documentId);
    if (listeners === undefined) {
      listeners = new Set();
      this.changeListeners.set(documentId, listeners);
    }
    const set = listeners;
    const entry = (): void => listener();
    set.add(entry);
    this.hold(projectId, documentId);
    let active = true;
    return () => {
      if (!active) {
        return;
      }
      active = false;
      set.delete(entry);
      this.release(documentId);
    };
  }

  /**
   * Publishes this host's presence on a document.
   *
   * @param _projectId - the project
   * @param documentId - the document
   * @param module - the module that publishes
   * @param state - the state, or `null`
   * @throws RangeError if the state is over 4 KiB as JSON text
   */
  publish(_projectId: string, documentId: string, module: string, state: PresenceState | null): void {
    if (state !== null && new TextEncoder().encode(JSON.stringify(state)).length > LIVE_TIMING.presenceBytes) {
      throw new RangeError(`A presence state is at most ${LIVE_TIMING.presenceBytes} bytes of JSON text`);
    }
    let mine = this.own.get(documentId);
    if (mine === undefined) {
      mine = new Map();
      this.own.set(documentId, mine);
    }
    if (state === null) {
      mine.delete(module);
    } else {
      mine.set(module, state);
    }
    const seat = this.server.seatOf(documentId, this.connection);
    if (seat !== undefined && this.statusValue === "online") {
      if (state === null) {
        seat.states.delete(module);
      } else {
        seat.states.set(module, state);
      }
      this.server.seat(documentId, seat);
    }
  }

  /**
   * Returns who else has which document of a project open.
   *
   * @param projectId - the project
   * @returns the people per document
   */
  people(projectId: string): ReadonlyMap<string, readonly LivePerson[]> {
    return this.peopleCache.get(projectId) ?? NO_PEOPLE;
  }

  /**
   * Listens for changes of who else has which document open.
   *
   * @param projectId - the project
   * @param listener - called after each change
   * @returns a function that stops listening
   */
  subscribePeople(projectId: string, listener: () => void): () => void {
    let listeners = this.peopleListeners.get(projectId);
    if (listeners === undefined) {
      listeners = new Set();
      this.peopleListeners.set(projectId, listeners);
      this.refreshPeople(projectId, false);
    }
    const set = listeners;
    const entry = (): void => listener();
    set.add(entry);
    let active = true;
    return () => {
      if (!active) {
        return;
      }
      active = false;
      set.delete(entry);
      if (set.size === 0) {
        this.peopleListeners.delete(projectId);
        this.peopleCache.delete(projectId);
      }
    };
  }

  /**
   * Opens the stream of operations of a document.
   *
   * @param projectId - the project
   * @param documentId - the document
   * @param listener - called with each event
   * @returns the stream
   */
  openStream(projectId: string, documentId: string, listener: (event: LiveStreamEvent) => void): LiveStream {
    const stream: HostStream = { documentId, listener };
    this.streams.add(stream);
    this.hold(projectId, documentId);
    let open = true;
    return {
      send: (kind, data, id, options) => {
        if (!KIND_PATTERN.test(kind)) {
          throw new RangeError(`"${kind}" is no operation kind: lower case letters, digits, dots and hyphens, starting with a letter`);
        }
        if (!open) {
          return Promise.resolve({ status: "rejected", reason: "closed" });
        }
        const record = { id: id ?? `op-${this.connection}-${this.sentCount() + 1}`, kind, data, seq: null, rejected: null } as QueuedOp["record"];
        let log = this.sentLog.get(documentId);
        if (log === undefined) {
          log = [];
          this.sentLog.set(documentId, log);
        }
        log.push(record);
        return new Promise<LiveAck>((resolve) => {
          const queued: QueuedOp = { documentId, stream, record, late: options?.late ?? false, settle: resolve };
          if (this.statusValue === "online") {
            this.answer(queued);
          } else {
            this.queue.push(queued);
          }
        });
      },
      close: () => {
        if (!open) {
          return;
        }
        open = false;
        this.streams.delete(stream);
        for (const queued of this.queue.filter((entry) => entry.stream === stream)) {
          this.queue.splice(this.queue.indexOf(queued), 1);
          queued.record.rejected = "closed";
          queued.settle({ status: "rejected", reason: "closed" });
        }
        this.release(documentId);
      },
    };
  }

  /**
   * Drops or restores the connection; see {@link FakeLive.setStatus}.
   *
   * @param status - the new state
   */
  setStatus(status: "online" | "offline"): void {
    if (this.statusValue === status) {
      return;
    }
    this.statusValue = status;
    if (status === "offline") {
      for (const documentId of this.holds.keys()) {
        this.server.unseat(documentId, this.connection);
      }
      for (const documentId of [...this.peerCache.keys()]) {
        this.peerCache.delete(documentId);
        this.notifyPeers(documentId);
      }
      for (const projectId of [...this.peopleCache.keys()]) {
        this.peopleCache.set(projectId, NO_PEOPLE);
        this.notifyPeople(projectId);
      }
    } else {
      for (const documentId of this.holds.keys()) {
        this.takeSeat(documentId);
      }
      for (const documentId of this.holds.keys()) {
        this.seatsChanged(documentId);
      }
      for (const { documentId, op } of this.missed.splice(0)) {
        this.deliver(documentId, op);
      }
      for (const queued of this.queue.splice(0)) {
        queued.late = true;
        this.answer(queued);
      }
    }
    for (const listener of [...this.statusListeners]) {
      listener();
    }
  }

  /**
   * Lets another person open a document; see {@link FakeLive.join}.
   *
   * @param person - the person
   * @param documentId - the document
   * @param options - the peer's module and state
   * @returns the peer
   */
  join(person: FakeLivePersonSeed, documentId: string, options: FakePeerOptions = {}): FakeLivePeer {
    const username = person.username ?? person.displayName.toLowerCase().replace(/\s+/g, "");
    const joined: LivePerson = Object.freeze({
      id: person.id ?? `user-${username}`,
      username,
      displayName: person.displayName,
      ...(person.agent === undefined ? {} : { participant: person.agent.connectionId, agent: person.agent }),
    });
    const connection = this.server.nextConnection();
    const seat: Seat = { connection, person: joined, host: null, states: new Map() };
    let lastModule = options.module ?? null;
    if (lastModule !== null && options.state !== undefined && options.state !== null) {
      seat.states.set(lastModule, options.state);
    }
    this.server.seat(documentId, seat);
    const server = this.server;
    let present = true;
    let ops = 0;
    return {
      connection,
      person: joined,
      move(state, module) {
        if (!present) {
          return;
        }
        const named = module ?? lastModule;
        if (named === null) {
          throw new Error("Name the module whose presence the peer publishes");
        }
        lastModule = named;
        if (state === null) {
          seat.states.delete(named);
        } else {
          seat.states.set(named, state);
        }
        server.seat(documentId, seat);
      },
      send(kind, data) {
        ops += 1;
        const ack = server.accept(documentId, connection, { id: `${connection}-op-${ops}`, kind, data, by: joined });
        if (ack.status !== "accepted") {
          throw new Error(`The fake server rejected the peer's operation: ${ack.reason}`);
        }
        return ack.seq;
      },
      leave() {
        if (!present) {
          return;
        }
        present = false;
        server.unseat(documentId, connection);
      },
    };
  }

  /**
   * Returns what this host published on a document.
   *
   * @param documentId - the document
   * @param module - the module, or the first that published when absent
   * @returns the module and state, or `null`
   */
  published(documentId: string, module?: string): { readonly module: string; readonly state: PresenceState } | null {
    const mine = this.own.get(documentId);
    if (mine === undefined) {
      return null;
    }
    const name = module ?? mine.keys().next().value;
    const state = name === undefined ? undefined : mine.get(name);
    return name === undefined || state === undefined ? null : Object.freeze({ module: name, state });
  }

  /**
   * Returns the operations this host sent on a document.
   *
   * @param documentId - the document
   * @returns the operations with their answers
   */
  sent(documentId: string): readonly FakeLiveOp[] {
    return (this.sentLog.get(documentId) ?? []).map((record) => Object.freeze({ ...record }));
  }

  /**
   * Rejects the next operation of any connection.
   *
   * @param reason - the reason
   */
  rejectNext(reason: string): void {
    this.server.rejectNext(reason);
  }

  /**
   * Tells this host's streams on a document that operations were missed, or that parts changed outside the channel.
   *
   * @param documentId - the document
   * @param keys - the parts that changed, or `undefined` when anything may have
   */
  resync(documentId: string, keys?: readonly string[]): void {
    for (const listener of [...(this.changeListeners.get(documentId) ?? [])]) {
      listener();
    }
    for (const stream of [...this.streams]) {
      if (stream.documentId === documentId) {
        stream.listener(keys === undefined ? { type: "resync" } : { type: "resync", keys });
      }
    }
  }

  /**
   * Hands a notice for this host's person to its streams on the document.
   *
   * @param documentId - the document
   * @param kind - the kind of the operation that caused it
   * @param data - the notice
   * @param by - who sent the operation
   */
  notify(documentId: string, kind: string, data: LiveJson, by: LivePerson): void {
    if (this.statusValue !== "online") {
      return;
    }
    for (const stream of [...this.streams]) {
      if (stream.documentId === documentId) {
        stream.listener({ type: "notice", kind, data, by });
      }
    }
  }

  /**
   * Returns the id of this host's person.
   *
   * @returns the id
   */
  personId(): string {
    return this.person().id;
  }

  /**
   * Hands another connection's operation to this host's streams on the document.
   *
   * @param documentId - the document
   * @param op - the operation
   */
  deliver(documentId: string, op: LiveOp): void {
    if (this.statusValue !== "online") {
      this.missed.push({ documentId, op });
      return;
    }
    for (const stream of [...this.streams]) {
      if (stream.documentId === documentId) {
        stream.listener({ type: "op", op });
      }
    }
  }

  /**
   * Refreshes the peers of a document and the people of its project after the seats changed.
   *
   * @param documentId - the document
   */
  seatsChanged(documentId: string): void {
    if (this.statusValue !== "online") {
      return;
    }
    if (this.holds.has(documentId)) {
      this.peerCache.set(documentId, peersOf(this.server.othersOn(documentId, this.connection)));
      this.notifyPeers(documentId);
    }
    for (const projectId of this.peopleListeners.keys()) {
      this.refreshPeople(projectId, true);
    }
  }

  /**
   * Counts the operations sent on every document.
   *
   * @returns the count
   */
  private sentCount(): number {
    let total = 0;
    for (const log of this.sentLog.values()) {
      total += log.length;
    }
    return total;
  }

  /**
   * Answers an operation in the next microtask, as a server would.
   *
   * @param queued - the operation
   */
  private answer(queued: QueuedOp): void {
    const ack = this.server.accept(queued.documentId, this.connection, {
      id: queued.record.id,
      kind: queued.record.kind,
      data: queued.record.data as LiveJson,
      by: this.person(),
    }, queued.late);
    if (ack.status === "accepted") {
      queued.record.seq = ack.seq;
    } else {
      queued.record.rejected = ack.reason;
    }
    queueMicrotask(() => queued.settle(ack));
  }

  /**
   * Holds a document open, taking a seat on the first hold.
   *
   * @param projectId - the project
   * @param documentId - the document
   */
  private hold(projectId: string, documentId: string): void {
    const held = this.holds.get(documentId);
    if (held !== undefined) {
      held.count += 1;
      return;
    }
    this.holds.set(documentId, { count: 1, projectId });
    if (this.statusValue === "online") {
      this.takeSeat(documentId);
      this.seatsChanged(documentId);
    }
  }

  /**
   * Releases a hold of a document, leaving it with the last one.
   *
   * @param documentId - the document
   */
  private release(documentId: string): void {
    const held = this.holds.get(documentId);
    if (held === undefined) {
      return;
    }
    held.count -= 1;
    if (held.count > 0) {
      return;
    }
    this.holds.delete(documentId);
    this.own.delete(documentId);
    this.peerCache.delete(documentId);
    this.server.unseat(documentId, this.connection);
  }

  /**
   * Takes this connection's seat on a document, with what it published.
   *
   * @param documentId - the document
   */
  private takeSeat(documentId: string): void {
    this.server.seat(documentId, {
      connection: this.connection,
      person: this.person(),
      host: this,
      states: new Map(this.own.get(documentId) ?? []),
    });
  }

  /**
   * Recomputes who else has which document open, for a project.
   *
   * @param projectId - the project
   * @param notify - whether to tell the listeners when it changed
   */
  private refreshPeople(projectId: string, notify: boolean): void {
    if (this.statusValue !== "online") {
      return;
    }
    const me = this.person().id;
    const next = new Map<string, readonly LivePerson[]>();
    for (const [documentId, seats] of this.server.tables()) {
      const people = new Map<string, LivePerson>();
      for (const seat of seats.values()) {
        const project = seat.host?.holds.get(documentId)?.projectId ?? projectId;
        if (seat.person.id !== me && project === projectId) {
          people.set(seat.person.id, seat.person);
        }
      }
      if (people.size > 0) {
        next.set(documentId, Object.freeze([...people.values()].sort((left, right) => left.displayName.localeCompare(right.displayName))));
      }
    }
    const before = this.peopleCache.get(projectId);
    if (before !== undefined && samePeople(before, next)) {
      return;
    }
    this.peopleCache.set(projectId, next.size === 0 ? NO_PEOPLE : next);
    if (notify) {
      this.notifyPeople(projectId);
    }
  }

  /**
   * Calls the peer listeners of a document.
   *
   * @param documentId - the document
   */
  private notifyPeers(documentId: string): void {
    for (const listener of [...(this.peerListeners.get(documentId) ?? [])]) {
      listener();
    }
  }

  /**
   * Calls the people listeners of a project.
   *
   * @param projectId - the project
   */
  private notifyPeople(projectId: string): void {
    for (const listener of [...(this.peopleListeners.get(projectId) ?? [])]) {
      listener();
    }
  }
}

/**
 * Tells whether two maps of people per document name the same people.
 *
 * @param left - one map
 * @param right - the other map
 * @returns `true` when they are equal
 */
function samePeople(left: ReadonlyMap<string, readonly LivePerson[]>, right: ReadonlyMap<string, readonly LivePerson[]>): boolean {
  if (left.size !== right.size) {
    return false;
  }
  for (const [documentId, people] of left) {
    const other = right.get(documentId);
    if (other === undefined || other.length !== people.length || other.some((person, index) => person.id !== people[index]?.id)) {
      return false;
    }
  }
  return true;
}
