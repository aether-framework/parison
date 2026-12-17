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
 * The client of the server's live channel: one WebSocket per tab that carries presence and the ordered operations of
 * the documents open in it, and that reconnects, subscribes again and catches up after a drop.
 *
 * @packageDocumentation
 */

import type { AgentReference } from "../contracts/agents.ts";
import type { HostClock } from "../contracts/host.ts";
import type {
  LiveAck,
  LiveCommentChange,
  LiveHost,
  LiveJson,
  LiveOp,
  LivePeer,
  LivePerson,
  LiveStatus,
  LiveStream,
  LiveStreamEvent,
  PresenceState,
} from "../contracts/live.ts";
import { stableId } from "../define/ids.ts";

/** The WebSocket subprotocol of the channel's protocol version 1. */
export const LIVE_PROTOCOL = "parison.live.1";

/** The close code with which the server ends a connection whose session ended. */
export const LIVE_SESSION_ENDED = 4401;

/**
 * The timing and limits of the live channel client.
 */
export const LIVE_TIMING = Object.freeze({
  /** The shortest time between two presence messages for one document and module. */
  presenceMs: 50,
  /** The heartbeat interval until the server names its own. */
  heartbeatMs: 20_000,
  /** How long past a heartbeat the client waits for any message before it takes the connection for dead. */
  heartbeatGraceMs: 10_000,
  /** How long the connection stays open after the last subscription ended. */
  lingerMs: 30_000,
  /** How long operations wait for a connection before they settle without it. */
  offlineLimitMs: 120_000,
  /** The waits before the attempts to reconnect, the last one repeating; each varies by a fifth either way. */
  backoffMs: Object.freeze([500, 1_000, 2_000, 4_000, 8_000, 15_000]),
  /** How long a connection must stay up before the waits start from the first again. */
  healthyMs: 10_000,
  /** How many attempts in a row may fail before the channel asks the server whether it would be admitted. */
  failuresBeforeAdmission: 2,
  /** The largest presence state, in bytes of JSON text. */
  presenceBytes: 4_096,
  /** The largest operation content, in bytes of JSON text. */
  opBytes: 32_768,
  /** How many operations of one document may be on their way to the server at once; the others wait for an answer. */
  opsOnWay: 32,
  /** The same once the server was busy, until nothing waits any more: what follows a busy answer travels in vain. */
  opsOnWayBusy: 4,
  /** How many operations a closing stream still hands over at once, within the frames the server takes in a burst. */
  opsOnLeave: 200,
  /** The waits before operations go out again after a busy answer, the last one repeating until one is accepted. */
  busyMs: Object.freeze([500, 1_000, 2_000, 4_000]),
  /** How long a busy server may take no operation of a document before the person hears that saving waits. */
  savingWaitsMs: 5_000,
});

/** What an operation kind looks like. */
const KIND_PATTERN = /^[a-z][a-z0-9.-]{0,63}$/;

/**
 * The part of a browser WebSocket the channel uses, so tests can hand in a fake.
 */
export interface LiveSocket {
  /**
   * Sends a text frame.
   *
   * @param data - the text
   */
  send(data: string): void;
  /**
   * Closes the connection.
   *
   * @param code - the close code
   * @param reason - the close reason
   */
  close(code?: number, reason?: string): void;
}

/**
 * What a socket reports to the channel.
 */
export interface LiveSocketEvents {
  /**
   * Called with each frame received.
   *
   * @param data - the frame's data
   */
  message(data: unknown): void;
  /**
   * Called once the connection is closed, whatever closed it, a failed opening included.
   *
   * @param code - the close code
   */
  close(code: number): void;
}

/**
 * What {@link createLiveChannel} talks to.
 */
export interface LiveChannelOptions {
  /**
   * Returns the address to connect to, with the CSRF token in it.
   *
   * @returns the address, or `null` when no connection can be opened now; the channel tries again later
   */
  readonly url: () => string | null;
  /**
   * Opens a WebSocket that reports its frames and its close to the given events.
   *
   * @param url - the address
   * @param protocol - the subprotocol to ask for
   * @param events - what to report to
   * @returns the socket
   */
  readonly open: (url: string, protocol: string, events: LiveSocketEvents) => LiveSocket;
  /** The clock for heartbeats, throttling and reconnects. */
  readonly clock: HostClock;
  /**
   * Returns a number in [0, 1) that spreads the reconnects of many tabs.
   *
   * @defaultValue `Math.random`
   */
  readonly random?: () => number;
  /**
   * Called when the session ended; the channel stops reconnecting until {@link LiveChannel.wake}.
   */
  readonly sessionEnded?: () => void;
  /**
   * Asks the server whether a handshake would be admitted, because a browser does not tell why one failed.
   *
   * @remarks
   * The channel asks after {@link LIVE_TIMING} `failuresBeforeAdmission` attempts in a row ended without a welcome,
   * and after the server closed with {@link LIVE_SESSION_ENDED}: `401` ends the session, `403` stops the channel
   * until {@link LiveChannel.wake}, `204` reconnects at once after a session-ended close (the session id changed with
   * a new sign-in), anything else goes on waiting.
   *
   * @returns the HTTP status of `GET /api/v1/live/admission`, or `null` when it could not be asked
   * @defaultValue never asks: a failed handshake is retried, and a session-ended close ends the session
   */
  readonly admission?: () => Promise<number | null>;
  /**
   * Called when the server says what the person may do with an open document now, because the rules that decide it
   * changed (a role, a module or scope rule, a folder's access) or the periodic check found it changed.
   *
   * @remarks
   * The shell reads the person's finer access again (which modules, columns or layers they may change), so an editor
   * turns read-only where it must without dropping what was typed. A document the person lost is not announced here;
   * its streams hear `refused` as before.
   *
   * @param projectId - the project of the document
   * @param documentId - the document
   * @param access - `read` or `change`
   * @defaultValue nothing is told
   */
  readonly accessChanged?: (projectId: string, documentId: string, access: "read" | "change") => void;
  /**
   * Called when the server says the suggestions agents left on a document changed: one was proposed, accepted,
   * rejected or cleared, or open ones turned stale because their base changed.
   *
   * @remarks
   * The message carries no suggestion, only where they changed; the shell reads them again over REST. It reaches the
   * subscribers of the document and the watchers of the project, so a project inbox hears about every document of the
   * project it watches. A proposed creation of a document has no document yet and is told with `null`.
   *
   * @param projectId - the project
   * @param documentId - the document whose suggestions changed, or `null` for a proposed creation
   * @defaultValue nothing is told
   */
  readonly suggestionsChanged?: (projectId: string, documentId: string | null) => void;
}

