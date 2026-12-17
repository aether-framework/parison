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
 * The shapes of the live channel: who else has a document open and where they are in it, and the ordered stream of
 * operations on a document.
 *
 * @packageDocumentation
 */

import type { AgentReference } from "./agents.ts";

/**
 * The state of the connection to the server's live channel.
 *
 * - `idle`: nothing asked for live data, so no connection is open.
 * - `connecting`: the first connection is being opened.
 * - `online`: connected; presence and operations flow.
 * - `offline`: the connection dropped and is being opened again. Others' presence is not current, and operations
 *   wait in a queue until the connection is back.
 * - `unavailable`: the host has no live channel, as in a live demo.
 *
 * @category Collaboration
 */
export type LiveStatus = "idle" | "connecting" | "online" | "offline" | "unavailable";

/**
 * A person as the live channel names them.
 *
 * @category Collaboration
 */
export interface LivePerson {
  /** The account id; stable, and the key for telling people apart. */
  readonly id: string;
  /** The login name. */
  readonly username: string;
  /** The name other users see. */
  readonly displayName: string;
  /**
   * The key that tells participants apart in presence, notices and conflicts.
   *
   * @remarks
   * A person in a browser has their account id here; an agent acting for a person has its connection id, so its
   * presence and its changes are never taken for the person's own. When absent, `id` is the key.
   */
  readonly participant?: string;
  /**
   * The agent that acts, when the participant is an agent; `id`, `username` and `displayName` then name the person it
   * acts for. Absent for a person.
   */
  readonly agent?: AgentReference;
}

/**
 * A JSON value, as presence and operations carry it.
 *
 * @category Collaboration
 */
export type LiveJson = null | boolean | number | string | readonly LiveJson[] | { readonly [key: string]: LiveJson };

/**
 * Where a person is in a document, in the terms of the module whose view they have open.
 *
 * @remarks
 * Each field is the module's own JSON value: a row id, a cell, a rectangle of a map, a scroll range. The host never
 * reads them. A field left out means the person has nothing there, such as no selection. The whole state is at most
 * 4 KiB as JSON text.
 *
 * @category Collaboration
 */
export interface PresenceState {
  /** What the person selected. */
  readonly selection?: LiveJson;
  /** Where the person's cursor or focus is. */
  readonly cursor?: LiveJson;
  /** What part of the document the person sees. */
  readonly viewport?: LiveJson;
}

/**
 * Another connection that has the same document open, as a module view sees it.
 *
 * @typeParam S - the presence state of the module
 * @category Collaboration
 */
export interface PresencePeer<S extends PresenceState = PresenceState> {
  /** The connection's id; one person in two browser tabs is two peers with the same person. */
  readonly connection: string;
  /** The person. */
  readonly person: LivePerson;
  /** Where the peer is in the view's own module, or `null` while the peer's view of that module published nothing. */
  readonly state: S | null;
}

/**
 * Another connection that has the same document open, as the host keeps it: with the presence of every module.
 */
export interface LivePeer {
  /** The connection's id. */
  readonly connection: string;
  /** The person. */
  readonly person: LivePerson;
  /** The presence state of each module that published one on the peer's side, by module id. */
  readonly states: Readonly<Record<string, PresenceState>>;
}

/**
 * An operation another person made on a document, in the order the server gave it.
 *
 * @category Collaboration
 */
export interface LiveOp {
  /** The server's sequence number of the operation within the document's stream, from 1 on. */
  readonly seq: number;
  /** The id the sender gave the operation. */
  readonly id: string;
  /** The kind of operation, which tells the receiver how to read `data`. */
  readonly kind: string;
  /** The operation's content, as the server accepted it. */
  readonly data: LiveJson;
  /** Who made it. */
  readonly by: LivePerson;
}

