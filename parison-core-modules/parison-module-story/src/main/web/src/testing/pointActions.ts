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
 * Plays the server's actions on the points of a story in a test, on the documents of the fake server.
 *
 * @packageDocumentation
 */

import type { FakeHost } from "@parison/module-sdk/testing";

import type { PointJson } from "../api.ts";
import { EMPTY_POINT } from "../model/points.ts";
import { CREATE_LIMIT, CREATE_POINTS, ORDER_POINTS, TRASH_POINT } from "../service/actions.ts";
import type { PointToCreate } from "../service/actions.ts";
import { POINT_DOCUMENT } from "../service/documents.ts";

/**
 * Puts a point on the fake server.
 *
 * @param host - the host
 * @param id - its document id
 * @param content - what differs from an empty point
 */
export function addPoint(host: FakeHost, id: string, content: Partial<PointJson>): void {
  host.server.add({ id, module: POINT_DOCUMENT.module, type: POINT_DOCUMENT.name, name: content.title ?? id, content: { ...EMPTY_POINT, ...content } });
}

/**
 * Reads the points the fake server has, by their ranks.
 *
 * @param host - the host
 * @returns the points with their document ids
 */
export function storedPoints(host: FakeHost): readonly { readonly id: string; readonly content: PointJson }[] {
  return host.server.list()
    .filter((document) => document.module === POINT_DOCUMENT.module && document.type === POINT_DOCUMENT.name)
    .map((document) => ({ id: document.id, content: host.server.get(document.id)?.content as PointJson }))
    .sort((one, other) => (one.content.rank < other.content.rank ? -1 : one.content.rank > other.content.rank ? 1 : 0));
}

/** The ids the fake servers have ever made a point of, also when it is gone again. */
const KNOWN = new WeakMap<FakeHost["server"], Set<string>>();

/** What goes wrong in a test. */
export interface Trouble {
  /** Why the next requests fail before they do anything; `null` for none. */
  refused: string | null;
  /** Whether the next new points are stored but their answer gets lost. */
  answerLost: boolean;
}

/**
 * Makes the failure of a request, as the host reports it.
 *
 * @param message - what went wrong
 * @param status - the answer of the server; zero for none
 * @returns the error
 */
export function requestError(message: string, status: number): Error {
  return Object.assign(new Error(message), { status, title: message });
}

/**
 * Makes points as the server does: all or none, and one of an id that was ever used is not made again.
 *
 * @param host - the host
 * @param points - the points
 */
export function createPoints(host: FakeHost, points: readonly PointToCreate[]): void {
  if (points.length > CREATE_LIMIT) throw requestError("Too many moments at once.", 422);
  const known = KNOWN.get(host.server) ?? new Set<string>();
  KNOWN.set(host.server, known);
  for (const { id, title, rank, slotId = "", summary = "" } of points) {
    if (!known.has(id)) addPoint(host, id, { title, rank, slotId, summary: summary.trim() === "" ? "" : summary });
    known.add(id);
  }
}

/**
 * Answers the actions as the server does: a point is made at most once, ranks are stored, and a point is deleted only
 * as the person saw it.
 *
 * @param host - the host
 * @returns what a test sets to let requests fail
 */
export function playPointActions(host: FakeHost): Trouble {
  const trouble: Trouble = { refused: null, answerLost: false };
  /**
   * Fails if the test wants it.
   *
   * @throws Error with the test's sentence
   */
  const check = (): void => {
    if (trouble.refused !== null) throw requestError(trouble.refused, 409);
  };
  host.setAction(CREATE_POINTS.id, (input) => {
    check();
    const { points } = input as { readonly points: readonly PointToCreate[] };
    createPoints(host, points);
    if (!trouble.answerLost) return { count: points.length };
    trouble.answerLost = false;
    throw requestError("The server did not answer.", 0);
  });
  host.setAction(ORDER_POINTS.id, (input) => {
    check();
    const { places } = input as { readonly places: readonly { readonly id: string; readonly rank: string }[] };
    for (const { id, rank } of places) if (host.server.get(id) !== undefined) host.server.edit(id, (content) => ({ ...(content as PointJson), rank }));
    return { count: places.length };
  });
  host.setAction(TRASH_POINT.id, (input) => {
    check();
    const { id, version } = input as { readonly id: string; readonly version: number };
    if (host.server.get(id)?.summary.version !== version) throw requestError("Somebody changed it meanwhile.", 409);
    host.server.remove(id);
    return {};
  });
  return trouble;
}
