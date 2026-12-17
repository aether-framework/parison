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
 * The fake host's suggestions: kept in memory, read and decided like the server's, scripted by the test.
 *
 * @packageDocumentation
 */

import type { FakeSuggestions } from "../contracts/testing.ts";
import type { HostSuggestions, Suggestion, SuggestionAcceptance, SuggestionsState } from "../contracts/suggestions.ts";

/**
 * The suggestions of every document, the host's side and the test's side in one.
 */
export class MemorySuggestions implements HostSuggestions {
  /** Every suggestion, open, stale or decided, in the order they were added. */
  private all: Suggestion[] = [];
  /** The state per document, rebuilt when its suggestions change, so the same object is returned until then. */
  private readonly states = new Map<string, SuggestionsState>();
  /** The listeners per document. */
  private readonly listeners = new Map<string, Set<() => void>>();
  /** The account id of the person deciding, as the server records it. */
  private readonly deciding: () => string;
  /** The scripted answer to the next accepts, by suggestion id; absent ids are accepted. */
  private readonly answers = new Map<string, SuggestionAcceptance>();
  /** The decisions made, in order. */
  private readonly log: { readonly id: string; readonly decision: "accept" | "reject" }[] = [];
  /** The version the next accepted suggestion produces. */
  private version = 100;

  /**
   * Creates the store.
   *
   * @param deciding - returns the account id of the person who decides
   */
  constructor(deciding: () => string) {
    this.deciding = deciding;
  }

  /**
   * Returns the test's side.
   *
   * @returns the controls
   */
  controls(): FakeSuggestions {
    return {
      add: (suggestion) => this.add(suggestion),
      markStale: (id) => this.change(id, (suggestion) => ({ ...suggestion, status: "STALE" })),
      answerNextAccept: (id, answer) => {
        this.answers.set(id, answer);
      },
      list: () => this.all,
      decisions: () => this.log,
    };
  }

  /**
   * Returns a document's open and stale suggestions; the same object until they change.
   *
   * @param _projectId - the project, unused: the fake host has one
   * @param documentId - the document
   * @returns the state
   */
  state(_projectId: string, documentId: string): SuggestionsState {
    let state = this.states.get(documentId);
    if (state === undefined) {
      state = Object.freeze({
        status: "ready",
        suggestions: Object.freeze(this.all.filter((suggestion) => suggestion.documentId === documentId && (suggestion.status === "OPEN" || suggestion.status === "STALE"))),
      });
      this.states.set(documentId, state);
    }
    return state;
  }

  /**
   * Follows a document's suggestions.
   *
   * @param _projectId - the project, unused
   * @param documentId - the document
   * @param listener - called after they changed
   * @returns a function that stops listening
   */
  subscribe(_projectId: string, documentId: string, listener: () => void): () => void {
    let set = this.listeners.get(documentId);
    if (set === undefined) {
      set = new Set();
      this.listeners.set(documentId, set);
    }
    const entry = (): void => listener();
    set.add(entry);
    const subscribed = set;
    return () => {
      subscribed.delete(entry);
    };
  }

  /**
   * Accepts a suggestion: an open one is accepted unless an answer was scripted, a stale one stays stale.
   *
   * @param _projectId - the project, unused
   * @param id - the suggestion
   * @returns what became of it
   */
  accept(_projectId: string, id: string): Promise<SuggestionAcceptance> {
    this.log.push({ id, decision: "accept" });
    const suggestion = this.all.find((each) => each.id === id);
    if (suggestion === undefined) {
      return Promise.resolve({ status: "refused", reason: "The suggestion does not exist." });
    }
    if (suggestion.status === "STALE") {
      return Promise.resolve({ status: "stale" });
    }
    if (suggestion.status !== "OPEN") {
      return Promise.resolve({ status: "refused", reason: "The suggestion was decided already." });
    }
    const scripted = this.answers.get(id);
    this.answers.delete(id);
    if (scripted !== undefined && scripted.status !== "accepted") {
      if (scripted.status === "stale") {
        this.change(id, (each) => ({ ...each, status: "STALE" }));
      }
      return Promise.resolve(scripted);
    }
    const version = scripted?.version ?? ++this.version;
    this.change(id, (each) => ({ ...each, status: "ACCEPTED", decidedBy: this.deciding(), decidedAt: new Date(0).toISOString(), acceptedVersion: version }));
    return Promise.resolve({ status: "accepted", version });
  }

  /**
   * Rejects an open or stale suggestion.
   *
   * @param _projectId - the project, unused
   * @param id - the suggestion
   * @returns a promise that settles at once
   */
  reject(_projectId: string, id: string): Promise<void> {
    this.log.push({ id, decision: "reject" });
    this.change(id, (each) => (each.status === "OPEN" || each.status === "STALE"
      ? { ...each, status: "REJECTED", decidedBy: this.deciding(), decidedAt: new Date(0).toISOString() }
      : each));
    return Promise.resolve();
  }

  /**
   * Accepts every open suggestion of a call in a document, each on its own.
   *
   * @param projectId - the project
   * @param documentId - the document
   * @param callId - the call
   * @returns what became of each, by id
   */
  async acceptAll(projectId: string, documentId: string, callId: string): Promise<Readonly<Record<string, SuggestionAcceptance>>> {
    const results: Record<string, SuggestionAcceptance> = {};
    for (const suggestion of this.all.filter((each) => each.documentId === documentId && each.callId === callId && each.status === "OPEN")) {
      results[suggestion.id] = await this.accept(projectId, suggestion.id);
    }
    return results;
  }

  /**
   * Rejects every stale suggestion of a document at once.
   *
   * @param _projectId - the project, unused
   * @param documentId - the document
   * @returns how many were rejected
   */
  async clearStale(_projectId: string, documentId: string): Promise<number> {
    const stale = this.all.filter((each) => each.documentId === documentId && each.status === "STALE");
    for (const suggestion of stale) {
      await this.reject(_projectId, suggestion.id);
    }
    return stale.length;
  }

  /**
   * Adds a suggestion, as an agent's call does, and tells the document's listeners.
   *
   * @param suggestion - the suggestion
   */
  private add(suggestion: Suggestion): void {
    this.all = [...this.all.filter((each) => each.id !== suggestion.id), suggestion];
    this.changed(suggestion.documentId);
  }

  /**
   * Changes one suggestion and tells its document's listeners.
   *
   * @param id - the suggestion
   * @param update - the change
   */
  private change(id: string, update: (suggestion: Suggestion) => Suggestion): void {
    const suggestion = this.all.find((each) => each.id === id);
    if (suggestion === undefined) {
      return;
    }
    const next = update(suggestion);
    this.all = this.all.map((each) => (each === suggestion ? next : each));
    this.changed(next.documentId);
  }

  /**
   * Drops a document's state and tells its listeners.
   *
   * @param documentId - the document, `null` for a proposed creation, which no document lists
   */
  private changed(documentId: string | null): void {
    if (documentId === null) {
      return;
    }
    this.states.delete(documentId);
    for (const listener of [...(this.listeners.get(documentId) ?? [])]) {
      listener();
    }
  }
}
