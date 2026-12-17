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
 * The hooks of the live channel: who else is in the document and where, the state of the connection, and the ordered
 * stream of operations.
 *
 * @packageDocumentation
 */

import { useCallback, useEffect, useMemo, useRef, useSyncExternalStore } from "react";

import type { HostBridge } from "../contracts/host.ts";
import type { LiveAck, LiveHost, LiveJson, LivePeer, LivePerson, LiveStatus, LiveStream, LiveStreamEvent, PresencePeer, PresenceState } from "../contracts/live.ts";
import { useHostBridge, useViewScope } from "../host/bridge-helpers.ts";

/** No peers. */
const NO_PEERS: readonly LivePeer[] = Object.freeze([]);

/**
 * Returns the live channel of a bridge.
 *
 * @param bridge - the bridge
 * @returns the channel, or `null` when the host has none
 */
function liveOf(bridge: HostBridge): LiveHost | null {
  return typeof bridge.live === "function" ? bridge.live() : null;
}

/**
 * What {@link usePresence} returns.
 *
 * @typeParam S - the module's presence state
 * @category Collaboration
 */
export interface PresenceView<S extends PresenceState> {
  /** The state of the connection; show an offline note while it is `offline`. */
  readonly status: LiveStatus;
  /**
   * The other connections on the document, ordered by display name. A peer's `state` is `null` unless the same module
   * published it, so a view only ever reads its own shape.
   */
  readonly others: readonly PresencePeer<S>[];
  /** The other people on the document, each once, in the order of {@link PresenceView.others}. */
  readonly people: readonly LivePerson[];
  /**
   * Publishes where the person is: the fields given replace those published before, a field given as `undefined`
   * is cleared, and `null` clears everything. Sent at most twenty times a second; the last state always arrives.
   *
   * @param update - the fields to change, or `null`
   * @throws RangeError if the state grows over 4 KiB as JSON text
   */
  readonly publish: (update: Partial<S> | null) => void;
}

/**
 * Follows the state of the live connection.
 *
 * @param live - the channel, or `null`
 * @returns the state; `unavailable` without a channel
 */
function useStatusOf(live: LiveHost | null): LiveStatus {
  const subscribe = useCallback((listener: () => void) => (live === null ? () => undefined : live.subscribeStatus(listener)), [live]);
  const read = useCallback((): LiveStatus => (live === null ? "unavailable" : live.status()), [live]);
  return useSyncExternalStore(subscribe, read, read);
}

/**
 * Returns who else has the view's document open and where they are, and publishes where the person is.
 *
 * @remarks
 * The view's document stays open on the live channel while the component is mounted, and what it published is
 * withdrawn when it unmounts. Peers are other browser tabs, so the same person in a second tab is a peer too. An agent
 * working on the document is a peer of its own: `person` names the person it acts for, `person.agent` the agent and
 * `person.participant` its connection, so an agent of the person is never taken for one of their tabs. To leave out the
 * person's own tabs and nobody else, compare `person.participant ?? person.id` with the user's id from
 * `useCurrentUser`; comparing `person.username` would hide their agents too. `people` lists each participant once: a
 * person once for all their tabs, each agent apart. While the connection is down `others` is empty,
 * because nobody's position is current, and `status` is `offline`. Without a live channel, as in a live demo, `status`
 * is `unavailable`, `others` stays empty and `publish` does nothing.
 *
 * @example
 * ```tsx
 * interface TablePresence extends PresenceState {
 *   readonly cursor?: { readonly row: string };
 * }
 *
 * function Rows(): ReactElement {
 *   const presence = usePresence<TablePresence>();
 *   const onFocusRow = (row: string) => presence.publish({ cursor: { row } });
 *   const here = (row: string) => presence.others.filter((peer) => peer.state?.cursor?.row === row);
 *   // ...
 * }
 * ```
 *
 * @typeParam S - the module's presence state
 * @returns the presence of the document
 * @throws Error if called outside a module view
 * @category Collaboration
 */
