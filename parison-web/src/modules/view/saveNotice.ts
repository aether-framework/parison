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
 * The notice that a document was not saved, which goes as soon as it is no longer true.
 *
 * @packageDocumentation
 */

import type { DocumentStore } from "@parison/module-sdk/host";
import { toastStore } from "@parison/ui/shell";

import { moduleRuntime } from "@/modules/runtime/runtime";

/** Stops following each document's notice that shows, and takes the notice away. */
const showing = new WeakMap<DocumentStore, () => void>();

/**
 * Tells whether everything the person did in a document is on the server.
 *
 * @param store - the document's store
 * @returns `false` while a change is unsaved, its save is under way, or a conflict still holds a value of the person's
 */
function allStored(store: DocumentStore): boolean {
  const { dirty, conflicts, saveState } = store.getSnapshot().handle;
  return !dirty && conflicts.length === 0 && saveState.status === "saved";
}

/**
 * Says that a document was not saved, until it is.
 *
 * @remarks
 * The notice follows the document, not the view that raised it: it goes when a later save stored everything, also
 * after the person went to another tab. A save that leaves something behind, such as a value held in a conflict,
 * leaves the notice where it is. A document has one such notice; a new one takes the place of the last.
 *
 * @example
 * ```ts
 * tellNotSaved(store, t("save.failedToast", { name, reason }));
 * ```
 *
 * @param store - the document's store
 * @param message - what to say, translated
 */
export function tellNotSaved(store: DocumentStore, message: string): void {
  showing.get(store)?.();
  const before = new Set(toastStore.getSnapshot().map((toast) => toast.id));
  moduleRuntime().bridge.toast({ message, kind: "error" });
  const id = toastStore.getSnapshot().find((toast) => !before.has(toast.id))?.id;
  if (id === undefined) {
    return;
  }
  const stops: (() => void)[] = [];
  const unfollow = (): void => {
    showing.delete(store);
    stops.splice(0).forEach((stop) => stop());
  };
  const take = (): void => {
    unfollow();
    toastStore.dismiss(id);
  };
  showing.set(store, take);
  stops.push(store.subscribe(() => {
    if (allStored(store)) {
      take();
    }
  }));
  stops.push(toastStore.subscribe(() => {
    if (!toastStore.getSnapshot().some((toast) => toast.id === id)) {
      unfollow();
    }
  }));
}
