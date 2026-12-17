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
 * A server of suggestions for tests: documents with values and painted cells, agents' suggestions on them, the
 * decisions the server's endpoints make, and the live messages it sends, with every answer and message held until the
 * test delivers it, in any order.
 *
 * @packageDocumentation
 */

import type { AgentReference, CellsSuggestion, PathSuggestion, Suggestion, SuggestionAcceptance } from "@parison/module-sdk";

import type { SuggestionRequests } from "../../modules/bridge/suggestions.ts";
import type { InboxRequests } from "./inbox.ts";

/** A live message of the server: where suggestions changed. */
export interface FakeSuggestionMessage {
  /** The project. */
  readonly projectId: string;
  /** The document, or `null` for a proposed creation. */
  readonly documentId: string | null;
}

/** An application of an accepted suggestion, as the server made it. */
export interface FakeApplication {
  /** The suggestion. */
  readonly id: string;
  /** What happened: it was applied, exactly as proposed. */
  readonly what: "applied";
}

/** One request the server answered, with its answer held back. */
interface HeldAnswer {
  /** What the request was, for messages. */
  readonly label: string;
  /** Delivers the answer, or the failure when the answer is lost. */
  readonly deliver: (lost: boolean) => void;
  /** Whether a lost answer is allowed: decisions may lose theirs, reads never do. */
  readonly mayBeLost: boolean;
}

/** The chunk side. */
const CHUNK = 32;

/**
 * The server.
 *
 * @remarks
 * Every request is processed when it arrives, as the real server does, and its answer is held until
 * {@link FakeSuggestionServer.deliver}. Stale marking works as on the server: an open suggestion whose base no longer
 * holds turns stale when the server looks at it (a list, an accept) and when its stale watch runs a moment after a
 * write ({@link FakeSuggestionServer.watchStale}), which also sends a live message. Accepting applies exactly the proposal when every base holds, else nothing.
 */
export class FakeSuggestionServer {
  /** The project. */
  readonly projectId: string;
  /** The values of the documents' places, by document and path; an absent path holds no value. */
  private readonly values = new Map<string, Map<string, string>>();
  /** The painted cells, by `document|layer|x|y`; an absent cell is 0. */
  private readonly cells = new Map<string, number>();
  /** Every suggestion ever proposed, in order. */
  private all: Suggestion[] = [];
  /** The answers held back. */
  private readonly answers: HeldAnswer[] = [];
  /** The live messages not delivered yet. */
  readonly messages: FakeSuggestionMessage[] = [];
  /** Every application of an accepted suggestion. */
  readonly applications: FakeApplication[] = [];
  /** The next number for ids. */
  private counter = 0;

  /**
   * Creates the server.
   *
   * @param projectId - the project
   * @param documentIds - its documents
   */
  constructor(projectId: string, documentIds: readonly string[]) {
    this.projectId = projectId;
    for (const documentId of documentIds) {
      this.values.set(documentId, new Map());
    }
  }

  /**
   * Returns the requests the inbox makes.
   *
   * @returns the requests
   */
  inboxRequests(): InboxRequests {
    return {
      list: () => this.answer("list", false, () => this.list(null)),
      accept: (_projectId, id) => this.answer(`accept ${id}`, true, () => this.accept(id)),
      reject: (_projectId, id) => this.answer(`reject ${id}`, true, () => {
        this.reject((suggestion) => suggestion.id === id);
      }),
      acceptCall: (_projectId, callId) => this.answer(`accept call ${callId}`, true, () => this.acceptWhere((each) => each.callId === callId)),
      rejectCall: (_projectId, callId) => this.answer(`reject call ${callId}`, true, () => this.reject((each) => each.callId === callId)),
      clearStale: () => this.answer("clear stale", true, () => this.reject((each) => each.status === "STALE")),
    };
  }