export function usePresence<S extends PresenceState = PresenceState>(): PresenceView<S> {
  const { scope, bridge } = useViewScope("usePresence");
  const live = useMemo(() => liveOf(bridge), [bridge]);
  const projectId = scope.context.project.id;
  const documentId = scope.context.document.id;
  const moduleId = scope.moduleId;
  const status = useStatusOf(live);
  const subscribe = useCallback(
    (listener: () => void) => (live === null ? () => undefined : live.subscribePeers(projectId, documentId, listener)),
    [live, projectId, documentId],
  );
  const read = useCallback(() => (live === null ? NO_PEERS : live.peers(projectId, documentId)), [live, projectId, documentId]);
  const peers = useSyncExternalStore(subscribe, read, read);
  const mine = useRef<PresenceState | null>(null);
  useEffect(() => {
    mine.current = null;
    return () => {
      if (mine.current !== null && live !== null) {
        live.publish(projectId, documentId, moduleId, null);
      }
      mine.current = null;
    };
  }, [live, projectId, documentId, moduleId]);
  const publish = useCallback(
    (update: Partial<S> | null) => {
      if (live === null) {
        return;
      }
      let next: PresenceState | null = null;
      if (update !== null) {
        const merged = new Map<string, LiveJson>(Object.entries((mine.current ?? {}) as Record<string, LiveJson>));
        for (const [key, value] of Object.entries(update)) {
          if (value === undefined) {
            merged.delete(key);
          } else {
            merged.set(key, value as LiveJson);
          }
        }
        next = merged.size === 0 ? null : (Object.fromEntries(merged) as PresenceState);
      }
      live.publish(projectId, documentId, moduleId, next);
      mine.current = next;
    },
    [live, projectId, documentId, moduleId],
  );
  return useMemo(() => {
    const others = peers.map(
      (peer): PresencePeer<S> => ({ connection: peer.connection, person: peer.person, state: (peer.states[moduleId] as S | undefined) ?? null }),
    );
    const seen = new Set<string>();
    const people: LivePerson[] = [];
    for (const peer of peers) {
      // The participant, not the account: an agent stays beside its person instead of merging into their avatar.
      const participant = peer.person.participant ?? peer.person.id;
      if (!seen.has(participant)) {
        seen.add(participant);
        people.push(peer.person);
      }
    }
    return { status, others, people, publish };
  }, [peers, moduleId, status, publish]);
}

/**
 * Returns the state of the live connection; the component re-renders when it changes.
 *
 * @remarks
 * Works anywhere below the host, in views and contributions alike. It does not open a connection by itself: the state
 * is `idle` until something asks for live data.
 *
 * @returns the state
 * @throws Error if called outside the host's provider
 * @category Collaboration
 */
export function useLiveStatus(): LiveStatus {
  const bridge = useHostBridge("useLiveStatus");
  return useStatusOf(useMemo(() => liveOf(bridge), [bridge]));
}

/**
 * What {@link useLiveStream} returns.
 *
 * @category Collaboration
 */
export interface LiveStreamView {
  /** The state of the connection. */
  readonly status: LiveStatus;
  /**
   * Sends an operation on the view's document; see {@link LiveStream.send}. Before the stream opened, or without a
   * live channel, it answers `rejected` with the reason `closed` or `offline`.
   *
   * @param kind - the operation's kind
   * @param data - the operation's content
   * @param id - the id it keeps for good; a new one for this call when absent
   * @returns the server's answer
   * @throws RangeError if `kind` is not a valid kind
   */
  readonly send: (kind: string, data: LiveJson, id?: string) => Promise<LiveAck>;
}

/**
 * Opens the ordered stream of operations of the view's document.
 *
 * @remarks
 * The listener hears the operations of others in the server's order, `resync` when some were missed and the
 * document must be read again, and `refused` when the document went out of reach. The latest listener is always the
 * one called, so it may be an inline function. The stream closes when the component unmounts; operations still
 * waiting for an answer then settle as `rejected` with the reason `closed`, or as `unknown` if they reached the
 * server. After `resync`, operations whose answer was lost settle as `unknown`: read the document again and send
 * what is still missing as new operations.
 *
 * @example
 * ```ts
 * const stream = useLiveStream((event) => {
 *   if (event.type === "op" && event.op.kind === "cells.set") {
 *     apply(event.op.data);
 *   }
 * });
 * const ack = await stream.send("cells.set", { layer, cells });
 * ```
 *
 * @param listener - called with each event
 * @returns the stream's state and its send function
 * @throws Error if called outside a module view
 * @category Collaboration
 */
export function useLiveStream(listener: (event: LiveStreamEvent) => void): LiveStreamView {
  const { scope, bridge } = useViewScope("useLiveStream");
  const live = useMemo(() => liveOf(bridge), [bridge]);
  const projectId = scope.context.project.id;
  const documentId = scope.context.document.id;
  const status = useStatusOf(live);
  const latest = useRef(listener);
  useEffect(() => {
    latest.current = listener;
  });
  const stream = useRef<LiveStream | null>(null);
  useEffect(() => {
    if (live === null) {
      return undefined;
    }
    const opened = live.openStream(projectId, documentId, (event) => latest.current(event));
    stream.current = opened;
    return () => {
      stream.current = null;
      opened.close();
    };
  }, [live, projectId, documentId]);
  const send = useCallback(
    (kind: string, data: LiveJson, id?: string): Promise<LiveAck> => {
      const open = stream.current;
      if (open === null) {
        return Promise.resolve({ status: "rejected", reason: live === null ? "offline" : "closed" });
      }
      return open.send(kind, data, id);
    },
    [live],
  );
  return useMemo(() => ({ status, send }), [status, send]);
}