/**
 * The live channel client: the host's {@link LiveHost}, and the controls the shell keeps.
 */
export interface LiveChannel extends LiveHost {
  /**
   * Whether the changes of a document wait because the server has been too busy to take them for a while. They are
   * kept and go out again by themselves; the shell says so beside the document.
   *
   * @param documentId - the document
   * @returns whether saving waits; `false` again once nothing waits any more
   */
  savingWaits(documentId: string): boolean;
  /**
   * Listens for changes of {@link LiveChannel.savingWaits} on any document, without holding one open.
   *
   * @param listener - called after each change
   * @returns a function that stops listening
   */
  subscribeSavingWaits(listener: () => void): () => void;
  /** Reconnects at once if the connection is down, as when the browser comes back online or after a new sign-in. */
  wake(): void;
  /** Closes the connection for good; waiting operations settle as for a closed stream. */
  dispose(): void;
}

/**
 * The channel's state of one document.
 */
interface DocumentEntry {
  /** The project of the document. */
  readonly projectId: string;
  /** The listeners of the peers, each holding the document open. */
  readonly peerListeners: Set<() => void>;
  /** The listeners of the comments, each holding the document open. */
  readonly commentListeners: Set<(change: LiveCommentChange | null) => void>;
  /** The listeners of changes outside the channel, each holding the document open. */
  readonly changeListeners: Set<() => void>;
  /** The open streams, each holding the document open. */
  readonly streams: Set<StreamEntry>;
  /** The other connections on the document, by connection id. */
  readonly peerMap: Map<string, LivePeer>;
  /** The other connections on the document, sorted; the same array until they change. */
  peers: readonly LivePeer[];
  /** The stream's epoch as the server last named it, or `null` before the first subscription. */
  epoch: string | null;
  /** The last sequence number seen in the epoch. */
  seq: number;
  /** Whether the current subscription asked to catch up from a known sequence number. */
  catchingUp: boolean;
  /** Whether the server confirmed the subscription on the current connection. */
  subscribed: boolean;
  /** Whether the server refused the document. */
  refused: boolean;
  /**
   * The number its operations go out under. The server refuses every later operation of a run in which it was busy for
   * one, so none lands before an earlier one; the next run starts again from the first that waits.
   */
  run: number;
  /** How many operations went out on this connection and are not answered. */
  onWay: number;
  /** Whether the server was busy in this run, so nothing more goes out in it. */
  busy: boolean;
  /** Whether the server was busy since the last time nothing waited. */
  slow: boolean;
  /** How many runs in a row ended busy without an accepted operation. */
  pauses: number;
  /** Cancels the timer that starts the next run, or `null`. */
  resume: (() => void) | null;
  /** Whether the person is told that saving waits for a busy server. */
  savingWaits: boolean;
  /** Cancels the timer until the person is told that saving waits, or `null`. */
  patience: (() => void) | null;
}

/**
 * One open stream.
 */
interface StreamEntry {
  /** The listener. */
  readonly listener: (event: LiveStreamEvent) => void;
}

/**
 * An operation waiting for the server's answer.
 */
interface PendingOp {
  /** The document. */
  readonly documentId: string;
  /** The stream that sent it. */
  readonly stream: StreamEntry;
  /** The frame to send, ready as text but for the run in front, and whether it is late. */
  readonly frame: string;
  /** Whether it went out on this connection and is not answered. */
  onWay: boolean;
  /** Whether it was handed to a socket and not refused since, so the server may have applied it. */
  sent: boolean;
  /** Whether the sender named its id, so the server knows it for good and a repeat is harmless at any time. */
  readonly repeatable: boolean;
  /** Whether it was made before the document was subscribed last, or the sender says so, and may meet newer changes. */
  late: boolean;
  /** Settles the promise. */
  readonly settle: (ack: LiveAck) => void;
}

/**
 * What one module published on one document.
 */
interface OwnPresence {
  /** The document. */
  readonly documentId: string;
  /** The module. */
  readonly module: string;
  /** The state, or `null` for none. */
  state: PresenceState | null;
  /** When it was last sent, or `null` if not since the last subscription. */
  sentAt: number | null;
  /** Whether a change waits to be sent. */
  dirty: boolean;
  /** Cancels the timer of the trailing send, or `null`. */
  timer: (() => void) | null;
}

/**
 * The channel's state of one watched project.
 */
interface ProjectEntry {
  /** The listeners. */
  readonly listeners: Set<() => void>;
  /** The people per document. */
  people: ReadonlyMap<string, readonly LivePerson[]>;
}

/** No peers. */
const NO_PEERS: readonly LivePeer[] = Object.freeze([]);

/** No people. */
const NO_PEOPLE: ReadonlyMap<string, readonly LivePerson[]> = new Map();

/** No presence states. */
const NO_STATES: Readonly<Record<string, PresenceState>> = Object.freeze({});

/**
 * Measures text as UTF-8 bytes.
 *
 * @param text - the text
 * @returns its length in UTF-8 bytes
 */
function utf8Length(text: string): number {
  return new TextEncoder().encode(text).length;
}

/**
 * Reads an object field as a string.
 *
 * @param value - the object
 * @param key - the field
 * @returns the string, or `null` when the field is no string
 */
function text(value: Record<string, unknown>, key: string): string | null {
  const field = value[key];
  return typeof field === "string" ? field : null;
}

/**
 * Reads an object field as a whole number of at least zero.
 *
 * @param value - the object
 * @param key - the field
 * @returns the number, or `null` when the field is no such number
 */
function count(value: Record<string, unknown>, key: string): number | null {
  const field = value[key];
  return typeof field === "number" && Number.isSafeInteger(field) && field >= 0 ? field : null;
}

/**
 * Tells whether a value is a plain JSON object.
 *
 * @param value - the value
 * @returns `true` for an object that is no array
 */
function isRecord(value: unknown): value is Record<string, unknown> {
  return typeof value === "object" && value !== null && !Array.isArray(value);
}