  /**
   * Returns the requests of the documents' suggestions.
   *
   * @returns the requests
   */
  documentRequests(): SuggestionRequests {
    return {
      list: (_projectId, documentId) => this.answer(`list ${documentId}`, false, () => this.list(documentId)),
      accept: (_projectId, id) => this.answer(`accept ${id}`, true, () => this.accept(id)),
      reject: (_projectId, id) => this.answer(`reject ${id}`, true, () => {
        this.reject((suggestion) => suggestion.id === id);
      }),
      acceptAll: (_projectId, documentId, callId) =>
        this.answer(`accept call ${callId} in ${documentId}`, true, () => this.acceptWhere((each) => each.callId === callId && each.documentId === documentId)),
      clearStale: (_projectId, documentId) =>
        this.answer(`clear stale ${documentId}`, true, () => this.reject((each) => each.status === "STALE" && each.documentId === documentId)),
    };
  }

  /**
   * Returns the open and stale suggestions as the server lists them now, without marking anything.
   *
   * @param documentId - one document's, or `null` for the project's
   * @returns the suggestions, oldest first
   */
  listed(documentId: string | null): readonly Suggestion[] {
    return this.all.filter((each) => (each.status === "OPEN" || each.status === "STALE") && (documentId === null || each.documentId === documentId));
  }

  /**
   * Returns a suggestion as the server knows it.
   *
   * @param id - the suggestion
   * @returns it, or `undefined`
   */
  find(id: string): Suggestion | undefined {
    return this.all.find((each) => each.id === id);
  }

  /**
   * Reads a document's value.
   *
   * @param documentId - the document
   * @param path - the place
   * @returns the value, or `undefined` for none
   */
  value(documentId: string, path: string): string | undefined {
    return this.values.get(documentId)?.get(path);
  }

  /**
   * Reads a painted cell.
   *
   * @param documentId - the document
   * @param layer - the layer
   * @param x - the column
   * @param y - the row
   * @returns the cell, 0 when unpainted
   */
  cell(documentId: string, layer: string, x: number, y: number): number {
    return this.cells.get(`${documentId}|${layer}|${String(x)}|${String(y)}`) ?? 0;
  }

  /**
   * Counts the answers that wait to be delivered.
   *
   * @returns how many
   */
  get waiting(): number {
    return this.answers.length;
  }

  /**
   * Delivers one held answer.
   *
   * @param index - which, in the order they were held
   * @param lost - loses a decision's answer: the client hears a failure although the server made the decision
   */
  deliver(index: number, lost = false): void {
    const [answer] = this.answers.splice(index, 1);
    answer?.deliver(lost && answer.mayBeLost);
  }

  /**
   * Takes one live message out of the queue.
   *
   * @param index - which, in the order they were sent
   * @returns the message, or `undefined`
   */
  takeMessage(index: number): FakeSuggestionMessage | undefined {
    return this.messages.splice(index, 1)[0];
  }

  /**
   * An agent proposes a value for a place, based on what the place holds now.
   *
   * @param agent - the agent
   * @param callId - its tool call
   * @param documentId - the document
   * @param path - the place
   * @param proposed - the value, `undefined` to remove it
   * @returns the suggestion
   */
  proposeValue(agent: AgentReference, callId: string, documentId: string, path: string, proposed: string | undefined): PathSuggestion {
    const base = this.value(documentId, path);
    const suggestion: PathSuggestion = {
      ...this.common(agent, callId, documentId),
      kind: "PATH",
      target: { path },
      ...(base === undefined ? {} : { base }),
      ...(proposed === undefined ? {} : { proposed }),
    };
    this.all = [...this.all, suggestion];
    this.send(documentId);
    return suggestion;
  }

  /**
   * An agent proposes painted cells of one chunk, based on what they hold now.
   *
   * @param agent - the agent
   * @param callId - its tool call
   * @param documentId - the document
   * @param layer - the layer
   * @param chunk - the chunk's column and row
   * @param cells - the cells, in chunk-local coordinates, with their new values
   * @returns the suggestion
   */
  proposeCells(
    agent: AgentReference,
    callId: string,
    documentId: string,
    layer: string,
    chunk: { readonly x: number; readonly y: number },
    cells: readonly { readonly x: number; readonly y: number; readonly value: number }[],
  ): CellsSuggestion {
    const base: number[] = [];
    const proposed: number[] = [];
    for (const each of cells) {
      base.push(each.x, each.y, this.cell(documentId, layer, chunk.x * CHUNK + each.x, chunk.y * CHUNK + each.y));
      proposed.push(each.x, each.y, each.value);
    }
    const suggestion: CellsSuggestion = {
      ...this.common(agent, callId, documentId),
      kind: "CELLS",
      target: { part: "tiles", layer, x: chunk.x, y: chunk.y },
      base,
      proposed,
    };
    this.all = [...this.all, suggestion];
    this.send(documentId);
    return suggestion;
  }