/**
 * The server's answer to an operation sent through a {@link LiveStream}.
 *
 * - `accepted`: the operation is in the document's stream at `seq`; `data`, when present, is what only the sender
 *   learns, such as an object as the server stored it. `repeated` says that it had landed before, when it was sent with
 *   the same id the first time: nothing changed now, and others may have changed what it did since. The `data` of a
 *   repeated edit of cells is the first answer; that of an object edit carries the `object` as it is now, `null` once
 *   it is gone.
 * - `rejected`: it is not, and never will be; `reason` says why: `read-only` without permission to change the
 *   document, `not-found` when the document is gone or no longer visible, `unknown-kind` when the server knows no such
 *   operation, `too-large` over 32 KiB, `invalid` for content the server refused, `offline` after two minutes without
 *   a connection when it never reached the server, `closed` when the stream was closed first, or a reason of the
 *   operation's own kind.
 * - `unknown`: it reached the server, but its answer was lost and can no longer be learned, as when the connection
 *   came back too late to catch up or stayed away too long. The server applied it at most once. Read the document
 *   again (the stream says `resync` when that is due) and compare: the change is either in it or not. It is never
 *   sent again by itself.
 *
 * @category Collaboration
 */
export type LiveAck =
  | { readonly status: "accepted"; readonly seq: number; readonly data?: LiveJson; readonly repeated?: true }
  | { readonly status: "rejected"; readonly reason: string }
  | { readonly status: "unknown" };

/**
 * What a {@link LiveStream} tells its listener.
 *
 * - `op`: another person's operation, in sequence order.
 * - `resync`: read the document again: operations were missed and cannot be caught up, as after a long drop or a
 *   server restart, or the document changed outside the live channel, by a save, a restore or a deletion. `keys`,
 *   when present, names the only parts that changed (the head as `@head`); without it, anything may have.
 * - `notice`: a message for this person alone, caused by someone else's operation of the kind `kind`, such as the
 *   cells of theirs a stroke painted over; never kept for catch-up.
 * - `refused`: the document is gone or no longer visible to the person; the stream ends.
 * - `access`: the rules that decide what the person may do with the document changed (a role, a module, scope or
 *   folder rule); `read` means they may only read it now, `change` that they may change it. The host refreshes the
 *   permissions as well; a view that keeps a draft of its own switches it read-only at once, keeping what was typed.
 *
 * More event types may follow in a minor release; ignore a type you do not know.
 *
 * @category Collaboration
 */
export type LiveStreamEvent =
  | { readonly type: "op"; readonly op: LiveOp }
  | { readonly type: "resync"; readonly keys?: readonly string[] }
  | { readonly type: "notice"; readonly kind: string; readonly data: LiveJson; readonly by: LivePerson }
  | { readonly type: "refused" }
  | { readonly type: "access"; readonly access: "read" | "change" };

/**
 * What else a view says about an operation it sends.
 *
 * @category Collaboration
 */
export interface LiveSendOptions {
  /**
   * Whether the operation was made without a connection, or stayed unanswered over the loss of one; an edit of cells
   * then leaves those that somebody else changed since. The channel says so on its own for an operation that waits with
   * it while the connection comes back; the caller does for one it kept itself. `false` when absent.
   */
  readonly late?: boolean;
}

/**
 * The ordered stream of operations on one document, as a view sends and receives them.
 *
 * @category Collaboration
 */
export interface LiveStream {
  /**
   * Sends an operation. While the connection is down it waits in a queue. An operation that was sent but not yet
   * answered is sent again after a reconnect only when the server can catch the client up, because then the server
   * still knows the operation's id and answers a repeat with its first answer; otherwise it settles as `unknown`. So
   * an operation is never applied twice.
   *
   * The server stores which operations on the parts of a document landed, for 30 days. One of those may carry an `id`
   * the caller keeps with it, also beyond the page: it is sent again after every reconnect, and whenever the caller
   * sends it again with the same id after `unknown` or `offline`, it lands once at most and is answered as
   * `repeated`. Never give an id to an operation of another kind, nor one id to two operations.
   *
   * @param kind - the operation's kind, lower case letters, digits, dots and hyphens, starting with a letter
   * @param data - the operation's content, at most 32 KiB as JSON text
   * @param id - the id it keeps for good, from `stableId()`; a new one for this call when absent
   * @param options - what else to say about it, as that it was made without a connection
   * @returns the server's answer
   * @throws RangeError if `kind` is not a valid kind
   */
  send(kind: string, data: LiveJson, id?: string, options?: LiveSendOptions): Promise<LiveAck>;
  /**
   * Stops listening and settles the operations still waiting: `rejected` with the reason `closed` for those that never
   * reached the server, `unknown` for those that did. Closing twice does nothing.
   */
  close(): void;
}