/**
 * Reads the agent a participant acts through from the server's JSON.
 *
 * @param value - the JSON value
 * @returns the agent, or `null` when it is missing or malformed
 */
function agentOf(value: unknown): AgentReference | null {
  if (!isRecord(value)) {
    return null;
  }
  const connectionId = text(value, "connectionId");
  const name = text(value, "name");
  const personId = text(value, "personId");
  const personName = text(value, "personName");
  const ownParticipant = value["ownParticipant"];
  if (connectionId === null || name === null || personId === null || personName === null || typeof ownParticipant !== "boolean") {
    return null;
  }
  return Object.freeze({ connectionId, name, ownParticipant, personId, personName });
}

/**
 * Reads a participant from the server's JSON: a person, or an agent acting for one.
 *
 * @remarks
 * `id`, `username` and `displayName` always name the person. An agent adds `participant`, its connection id, and
 * `agent`; a participant that names one without the other, or an agent whose person is not `id`, is malformed, so an
 * agent is never read as its person's own tab.
 *
 * @param value - the JSON value
 * @returns the participant, or `null` when it is malformed
 */
function personOf(value: unknown): LivePerson | null {
  if (!isRecord(value)) {
    return null;
  }
  const id = text(value, "id");
  const username = text(value, "username");
  const displayName = text(value, "displayName");
  if (id === null || username === null || displayName === null) {
    return null;
  }
  if (value["participant"] === undefined && value["agent"] === undefined) {
    return Object.freeze({ id, username, displayName });
  }
  const participant = text(value, "participant");
  const agent = agentOf(value["agent"]);
  if (participant === null || agent === null || agent.connectionId !== participant || agent.personId !== id) {
    return null;
  }
  return Object.freeze({ id, username, displayName, participant, agent });
}

/**
 * Reads one peer from the server's JSON.
 *
 * @param value - the JSON value
 * @returns the peer, or `null` when it is malformed
 */
function peerOf(value: unknown): LivePeer | null {
  if (!isRecord(value)) {
    return null;
  }
  const connection = text(value, "connection");
  const person = personOf(value["person"]);
  if (connection === null || person === null) {
    return null;
  }
  const states: Record<string, PresenceState> = {};
  const given = value["states"];
  if (isRecord(given)) {
    for (const [module, state] of Object.entries(given)) {
      if (isRecord(state)) {
        states[module] = state as PresenceState;
      }
    }
  }
  return Object.freeze({ connection, person, states: Object.keys(states).length === 0 ? NO_STATES : Object.freeze(states) });
}

/**
 * Sorts peers by display name and then connection.
 *
 * @param peers - the peers
 * @returns a new frozen array, or the shared empty one
 */
function sortedPeers(peers: Iterable<LivePeer>): readonly LivePeer[] {
  const list = [...peers];
  if (list.length === 0) {
    return NO_PEERS;
  }
  list.sort((left, right) =>
    left.person.displayName.localeCompare(right.person.displayName) || (left.connection < right.connection ? -1 : left.connection > right.connection ? 1 : 0));
  return Object.freeze(list);
}

/**
 * Creates the live channel client.
 *
 * @remarks
 * - The connection opens with the first subscription and closes {@link LIVE_TIMING} `lingerMs` after the last one.
 * - After a drop it reconnects with growing waits; the waits start from the first again only once a connection stayed
 *   up for `healthyMs`, so a server that keeps closing right after the welcome is not hammered. After failed
 *   handshakes it asks `admission` whether the session ended.
 * - It subscribes every open document again with the last sequence number it saw, and the server sends what was
 *   missed. When it cannot, the streams hear `resync`.
 * - An operation that never reached a socket is sent after the subscription. One that did is sent again only on a
 *   successful catch-up, where the server still knows its id; otherwise it settles as `unknown`, so it is never
 *   applied twice.
 * - The status is `offline` from the drop until the server welcomed the new connection; peers are empty meanwhile,
 *   because they are not current.
 * - Presence is kept and sent per document and module, at most every `presenceMs`; the last state always arrives.
 *   The server sends the peers in full with the subscription and then only what changed.
 *
 * @example
 * ```ts
 * const live = createLiveChannel({
 *   url: () => liveUrl(window.location, csrfToken()),
 *   open: (url, protocol, events) => {
 *     const socket = new WebSocket(url, protocol);
 *     socket.onmessage = (event) => events.message(event.data);
 *     socket.onclose = (event) => events.close(event.code);
 *     return socket;
 *   },
 *   clock,
 *   sessionEnded: () => signalUnauthorized(),
 *   admission: async () => (await fetch("/api/v1/live/admission")).status,
 * });
 * const stop = live.subscribePeers(projectId, documentId, () => render(live.peers(projectId, documentId)));
 * ```
 *
 * @param options - what the channel talks to
 * @returns the channel
 */