  /**
   * A person stores a value; open suggestions whose base it changes turn stale when the server next looks at them
   * ({@link FakeSuggestionServer.watchStale}, a list or an accept), as the server's stale watch does a moment later.
   *
   * @param documentId - the document
   * @param path - the place
   * @param value - the value, `undefined` to remove it
   */
  writeValue(documentId: string, path: string, value: string | undefined): void {
    const values = this.values.get(documentId);
    if (values === undefined) {
      return;
    }
    if (value === undefined) {
      values.delete(path);
    } else {
      values.set(path, value);
    }
  }

  /**
   * A person paints a cell; open chunks whose base it changes turn stale when the server next looks at them.
   *
   * @param documentId - the document
   * @param layer - the layer
   * @param x - the column
   * @param y - the row
   * @param value - the tile
   */
  paint(documentId: string, layer: string, x: number, y: number, value: number): void {
    this.cells.set(`${documentId}|${layer}|${String(x)}|${String(y)}`, value);
  }

  /**
   * Runs the server's stale watch: every open suggestion whose base no longer holds turns stale, with a live message.
   */
  watchStale(): void {
    this.markStale(null);
  }

  /**
   * Builds the fields every suggestion has.
   *
   * @param agent - the agent
   * @param callId - the call
   * @param documentId - the document
   * @returns the fields
   */
  private common(agent: AgentReference, callId: string, documentId: string): Omit<PathSuggestion, "kind" | "target" | "base" | "proposed"> {
    this.counter += 1;
    return {
      id: `s${String(this.counter)}`,
      projectId: this.projectId,
      documentId,
      agent,
      callId,
      reason: null,
      status: "OPEN",
      created: new Date(Date.UTC(2026, 11, 9, 10, 0, this.counter)).toISOString(),
      decidedBy: null,
      decidedAt: null,
      acceptedVersion: null,
    };
  }

  /**
   * Holds a request's answer until the test delivers it; the request itself is processed now.
   *
   * @param label - what the request was
   * @param mayBeLost - whether the answer may be lost
   * @param process - processes the request and returns the answer
   * @returns the answer, once delivered
   */
  private answer<T>(label: string, mayBeLost: boolean, process: () => T): Promise<T> {
    const value = process();
    return new Promise<T>((resolve, reject) => {
      this.answers.push({ label, mayBeLost, deliver: (lost) => (lost ? reject(new Error(`the answer to ${label} was lost`)) : resolve(value)) });
    });
  }

  /**
   * Tells whether a suggestion's base still holds: every value it changes holds the base, or already the proposal.
   *
   * @param suggestion - the suggestion
   * @returns `true` when it can be applied
   */
  private fits(suggestion: Suggestion): boolean {
    const documentId = suggestion.documentId ?? "";
    if (suggestion.kind === "PATH") {
      const now = this.value(documentId, suggestion.target.path);
      return now === suggestion.base || now === suggestion.proposed;
    }
    if (suggestion.kind === "CELLS") {
      for (let index = 0; index < suggestion.base.length; index += 3) {
        const x = suggestion.target.x * CHUNK + (suggestion.base[index] ?? 0);
        const y = suggestion.target.y * CHUNK + (suggestion.base[index + 1] ?? 0);
        const now = this.cell(documentId, suggestion.target.layer, x, y);
        if (now !== suggestion.base[index + 2] && now !== suggestion.proposed[index + 2]) {
          return false;
        }
      }
      return true;
    }
    return true;
  }

