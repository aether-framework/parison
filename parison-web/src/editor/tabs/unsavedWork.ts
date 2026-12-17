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
 * What counts as unsaved work of an open document, for the tab marks and the question before closing.
 *
 * @packageDocumentation
 */

import type { DocumentStoreSnapshot } from "@parison/module-sdk/host";

/**
 * Tells whether a store holds changes that have not reached the server, conflicts aside.
 *
 * @remarks
 * Counts everything the document saves, whichever of its stores holds it: the content's own changes
 * (`handle.dirty`), and whatever the save state still reports as on its way or failed. A document stored in parts
 * reports its unsaved parts through the save state alone, so `handle.dirty` is not enough to ask. Conflicts are a
 * separate thing to ask about: they are not sent by a save, and a save state may read "saved" beside them.
 *
 * @param snapshot - the store's snapshot
 * @returns `true` while a save has something to send, is under way, or failed
 */
export function holdsUnsavedChanges(snapshot: DocumentStoreSnapshot): boolean {
  const status = snapshot.handle.saveState.status;
  return snapshot.handle.dirty || status === "pending" || status === "saving" || status === "failed";
}