export function createLiveChannel(options: LiveChannelOptions): LiveChannel {
  const clock = options.clock;
  const random = options.random ?? Math.random;
  const documents = new Map<string, DocumentEntry>();
  const projects = new Map<string, ProjectEntry>();
  const own = new Map<string, OwnPresence>();
  const pending = new Map<string, PendingOp>();
  const statusListeners = new Set<() => void>();
  const savingWaitsListeners = new Set<() => void>();
  /** The documents closed while saving waited, until one of their operations is taken: what waited still does. */
  const leftWaiting = new Set<string>();
  let status: LiveStatus = "idle";
  let socket: LiveSocket | null = null;
  let welcomed = false;
  let everOnline = false;
  let stopped = false;
  let disposed = false;
  let attempt = 0;
  let failures = 0;
  let asking = false;
  let heartbeatMs: number = LIVE_TIMING.heartbeatMs;
  let lastReceived = 0;
  let reconnectTimer: (() => void) | null = null;
  let heartbeatTimer: (() => void) | null = null;
  let lingerTimer: (() => void) | null = null;
  let offlineTimer: (() => void) | null = null;
  let healthyTimer: (() => void) | null = null;

  const ownKey = (documentId: string, module: string): string => `${documentId}\n${module}`;

  const setStatus = (next: LiveStatus): void => {
    if (status === next) {
      return;
    }
    status = next;
    for (const listener of [...statusListeners]) {
      listener();
    }
  };

  const interested = (): boolean => {
    for (const entry of documents.values()) {
      if (entry.peerListeners.size > 0 || entry.commentListeners.size > 0 || entry.changeListeners.size > 0 || entry.streams.size > 0) {
        return true;
      }
    }
    for (const entry of projects.values()) {
      if (entry.listeners.size > 0) {
        return true;
      }
    }
    return false;
  };

  const send = (message: Record<string, unknown>): void => {
    if (socket !== null && welcomed) {
      socket.send(JSON.stringify(message));
    }
  };

  const notifyPeers = (entry: DocumentEntry): void => {
    for (const listener of [...entry.peerListeners]) {
      listener();
    }
  };

  const setPeers = (entry: DocumentEntry): void => {
    entry.peers = sortedPeers(entry.peerMap.values());
    notifyPeers(entry);
  };

  const clearPeers = (entry: DocumentEntry): void => {
    if (entry.peerMap.size > 0 || entry.peers !== NO_PEERS) {
      entry.peerMap.clear();
      entry.peers = NO_PEERS;
      notifyPeers(entry);
    }
  };

  const notifyProject = (entry: ProjectEntry): void => {
    for (const listener of [...entry.listeners]) {
      listener();
    }
  };

  const emit = (entry: DocumentEntry, event: LiveStreamEvent): void => {
    for (const stream of [...entry.streams]) {
      stream.listener(event);
    }
  };

  /**
   * Notes that an operation is no longer on its way.
   *
   * @param op - the operation
   */
  const arrived = (op: PendingOp): void => {
    const entry = documents.get(op.documentId);
    if (op.onWay && entry !== undefined) {
      entry.onWay -= 1;
    }
    op.onWay = false;
  };

  /**
   * Notes whether the person is told that saving a document waits.
   *
   * @param entry - the state of the document
   * @param waits - whether saving waits
   */
  const setSavingWaits = (entry: DocumentEntry, waits: boolean): void => {
    entry.patience?.();
    entry.patience = null;
    if (entry.savingWaits !== waits) {
      entry.savingWaits = waits;
      for (const listener of [...savingWaitsListeners]) {
        listener();
      }
    }
  };

  /**
   * Waits from now on for the server to take an operation of a document, before the person hears that saving waits.
   *
   * @param entry - the state of the document
   */
  const startPatience = (entry: DocumentEntry): void => {
    entry.patience?.();
    entry.patience = clock.schedule(() => setSavingWaits(entry, true), LIVE_TIMING.savingWaitsMs);
  };

  /**
   * Sends what waits on a document, in order, as far as the server takes it now. After a busy answer nothing goes out
   * until everything sent was answered and a pause went by; then a new run starts from the first that waits.
   *
   * @param documentId - the document
   * @param entry - its state
   */
  const sendWaiting = (documentId: string, entry: DocumentEntry): void => {
    if (socket === null || !welcomed || !entry.subscribed) {
      return;
    }
    if (entry.busy) {
      if (entry.onWay === 0 && entry.resume === null) {
        entry.resume = clock.schedule(() => {
          startRun(entry);
          sendWaiting(documentId, entry);
        }, LIVE_TIMING.busyMs[Math.min(entry.pauses, LIVE_TIMING.busyMs.length - 1)] ?? 0);
        entry.pauses += 1;
      }
      return;
    }
    for (const op of pending.values()) {
      if (entry.onWay >= (entry.slow ? LIVE_TIMING.opsOnWayBusy : LIVE_TIMING.opsOnWay)) {
        return;
      }
      if (op.documentId === documentId && !op.onWay) {
        op.sent = true;
        op.onWay = true;
        entry.onWay += 1;
        socket.send(`{"t":"op","run":${String(entry.run)},${op.late ? '"late":true,' : ""}${op.frame}`);
      }
    }
    entry.slow = entry.slow && entry.onWay > 0;
    if (!entry.slow) {
      setSavingWaits(entry, false);
    }
  };

  /**
   * Hands the server what a closing stream still has, in order and without waiting for answers: nobody is there to
   * send it later. After a busy answer it goes out under a new run, also what is on its way, as the server refuses the
   * rest of the old one.
   *
   * @param stream - the stream that closes
   * @param entry - the state of its document
   */
  const handOver = (stream: StreamEntry, entry: DocumentEntry): void => {
    if (socket === null || !welcomed || !entry.subscribed) {
      return;
    }
    const again = entry.busy;
    const mine = [...pending.values()].filter((op) => op.stream === stream && (again || !op.onWay));
    if (mine.length === 0) {
      return;
    }
    if (again) {
      startRun(entry);
    }
    for (const op of mine.slice(0, Math.max(0, LIVE_TIMING.opsOnLeave - (again ? 0 : entry.onWay)))) {
      op.sent = true;
      socket.send(`{"t":"op","run":${String(entry.run)},${op.late ? '"late":true,' : ""}${op.frame}`);
    }
  };

  /**
   * Starts a new run on a document.
   *
   * @param entry - its state
   */
  const startRun = (entry: DocumentEntry): void => {
    entry.resume?.();
    entry.resume = null;
    entry.busy = false;
    entry.run += 1;
  };

  /**
   * Settles waiting operations: one that reached a socket may have been applied, so it becomes `unknown`.
   *
   * @param reason - the reason an operation that never reached a socket is rejected with
   * @param filter - picks the operations to settle
   */
  const settlePending = (reason: string, filter: (op: PendingOp) => boolean): void => {
    for (const [id, op] of [...pending]) {
      if (filter(op)) {
        arrived(op);
        pending.delete(id);
        op.settle(op.sent ? { status: "unknown" } : { status: "rejected", reason });
      }
    }
  };

  const subscribeMessage = (documentId: string, entry: DocumentEntry): Record<string, unknown> => {
    entry.catchingUp = entry.epoch !== null;
    return {
      t: "sub",
      project: entry.projectId,
      doc: documentId,
      ...(entry.epoch === null ? {} : { since: entry.seq, epoch: entry.epoch }),
    };
  };

  const flushPresence = (key: string): void => {
    const mine = own.get(key);
    const entry = mine === undefined ? undefined : documents.get(mine.documentId);
    if (mine === undefined || entry === undefined || !entry.subscribed || !mine.dirty) {
      return;
    }
    const now = clock.now();
    if (mine.sentAt !== null && now - mine.sentAt < LIVE_TIMING.presenceMs) {
      if (mine.timer === null) {
        mine.timer = clock.schedule(() => {
          mine.timer = null;
          flushPresence(key);
        }, LIVE_TIMING.presenceMs - (now - mine.sentAt));
      }
      return;
    }
    mine.dirty = false;
    mine.sentAt = now;
    send({ t: "presence", doc: mine.documentId, module: mine.module, state: mine.state });
    if (mine.state === null) {
      own.delete(key);
    }
  };

  const scheduleHeartbeat = (): void => {
    heartbeatTimer?.();
    heartbeatTimer = clock.schedule(() => {
      heartbeatTimer = null;
      if (socket === null) {
        return;
      }
      if (clock.now() - lastReceived > heartbeatMs + LIVE_TIMING.heartbeatGraceMs) {
        const dead = socket;
        closed(4408);
        dead.close(4408, "no heartbeat");
        return;
      }
      send({ t: "ping" });
      scheduleHeartbeat();
    }, heartbeatMs);
  };

  const scheduleReconnect = (): void => {
    if (reconnectTimer !== null || stopped || disposed) {
      return;
    }
    const steps = LIVE_TIMING.backoffMs;
    const base = steps[Math.min(attempt, steps.length - 1)] ?? 15_000;
    attempt += 1;
    reconnectTimer = clock.schedule(() => {
      reconnectTimer = null;
      connect();
    }, Math.round(base * (0.8 + 0.4 * random())));
  };

  const endSession = (): void => {
    stopped = true;
    reconnectTimer?.();
    reconnectTimer = null;
    options.sessionEnded?.();
  };

  /**
   * Asks the server why connections fail, and acts on the answer.
   *
   * @param afterSessionEnded - whether the server closed because the session ended
   */
  const askAdmission = (afterSessionEnded: boolean): void => {
    const admission = options.admission;
    if (admission === undefined) {
      if (afterSessionEnded) {
        endSession();
      } else {
        scheduleReconnect();
      }
      return;
    }
    if (asking) {
      return;
    }
    asking = true;
    void admission().then(
      (answer) => answer,
      () => null,
    ).then((answer) => {
      asking = false;
      if (disposed || stopped) {
        return;
      }
      if (answer === 401) {
        endSession();
      } else if (answer === 403) {
        stopped = true;
      } else if (answer === 204 && afterSessionEnded) {
        attempt = 0;
        connect();
      } else {
        scheduleReconnect();
      }
    });
  };

  const startOfflineLimit = (): void => {
    if (offlineTimer !== null || pending.size === 0) {
      return;
    }
    offlineTimer = clock.schedule(() => {
      offlineTimer = null;
      if (status !== "online") {
        settlePending("offline", () => true);
      }
    }, LIVE_TIMING.offlineLimitMs);
  };

  const closed = (code: number): void => {
    const hadWelcome = welcomed;
    socket = null;
    welcomed = false;
    heartbeatTimer?.();
    heartbeatTimer = null;
    lingerTimer?.();
    lingerTimer = null;
    healthyTimer?.();
    healthyTimer = null;
    for (const entry of documents.values()) {
      entry.subscribed = false;
      clearPeers(entry);
    }
    for (const entry of projects.values()) {
      if (entry.people !== NO_PEOPLE) {
        entry.people = NO_PEOPLE;
        notifyProject(entry);
      }
    }
    for (const mine of own.values()) {
      mine.timer?.();
      mine.timer = null;
      mine.sentAt = null;
      mine.dirty = true;
    }
    if (disposed) {
      return;
    }
    if (!interested() && code !== LIVE_SESSION_ENDED) {
      setStatus("idle");
      return;
    }
    setStatus(everOnline ? "offline" : "connecting");
    startOfflineLimit();
    if (code === LIVE_SESSION_ENDED) {
      askAdmission(true);
      return;
    }
    failures = hadWelcome ? 0 : failures + 1;
    if (failures >= LIVE_TIMING.failuresBeforeAdmission) {
      failures = 0;
      askAdmission(false);
      return;
    }
    scheduleReconnect();
  };

  const welcome = (message: Record<string, unknown>): void => {
    welcomed = true;
    everOnline = true;
    failures = 0;
    const named = count(message, "heartbeatMs");
    heartbeatMs = named !== null && named >= 1_000 ? named : LIVE_TIMING.heartbeatMs;
    offlineTimer?.();
    offlineTimer = null;
    // The waits start over only once this connection proved itself, not on the welcome alone.
    const proven = socket;
    healthyTimer?.();
    healthyTimer = clock.schedule(() => {
      healthyTimer = null;
      if (socket === proven && welcomed) {
        attempt = 0;
      }
    }, LIVE_TIMING.healthyMs);
    setStatus("online");
    for (const [documentId, entry] of documents) {
      if (entry.peerListeners.size > 0 || entry.commentListeners.size > 0 || entry.changeListeners.size > 0 || entry.streams.size > 0) {
        entry.refused = false;
        send(subscribeMessage(documentId, entry));
      }
    }
    for (const [projectId, entry] of projects) {
      if (entry.listeners.size > 0) {
        send({ t: "watch", project: projectId });
      }
    }
    scheduleHeartbeat();
  };

  const subscribed = (documentId: string, entry: DocumentEntry, message: Record<string, unknown>): void => {
    const epoch = text(message, "epoch");
    const seq = count(message, "seq") ?? 0;
    const resync = message["resync"] === true;
    const known = entry.epoch !== null;
    const caughtUp = entry.catchingUp && !resync;
    entry.subscribed = true;
    entry.epoch = epoch;
    if (!caughtUp) {
      entry.seq = seq;
    }
    entry.peerMap.clear();
    if (Array.isArray(message["peers"])) {
      for (const item of message["peers"]) {
        const peer = peerOf(item);
        if (peer !== null) {
          entry.peerMap.set(peer.connection, peer);
        }
      }
    }
    setPeers(entry);
    if (!caughtUp) {
      // Without a catch-up the server may no longer know the ids of operations it already applied, but for those it
      // stores: they are sent again below, in their place before the ones that never went out.
      settlePending("resync", (op) => op.documentId === documentId && op.sent && !op.repeatable);
    }
    if (resync && known) {
      emit(entry, { type: "resync" });
    }
    // Changes of comments are not kept for catch-up: whoever listens reads them again. That holds for the first
    // subscription too, since a listener's first read may have answered before the subscription stood.
    for (const listener of [...entry.commentListeners]) {
      listener(null);
    }
    // A save made while the subscription did not stand is heard of nowhere else.
    for (const listener of [...entry.changeListeners]) {
      listener();
    }
    for (const [key, mine] of own) {
      if (mine.documentId === documentId) {
        mine.dirty = true;
        flushPresence(key);
      }
    }
    // Whatever was on its way went with the last connection; everything that waits goes out again, in order.
    for (const op of pending.values()) {
      if (op.documentId === documentId) {
        op.onWay = false;
        op.late = true;
      }
    }
    entry.onWay = 0;
    entry.pauses = 0;
    startRun(entry);
    sendWaiting(documentId, entry);
  };

  const operation = (entry: DocumentEntry, message: Record<string, unknown>): void => {
    const seq = count(message, "seq");
    const id = text(message, "id");
    const kind = text(message, "kind");
    const by = personOf(message["by"]);
    if (seq === null || id === null || kind === null || by === null || seq <= entry.seq) {
      return;
    }
    entry.seq = seq;
    const waiting = pending.get(id);
    // `again`: the server no longer has at hand what the answer had said. The operation was sent again after the
    // reconnect and waits for that answer; what it did is shown as any other's, so what came after it lies on top.
    if (waiting !== undefined && message["again"] !== true) {
      // A catch-up after a reconnect brings back an operation of this tab whose answer was lost with the connection.
      arrived(waiting);
      pending.delete(id);
      // What that answer had said comes with it, as `echo`.
      const echo = message["echo"];
      waiting.settle(echo === undefined ? { status: "accepted", seq } : { status: "accepted", seq, data: echo as LiveJson });
      sendWaiting(waiting.documentId, entry);
      return;
    }
    const op: LiveOp = Object.freeze({ seq, id, kind, data: (message["data"] ?? null) as LiveJson, by });
    emit(entry, { type: "op", op });
  };

  const presence = (entry: DocumentEntry, message: Record<string, unknown>): void => {
    const left = message["left"];
    if (Array.isArray(left)) {
      for (const connection of left) {
        if (typeof connection === "string") {
          entry.peerMap.delete(connection);
        }
      }
    }
    if (Array.isArray(message["peers"])) {
      for (const item of message["peers"]) {
        const peer = peerOf(item);
        if (peer !== null) {
          entry.peerMap.set(peer.connection, peer);
        }
      }
    }
    setPeers(entry);
  };

  const refused = (message: Record<string, unknown>): void => {
    const documentId = text(message, "doc");
    if (documentId !== null) {
      const entry = documents.get(documentId);
      if (entry === undefined) {
        return;
      }
      entry.refused = true;
      entry.subscribed = false;
      entry.epoch = null;
      entry.seq = 0;
      clearPeers(entry);
      settlePending("not-found", (op) => op.documentId === documentId);
      setSavingWaits(entry, false);
      emit(entry, { type: "refused" });
      return;
    }
    const projectId = text(message, "project");
    const project = projectId === null ? undefined : projects.get(projectId);
    if (project !== undefined && project.people !== NO_PEOPLE) {
      project.people = NO_PEOPLE;
      notifyProject(project);
    }
  };

  const overview = (message: Record<string, unknown>): void => {
    const projectId = text(message, "project");
    const project = projectId === null ? undefined : projects.get(projectId);
    if (project === undefined) {
      return;
    }
    const people = new Map<string, readonly LivePerson[]>();
    const listed = message["documents"];
    if (Array.isArray(listed)) {
      for (const item of listed) {
        if (!isRecord(item)) {
          continue;
        }
        const documentId = text(item, "doc");
        const named = Array.isArray(item["people"]) ? item["people"].map(personOf).filter((person): person is LivePerson => person !== null) : [];
        if (documentId !== null && named.length > 0) {
          named.sort((left, right) => left.displayName.localeCompare(right.displayName) || (left.id < right.id ? -1 : 1));
          people.set(documentId, Object.freeze(named));
        }
      }
    }
    project.people = people.size === 0 ? NO_PEOPLE : people;
    notifyProject(project);
  };

  const receive = (data: unknown): void => {
    lastReceived = clock.now();
    if (typeof data !== "string") {
      return;
    }
    let message: unknown;
    try {
      message = JSON.parse(data);
    } catch {
      return;
    }
    if (!isRecord(message)) {
      return;
    }
    const type = text(message, "t");
    if (type === "welcome") {
      welcome(message);
      return;
    }
    if (!welcomed) {
      return;
    }
    const documentId = text(message, "doc");
    const entry = documentId === null ? undefined : documents.get(documentId);
    switch (type) {
      case "subscribed":
        if (entry !== undefined && documentId !== null) {
          subscribed(documentId, entry, message);
        }
        break;
      case "op":
        if (entry !== undefined) {
          operation(entry, message);
        }
        break;
      case "ack": {
        const id = text(message, "id");
        const seq = count(message, "seq");
        const waiting = id === null ? undefined : pending.get(id);
        if (id !== null && seq !== null && waiting !== undefined) {
          arrived(waiting);
          pending.delete(id);
          if (entry !== undefined && seq > entry.seq) {
            entry.seq = seq;
          }
          const data = message["data"];
          waiting.settle({ status: "accepted", seq, ...(data === undefined ? {} : { data: data as LiveJson }), ...(message["repeated"] === true ? { repeated: true } : {}) });
          if (entry !== undefined) {
            entry.pauses = 0;
            if (entry.patience !== null) {
              startPatience(entry);
            }
            sendWaiting(waiting.documentId, entry);
            if (entry.onWay === 0 && !entry.slow) {
              leftWaiting.delete(waiting.documentId);
            }
          }
        }
        break;
      }
      case "resync": {
        // A change outside the live channel, sequenced like an operation so a catch-up replays it too.
        const seq = count(message, "seq");
        if (entry !== undefined && (seq === null || seq > entry.seq)) {
          if (seq !== null) {
            entry.seq = seq;
          }
          for (const listener of [...entry.changeListeners]) {
            listener();
          }
          const keys = message["keys"];
          emit(
            entry,
            Array.isArray(keys) && keys.every((key) => typeof key === "string")
              ? { type: "resync", keys: Object.freeze([...(keys as string[])]) }
              : { type: "resync" },
          );
        }
        break;
      }
      case "notice": {
        const kind = text(message, "kind");
        const by = personOf(message["by"]);
        if (entry !== undefined && kind !== null && by !== null) {
          emit(entry, { type: "notice", kind, data: (message["data"] ?? null) as LiveJson, by });
        }
        break;
      }
      case "nack": {
        const id = text(message, "id");
        const waiting = id === null ? undefined : pending.get(id);
        if (id !== null && waiting !== undefined) {
          const reason = text(message, "reason") ?? "invalid";
          arrived(waiting);
          if (reason === "busy" && entry !== undefined) {
            // Not applied: it stays first in line and goes out again before everything that came after it.
            waiting.sent = false;
            entry.busy = true;
            entry.slow = true;
            if (leftWaiting.delete(waiting.documentId)) {
              setSavingWaits(entry, true);
            } else if (entry.patience === null && !entry.savingWaits) {
              startPatience(entry);
            }
          } else {
            pending.delete(id);
            waiting.settle({ status: "rejected", reason });
          }
          if (entry !== undefined) {
            sendWaiting(waiting.documentId, entry);
          }
        }
        break;
      }
      case "presence":
        if (entry !== undefined) {
          presence(entry, message);
        }
        break;
      case "overview":
        overview(message);
        break;
      case "comments": {
        const thread = text(message, "thread");
        const change = text(message, "change");
        const by = personOf(message["by"]);
        if (entry !== undefined && thread !== null && change !== null && by !== null) {
          const announced: LiveCommentChange = Object.freeze({ thread, change, by });
          for (const listener of [...entry.commentListeners]) {
            listener(announced);
          }
        }
        break;
      }
      case "refused":
        refused(message);
        break;
      case "access": {
        const access = text(message, "access");
        if (entry !== undefined && documentId !== null && (access === "read" || access === "change")) {
          // The view switches read-only in place at once; the shell then reads the finer access again.
          emit(entry, { type: "access", access });
          options.accessChanged?.(entry.projectId, documentId, access);
        }
        break;
      }
      case "suggestions": {
        // Content-free: where suggestions changed. A watched project hears it for documents nobody here subscribed.
        const projectId = text(message, "project") ?? entry?.projectId ?? null;
        if (projectId !== null) {
          options.suggestionsChanged?.(projectId, documentId);
        }
        break;
      }
      default:
        break;
    }
  };

  const connect = (): void => {
    if (socket !== null || disposed || stopped || !interested()) {
      return;
    }
    setStatus(everOnline ? "offline" : "connecting");
    const url = options.url();
    if (url === null) {
      scheduleReconnect();
      return;
    }
    let opened: LiveSocket | null = null;
    const events: LiveSocketEvents = {
      message(data) {
        if (opened !== null && socket === opened) {
          receive(data);
        }
      },
      close(code) {
        if (opened !== null && socket === opened) {
          closed(code);
        }
      },
    };
    try {
      opened = options.open(url, LIVE_PROTOCOL, events);
    } catch {
      scheduleReconnect();
      return;
    }
    socket = opened;
    welcomed = false;
    lastReceived = clock.now();
  };

  const changedInterest = (): void => {
    if (disposed) {
      return;
    }
    if (interested()) {
      lingerTimer?.();
      lingerTimer = null;
      if (socket === null && reconnectTimer === null && !asking) {
        connect();
      }
      return;
    }
    if (socket === null) {
      reconnectTimer?.();
      reconnectTimer = null;
      setStatus("idle");
      return;
    }
    if (lingerTimer === null) {
      lingerTimer = clock.schedule(() => {
        lingerTimer = null;
        if (!interested() && socket !== null) {
          const quiet = socket;
          closed(1000);
          quiet.close(1000, "idle");
        }
      }, LIVE_TIMING.lingerMs);
    }
  };

  const documentEntry = (projectId: string, documentId: string): DocumentEntry => {
    let entry = documents.get(documentId);
    if (entry === undefined) {
      entry = {
        projectId,
        peerListeners: new Set(),
        commentListeners: new Set(),
        changeListeners: new Set(),
        streams: new Set(),
        peerMap: new Map(),
        peers: NO_PEERS,
        epoch: null,
        seq: 0,
        catchingUp: false,
        subscribed: false,
        refused: false,
        run: 0,
        onWay: 0,
        busy: false,
        slow: false,
        pauses: 0,
        resume: null,
        savingWaits: false,
        patience: null,
      };
      documents.set(documentId, entry);
    }
    return entry;
  };

  const held = (entry: DocumentEntry): boolean => entry.peerListeners.size > 0 || entry.commentListeners.size > 0 || entry.changeListeners.size > 0 || entry.streams.size > 0;

  const hold = (documentId: string, entry: DocumentEntry, wasHeld: boolean): void => {
    if (!wasHeld) {
      send(subscribeMessage(documentId, entry));
    }
    changedInterest();
  };

  const release = (documentId: string, entry: DocumentEntry): void => {
    if (held(entry)) {
      return;
    }
    // Its pause would go on under the entry of whoever opens the document next, and upset what that one counts.
    entry.resume?.();
    entry.resume = null;
    entry.busy = false;
    entry.slow = false;
    entry.onWay = 0;
    entry.pauses = 0;
    documents.delete(documentId);
    setSavingWaits(entry, false);
    for (const [key, mine] of [...own]) {
      if (mine.documentId === documentId) {
        mine.timer?.();
        own.delete(key);
      }
    }
    send({ t: "unsub", doc: documentId });
    changedInterest();
  };

  return {
    status: () => status,
    subscribeStatus(listener) {
      const entry = (): void => listener();
      statusListeners.add(entry);
      return () => {
        statusListeners.delete(entry);
      };
    },
    peers: (_projectId, documentId) => documents.get(documentId)?.peers ?? NO_PEERS,
    subscribePeers(projectId, documentId, listener) {
      const entry = documentEntry(projectId, documentId);
      const wasHeld = held(entry);
      const wrapped = (): void => listener();
      entry.peerListeners.add(wrapped);
      hold(documentId, entry, wasHeld);
      let active = true;
      return () => {
        if (!active) {
          return;
        }
        active = false;
        entry.peerListeners.delete(wrapped);
        release(documentId, entry);
      };
    },
    subscribeComments(projectId, documentId, listener) {
      const entry = documentEntry(projectId, documentId);
      const wasHeld = held(entry);
      const wrapped = (change: LiveCommentChange | null): void => listener(change);
      entry.commentListeners.add(wrapped);
      hold(documentId, entry, wasHeld);
      let active = true;
      return () => {
        if (!active) {
          return;
        }
        active = false;
        entry.commentListeners.delete(wrapped);
        release(documentId, entry);
      };
    },
    subscribeChanges(projectId, documentId, listener) {
      const entry = documentEntry(projectId, documentId);
      const wasHeld = held(entry);
      const wrapped = (): void => listener();
      entry.changeListeners.add(wrapped);
      hold(documentId, entry, wasHeld);
      let active = true;
      return () => {
        if (!active) {
          return;
        }
        active = false;
        entry.changeListeners.delete(wrapped);
        release(documentId, entry);
      };
    },
    publish(_projectId, documentId, module, state) {
      if (state !== null && utf8Length(JSON.stringify(state)) > LIVE_TIMING.presenceBytes) {
        throw new RangeError(`A presence state is at most ${LIVE_TIMING.presenceBytes} bytes of JSON text`);
      }
      const key = ownKey(documentId, module);
      let mine = own.get(key);
      if (mine === undefined) {
        if (state === null) {
          return;
        }
        mine = { documentId, module, state, sentAt: null, dirty: true, timer: null };
        own.set(key, mine);
      } else {
        mine.state = state;
        mine.dirty = true;
      }
      flushPresence(key);
    },
    people: (projectId) => projects.get(projectId)?.people ?? NO_PEOPLE,
    subscribePeople(projectId, listener) {
      let entry = projects.get(projectId);
      if (entry === undefined) {
        entry = { listeners: new Set(), people: NO_PEOPLE };
        projects.set(projectId, entry);
      }
      const project = entry;
      const first = project.listeners.size === 0;
      const wrapped = (): void => listener();
      project.listeners.add(wrapped);
      if (first) {
        send({ t: "watch", project: projectId });
      }
      changedInterest();
      let active = true;
      return () => {
        if (!active) {
          return;
        }
        active = false;
        project.listeners.delete(wrapped);
        if (project.listeners.size === 0) {
          projects.delete(projectId);
          send({ t: "unwatch", project: projectId });
        }
        changedInterest();
      };
    },
    openStream(projectId, documentId, listener): LiveStream {
      const entry = documentEntry(projectId, documentId);
      const wasHeld = held(entry);
      const stream: StreamEntry = { listener };
      entry.streams.add(stream);
      hold(documentId, entry, wasHeld);
      let open = true;
      return {
        send(kind, data, given, options) {
          if (!KIND_PATTERN.test(kind)) {
            throw new RangeError(`"${kind}" is no operation kind: lower case letters, digits, dots and hyphens, starting with a letter`);
          }
          if (!open) {
            return Promise.resolve({ status: "rejected", reason: "closed" });
          }
          if (entry.refused) {
            return Promise.resolve({ status: "rejected", reason: "not-found" });
          }
          const body = JSON.stringify(data);
          if (utf8Length(body) > LIVE_TIMING.opBytes) {
            return Promise.resolve({ status: "rejected", reason: "too-large" });
          }
          const id = given ?? stableId();
          const frame = JSON.stringify({ doc: documentId, id, kind, data: JSON.parse(body) as LiveJson }).slice(1);
          return new Promise<LiveAck>((resolve) => {
            const op: PendingOp = { documentId, stream, frame, sent: false, onWay: false, repeatable: given !== undefined, late: options?.late ?? false, settle: resolve };
            pending.set(id, op);
            if (socket !== null && welcomed && entry.subscribed) {
              sendWaiting(documentId, entry);
            } else if (status === "offline") {
              startOfflineLimit();
            }
          });
        },
        close() {
          if (!open) {
            return;
          }
          open = false;
          entry.streams.delete(stream);
          if (entry.savingWaits) {
            leftWaiting.add(documentId);
          }
          handOver(stream, entry);
          settlePending("closed", (op) => op.stream === stream);
          sendWaiting(documentId, entry);
          release(documentId, entry);
        },
      };
    },
    savingWaits: (documentId) => documents.get(documentId)?.savingWaits ?? false,
    subscribeSavingWaits(listener) {
      const entry = (): void => listener();
      savingWaitsListeners.add(entry);
      return () => {
        savingWaitsListeners.delete(entry);
      };
    },
    wake() {
      if (disposed) {
        return;
      }
      stopped = false;
      if (socket === null && interested()) {
        reconnectTimer?.();
        reconnectTimer = null;
        connect();
      }
    },
    dispose() {
      if (disposed) {
        return;
      }
      disposed = true;
      reconnectTimer?.();
      heartbeatTimer?.();
      lingerTimer?.();
      offlineTimer?.();
      healthyTimer?.();
      for (const entry of documents.values()) {
        entry.resume?.();
        entry.patience?.();
      }
      for (const mine of own.values()) {
        mine.timer?.();
      }
      const last = socket;
      socket = null;
      welcomed = false;
      last?.close(1000, "closed");
      settlePending("closed", () => true);
      setStatus("idle");
    },
  };
}

/**
 * Returns the address of the live channel for a page.
 *
 * @example
 * ```ts
 * liveUrl({ protocol: "https:", host: "parison.example" }, "abc"); // "wss://parison.example/api/v1/live?csrf=abc"
 * ```
 *
 * @param location - the page's location
 * @param csrf - the CSRF token, or `null` when there is none yet
 * @param person - the login name of the person the channel is opened for, so that the server refuses it under somebody
 *   else's session; left out when nobody is named
 * @returns the address, or `null` without a token
 */
export function liveUrl(location: { readonly protocol: string; readonly host: string }, csrf: string | null, person = ""): string | null {
  if (csrf === null || csrf === "") {
    return null;
  }
  const scheme = location.protocol === "https:" ? "wss" : "ws";
  return `${scheme}://${location.host}/api/v1/live?csrf=${encodeURIComponent(csrf)}${person === "" ? "" : `&person=${encodeURIComponent(person)}`}`;
}