  /**
   * Marks the open suggestions of a document whose base no longer holds as stale, and says so live.
   *
   * @param documentId - the document, or `null` for every document
   */
  private markStale(documentId: string | null): void {
    const touched = new Set<string>();
    this.all = this.all.map((each) => {
      if (each.status === "OPEN" && (documentId === null || each.documentId === documentId) && !this.fits(each)) {
        touched.add(each.documentId ?? "");
        return { ...each, status: "STALE" };
      }
      return each;
    });
    for (const touchedDocument of touched) {
      this.send(touchedDocument);
    }
  }

  /**
   * Lists suggestions, marking those that went stale first.
   *
   * @param documentId - one document's, or `null` for the project's
   * @returns the suggestions
   */
  private list(documentId: string | null): readonly Suggestion[] {
    this.markStale(documentId);
    return this.listed(documentId);
  }

  /**
   * Accepts one suggestion: exactly its proposal when its base holds, else it turns stale.
   *
   * @param id - the suggestion
   * @returns what became of it
   */
  private accept(id: string): SuggestionAcceptance {
    const suggestion = this.find(id);
    if (suggestion === undefined || (suggestion.status !== "OPEN" && suggestion.status !== "STALE")) {
      return { status: "refused", reason: "It was decided already." };
    }
    if (suggestion.status === "STALE") {
      return { status: "stale" };
    }
    if (!this.fits(suggestion)) {
      this.change(id, (each) => ({ ...each, status: "STALE" }));
      return { status: "stale" };
    }
    this.applications.push({ id, what: "applied" });
    const documentId = suggestion.documentId ?? "";
    if (suggestion.kind === "PATH") {
      const values = this.values.get(documentId);
      if (suggestion.proposed === undefined) {
        values?.delete(suggestion.target.path);
      } else {
        values?.set(suggestion.target.path, String(suggestion.proposed));
      }
    } else if (suggestion.kind === "CELLS") {
      for (let index = 0; index < suggestion.proposed.length; index += 3) {
        const x = suggestion.target.x * CHUNK + (suggestion.proposed[index] ?? 0);
        const y = suggestion.target.y * CHUNK + (suggestion.proposed[index + 1] ?? 0);
        this.cells.set(`${documentId}|${suggestion.target.layer}|${String(x)}|${String(y)}`, suggestion.proposed[index + 2] ?? 0);
      }
    }
    this.counter += 1;
    const version = this.counter;
    this.change(id, (each) => ({ ...each, status: "ACCEPTED", decidedBy: "me", decidedAt: new Date(0).toISOString(), acceptedVersion: version }));
    // The write may have made others stale, as any write does.
    this.markStale(documentId);
    return { status: "accepted", version };
  }

  /**
   * Accepts every open suggestion that matches, each on its own.
   *
   * @param matches - which
   * @returns what became of each, by id
   */
  private acceptWhere(matches: (suggestion: Suggestion) => boolean): Readonly<Record<string, SuggestionAcceptance>> {
    const results: Record<string, SuggestionAcceptance> = {};
    for (const suggestion of this.all.filter((each) => each.status === "OPEN" && matches(each))) {
      results[suggestion.id] = this.accept(suggestion.id);
    }
    return results;
  }

  /**
   * Rejects every open or stale suggestion that matches.
   *
   * @param matches - which
   * @returns how many
   */
  private reject(matches: (suggestion: Suggestion) => boolean): number {
    let count = 0;
    for (const suggestion of this.all.filter((each) => (each.status === "OPEN" || each.status === "STALE") && matches(each))) {
      this.change(suggestion.id, (each) => ({ ...each, status: "REJECTED", decidedBy: "me", decidedAt: new Date(0).toISOString() }));
      count += 1;
    }
    return count;
  }

  /**
   * Changes one suggestion and says so live.
   *
   * @param id - the suggestion
   * @param update - the change
   */
  private change(id: string, update: (suggestion: Suggestion) => Suggestion): void {
    let documentId: string | null = null;
    this.all = this.all.map((each) => {
      if (each.id !== id) {
        return each;
      }
      documentId = each.documentId;
      return update(each);
    });
    this.send(documentId);
  }

  /**
   * Sends the live message that a document's suggestions changed.
   *
   * @param documentId - the document
   */
  private send(documentId: string | null): void {
    this.messages.push({ projectId: this.projectId, documentId });
  }
}
