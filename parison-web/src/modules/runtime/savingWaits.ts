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
 * Whether saving a document waits for a busy server, as its header says it.
 *
 * @packageDocumentation
 */

import { useCallback, useSyncExternalStore } from "react";

import { moduleRuntime } from "@/modules/runtime/runtime";

/**
 * Follows whether the changes of a document wait because the server has been too busy to take them for a while.
 *
 * @param documentId - the document
 * @returns whether saving waits; `false` without a live channel
 */
export function useSavingWaits(documentId: string): boolean {
  const live = moduleRuntime().bridge.live?.() ?? null;
  const subscribe = useCallback((listener: () => void) => live?.subscribeSavingWaits(listener) ?? ((): void => undefined), [live]);
  const read = useCallback(() => live?.savingWaits(documentId) ?? false, [live, documentId]);
  return useSyncExternalStore(subscribe, read, read);
}
