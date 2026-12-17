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
 * Tests of how the live channel's word that suggestions changed reaches the inbox and the documents' suggestions.
 *
 * @packageDocumentation
 */

import assert from "node:assert/strict";
import { describe, it } from "node:test";

import type { LiveStatus } from "@parison/module-sdk";

import { forwardSuggestionsChanged, refreshSuggestionsOnReconnect, type SuggestionReaders } from "./live.ts";

/**
 * Readers that record what they were asked to read.
 *
 * @returns the readers and the log
 */
function recording(): { readers: SuggestionReaders; log: string[] } {
  const log: string[] = [];
  return {
    log,
    readers: {
      inbox: { refresh: (projectId) => log.push(`inbox ${projectId}`), refreshAll: () => log.push("inbox all") },
      documents: { refresh: (projectId, documentId) => log.push(`document ${projectId}/${documentId}`), refreshAll: () => log.push("documents all") },
    },
  };
}

describe("suggestion messages", () => {
  it("reach the document and the inbox, and a creation without a document the inbox alone", () => {
    const { readers, log } = recording();
    const forward = forwardSuggestionsChanged(readers);
    forward("p", "d1");
    forward("p", null);
    assert.deepEqual(log, ["document p/d1", "inbox p", "inbox p"]);
  });

  it("read everything again when the channel is back after it was down, but not on the first connection", () => {
    const { readers, log } = recording();
    let status: LiveStatus = "connecting";
    const listeners: (() => void)[] = [];
    const stop = refreshSuggestionsOnReconnect({ status: () => status, subscribeStatus: (listener) => {
      listeners.push(listener);
      return () => listeners.splice(listeners.indexOf(listener), 1);
    } }, readers);
    const become = (next: LiveStatus): void => {
      status = next;
      listeners.forEach((listener) => listener());
    };
    become("online");
    assert.deepEqual(log, []);
    become("offline");
    become("online");
    become("online");
    assert.deepEqual(log, ["inbox all", "documents all"]);
    stop();
    become("offline");
    become("online");
    assert.equal(log.length, 2);
  });
});
