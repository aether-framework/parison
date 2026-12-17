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

import { BACKUP_KEY_PREFIX, type BackupReason, type DocumentRead, type DocumentStore } from "@parison/module-sdk/host";
import { describe, expect, it, vi } from "vitest";

import "@/i18n/i18n";
import { moduleRuntime, openDocument } from "@/modules/runtime/runtime";
import { markUpdateReload } from "@/modules/runtime/updates";

vi.stubGlobal("fetch", async () => new Response(null, { status: 503 }));

// The page was reloaded by the shell for an update: the mark is read when the runtime starts.
markUpdateReload(sessionStorage, Date.now());

/**
 * Builds a read of a document.
 *
 * @param id - the document id
 * @returns the read
 */
function seed(id: string): DocumentRead {
  return {
    summary: {
      id, module: "acme.maps", type: "map", name: "N", version: 1, dataVersion: 1,
      updatedAt: "2026-11-26T09:00:00Z", updatedBy: null, progress: [], work: [],
    },
    content: { title: "a" },
  };
}

/**
 * Leaves a backup of the user `ada` in the browser.
 *
 * @param documentId - the document
 * @param reason - why it was left
 * @param title - the title in the backed-up changes
 * @param slot - the backup's slot
 */
function leaveBackup(documentId: string, reason: BackupReason, title: string, slot: string): void {
  localStorage.setItem(`${BACKUP_KEY_PREFIX}:ada:${documentId}:${slot}`, JSON.stringify({
    // Older than the tabs' lease, so no live tab can still be writing it.
    base: { title: "a" }, mine: { title }, baseVersion: 1, dataVersion: 1, at: new Date(Date.now() - 60_000).toISOString(), reason,
  }));
}

/**
 * Waits until a condition holds, for at most five seconds.
 *
 * @param condition - the condition
 * @param what - what is waited for, for the failure message
 */
async function until(condition: () => boolean, what: string): Promise<void> {
  for (let attempt = 0; attempt < 100; attempt++) {
    if (condition()) {
      return;
    }
    await new Promise((resolve) => setTimeout(resolve, 50));
  }
  throw new Error(`Timed out waiting for ${what}`);
}

/**
 * Opens a document as `ada`, an editor of the project.
 *
 * @param id - the document
 * @returns the store
 */
function open(id: string): DocumentStore {
  moduleRuntime().bridge.setUser({ username: "ada", displayName: "Ada", administrator: false });
  moduleRuntime().bridge.setRole("p1", "EDITOR");
  return openDocument("p1", seed(id), null);
}

describe("backups after the shell's reload for an update", () => {
  it("restores a backup left for the module update without asking", async () => {
    leaveBackup("doc-updated", "moduleUpdated", "kept across the update", "s1");
    const store = open("doc-updated");
    await until(() => (store.getSnapshot().handle.content as { title: string }).title === "kept across the update", "the restore");
    expect(store.getSnapshot().backup).toBeNull();
  });

  it("offers a backup left for any other reason instead", async () => {
    leaveBackup("doc-crashed", "crash", "from a crash", "s1");
    const store = open("doc-crashed");
    await until(() => store.getSnapshot().backup !== null, "the offer");
    await new Promise((resolve) => setTimeout(resolve, 200));
    expect(store.getSnapshot().backup?.reason).toBe("crash");
    expect(store.getSnapshot().handle.content).toEqual({ title: "a" });
  });
});
