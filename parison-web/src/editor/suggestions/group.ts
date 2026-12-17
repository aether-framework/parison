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
 * How the inbox orders suggestions for a person: by the agent that made them, then by the run (one tool call) they
 * came from, with the painted chunks of one layer shown as one change.
 *
 * @packageDocumentation
 */

import type { AgentReference, CellsSuggestion, Suggestion } from "@parison/module-sdk";

/**
 * One change as the inbox shows it: a single suggestion, or the painted chunks of one layer in one run, which the
 * person reads as one area of painting.
 */
export interface InboxItem {
  /** A key that stays the same while the item exists. */
  readonly key: string;
  /** The suggestions, at least one, oldest first; more than one only for painted chunks. */
  readonly suggestions: readonly Suggestion[];
  /** Whether it can still be accepted (`OPEN`) or its base changed meanwhile (`STALE`). */
  readonly status: "OPEN" | "STALE";
  /** The document it changes, or `null` for a proposed creation. */
  readonly documentId: string | null;
}

/** The changes of one tool call: what an agent did in one step. */
export interface InboxRun {
  /** The tool call. */
  readonly callId: string;
  /** When the first of its suggestions was proposed, as an ISO 8601 instant. */
  readonly created: string;
  /** The reason every one of its suggestions gives, or `null` when they give none or different ones. */
  readonly reason: string | null;
  /** Its changes, the open ones first, each group oldest first. */
  readonly items: readonly InboxItem[];
  /** How many suggestions can still be accepted. */
  readonly open: number;
  /** How many went out of date. */
  readonly stale: number;
  /** The documents it changes, in the order they first appear. */
  readonly documentIds: readonly string[];
}

/** The suggestions of one agent. */
export interface InboxAgent {
  /** The agent, with the person it acts for. */
  readonly agent: AgentReference;
  /** Its runs, the latest first. */
  readonly runs: readonly InboxRun[];
  /** How many of its suggestions can still be accepted. */
  readonly open: number;
  /** How many went out of date. */
  readonly stale: number;
}

/**
 * Returns the key under which painted chunks of one run are shown together.
 *
 * @param suggestion - a painted chunk
 * @returns the key: document, grid kind, layer and status
 */
function cellsKey(suggestion: CellsSuggestion): string {
  return `cells\u0000${suggestion.documentId ?? ""}\u0000${suggestion.target.part}\u0000${suggestion.target.layer}\u0000${suggestion.status}`;
}

/**
 * Orders suggestions by agent and run.
 *
 * @remarks
 * Only open and stale suggestions are shown; decided ones are left out. Agents come in the order of their latest
 * suggestion, the latest first, and so do the runs of an agent, since what an agent just did is what the person comes
 * to look at. Inside a run the open changes come before the stale ones, each in the order they were proposed.
 *
 * @example
 * ```ts
 * const agents = groupInbox(state.suggestions);
 * agents[0]?.runs[0]?.items[0]?.suggestions; // the first change of the latest run of the most recent agent
 * ```
 *
 * @param suggestions - the suggestions, oldest first, as the server lists them
 * @param documentId - shows only those of one document, or `null` for all
 * @returns the agents
 */
export function groupInbox(suggestions: readonly Suggestion[], documentId: string | null = null): readonly InboxAgent[] {
  const agents = new Map<string, { agent: AgentReference; runs: Map<string, Suggestion[]>; latest: string }>();
  for (const suggestion of suggestions) {
    if (suggestion.status !== "OPEN" && suggestion.status !== "STALE") {
      continue;
    }
    if (documentId !== null && suggestion.documentId !== documentId) {
      continue;
    }
    const key = suggestion.agent.connectionId;
    let agent = agents.get(key);
    if (agent === undefined) {
      agent = { agent: suggestion.agent, runs: new Map(), latest: suggestion.created };
      agents.set(key, agent);
    }
    if (suggestion.created > agent.latest) {
      agent.latest = suggestion.created;
    }
    const run = agent.runs.get(suggestion.callId);
    if (run === undefined) {
      agent.runs.set(suggestion.callId, [suggestion]);
    } else {
      run.push(suggestion);
    }
  }
  return [...agents.values()]
    .sort((left, right) => (left.latest === right.latest ? 0 : left.latest > right.latest ? -1 : 1))
    .map((agent) => {
      const runs = [...agent.runs.entries()].map(([callId, members]) => runOf(callId, members));
      runs.sort((left, right) => (latestOf(left) === latestOf(right) ? 0 : latestOf(left) > latestOf(right) ? -1 : 1));
      return {
        agent: agent.agent,
        runs,
        open: runs.reduce((sum, run) => sum + run.open, 0),
        stale: runs.reduce((sum, run) => sum + run.stale, 0),
      };
    });
}

/**
 * Returns when the last change of a run was proposed.
 *
 * @param run - the run
 * @returns the instant
 */
function latestOf(run: InboxRun): string {
  let latest = run.created;
  for (const item of run.items) {
    for (const suggestion of item.suggestions) {
      if (suggestion.created > latest) {
        latest = suggestion.created;
      }
    }
  }
  return latest;
}

/**
 * Builds a run from its suggestions.
 *
 * @param callId - the tool call
 * @param members - its suggestions, oldest first
 * @returns the run
 */
function runOf(callId: string, members: readonly Suggestion[]): InboxRun {
  const items: { key: string; suggestions: Suggestion[]; status: "OPEN" | "STALE"; documentId: string | null }[] = [];
  const painted = new Map<string, Suggestion[]>();
  for (const suggestion of members) {
    const status = suggestion.status === "STALE" ? "STALE" : "OPEN";
    if (suggestion.kind === "CELLS") {
      const key = cellsKey(suggestion);
      const known = painted.get(key);
      if (known !== undefined) {
        known.push(suggestion);
        continue;
      }
      const group = [suggestion];
      painted.set(key, group);
      items.push({ key: `${callId}\u0000${key}`, suggestions: group, status, documentId: suggestion.documentId });
      continue;
    }
    items.push({ key: suggestion.id, suggestions: [suggestion], status, documentId: suggestion.documentId });
  }
  const ordered = [...items.filter((item) => item.status === "OPEN"), ...items.filter((item) => item.status === "STALE")];
  const reasons = new Set(members.map((member) => member.reason));
  const [reason] = reasons;
  const documentIds: string[] = [];
  for (const member of members) {
    if (member.documentId !== null && !documentIds.includes(member.documentId)) {
      documentIds.push(member.documentId);
    }
  }
  return {
    callId,
    created: members[0]?.created ?? "",
    reason: reasons.size === 1 && reason !== undefined ? reason : null,
    items: ordered,
    open: members.filter((member) => member.status === "OPEN").length,
    stale: members.filter((member) => member.status === "STALE").length,
    documentIds,
  };
}