/**
 * A change of a document's comments, as the live channel announces it to everyone who has the document open.
 *
 * @remarks
 * It names the thread and what happened, never what a comment says: read the thread again to see it.
 *
 * @category Collaboration
 */
export interface LiveCommentChange {
  /** The thread. */
  readonly thread: string;
  /**
   * What happened: `created`, `replied`, `edited`, `deleted`, `resolved`, `reopened` or `imported`; more may follow.
   * After `imported`, read every thread again.
   */
  readonly change: string;
  /** Who did it. */
  readonly by: LivePerson;
}

/**
 * The live channel as the host offers it: presence per document, who has which document of a project open, and the
 * stream of operations per document.
 *
 * @remarks
 * Every subscription holds the document or project open on the channel; the connection opens with the first and closes
 * a while after the last. Listeners are called after each change; the read functions return the same object until it
 * changes.
 */
export interface LiveHost {
  /**
   * Returns the state of the connection.
   *
   * @returns the state
   */
  status(): LiveStatus;
  /**
   * Listens for changes of the connection's state.
   *
   * @param listener - called after each change
   * @returns a function that stops listening
   */
  subscribeStatus(listener: () => void): () => void;
  /**
   * Returns the other connections that have a document open.
   *
   * @param projectId - the project
   * @param documentId - the document
   * @returns the peers, ordered by display name and then connection; empty while unknown
   */
  peers(projectId: string, documentId: string): readonly LivePeer[];
  /**
   * Opens a document on the channel and listens for changes of its peers.
   *
   * @param projectId - the project
   * @param documentId - the document
   * @param listener - called after each change
   * @returns a function that stops listening and, with the last subscription, closes the document on the channel
   */
  subscribePeers(projectId: string, documentId: string, listener: () => void): () => void;
  /**
   * Publishes where the person is in a document, replacing what this connection published there for the same module;
   * each module keeps its own state.
   *
   * @param projectId - the project
   * @param documentId - the document
   * @param module - the module that publishes
   * @param state - the state, or `null` to publish nothing
   * @throws RangeError if `state` is larger than 4 KiB as JSON text
   */
  publish(projectId: string, documentId: string, module: string, state: PresenceState | null): void;
  /**
   * Returns who else has which document of a project open, for the documents the person can see.
   *
   * @param projectId - the project
   * @returns the people per document id; documents nobody else has open are left out
   */
  people(projectId: string): ReadonlyMap<string, readonly LivePerson[]>;
  /**
   * Listens for changes of {@link LiveHost.people}.
   *
   * @param projectId - the project
   * @param listener - called after each change
   * @returns a function that stops listening
   */
  subscribePeople(projectId: string, listener: () => void): () => void;
  /**
   * Opens the stream of operations of a document.
   *
   * @param projectId - the project
   * @param documentId - the document
   * @param listener - called with others' operations in sequence order, and when operations were missed
   * @returns the stream
   */
  openStream(projectId: string, documentId: string, listener: (event: LiveStreamEvent) => void): LiveStream;
  /**
   * Opens a document on the channel and listens for changes of its comments.
   *
   * @remarks
   * Optional: a host without it announces no comments; read them again when the view asks.
   *
   * @param projectId - the project
   * @param documentId - the document
   * @param listener - called with each change, and with `null` when changes may have been missed, as after a
   *   reconnect: read every thread again then
   * @returns a function that stops listening and, with the last subscription, closes the document on the channel
   */
  subscribeComments?(projectId: string, documentId: string, listener: (change: LiveCommentChange | null) => void): () => void;
  /**
   * Opens a document on the channel and hears when it changed outside the live channel: someone saved it whole,
   * restored it, or it was deleted or brought back.
   *
   * @remarks
   * Optional: a host without it announces nothing, and a document store then re-reads only on its periodic timer and
   * when the window regains focus. The listener is also called once the first subscription stands and after every
   * reconnect, since a change may have been missed meanwhile; read the document again whenever it is called.
   *
   * @param projectId - the project
   * @param documentId - the document
   * @param listener - called whenever the document should be read again
   * @returns a function that stops listening and, with the last subscription, closes the document on the channel
   */
  subscribeChanges?(projectId: string, documentId: string, listener: () => void): () => void;
}
