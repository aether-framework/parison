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
 * The state of the toaster: which toasts are showing.
 *
 * @packageDocumentation
 */

import type { Toast } from "@parison/module-sdk";

/**
 * A toast that is showing.
 */
export interface ToastEntry extends Toast {
  /** The id the store gave the toast, unique within the store. */
  readonly id: string;
}

/**
 * The toasts that are showing, as an external store for `useSyncExternalStore`.
 *
 * @remarks
 * The store only holds state; the {@link Toaster} times toasts out and removes them. Snapshots are immutable and
 * stable between changes.
 */
export interface ToastStore {
  /**
   * Shows a toast.
   *
   * @param toast - the toast
   * @returns the toast's id
   */
  show(toast: Toast): string;
  /**
   * Removes a toast; does nothing when it is not showing.
   *
   * @param id - the toast's id
   */
  dismiss(id: string): void;
  /**
   * Removes every toast, shown or held back; does nothing when none is showing.
   */
  clear(): void;
  /**
   * Returns the toasts showing, oldest first.
   *
   * @returns the toasts; the same array until something changes
   */
  getSnapshot(): readonly ToastEntry[];
  /**
   * Listens for changes.
   *
   * @param listener - called after each change
   * @returns a function that stops listening
   */
  subscribe(listener: () => void): () => void;
}

/**
 * How many toasts a store keeps at most; showing one more drops the oldest that is not an error, so a burst of
 * notices never covers the window and never pushes out a failure the user has not read.
 */
export const MAX_TOASTS = 5;

/**
 * Cuts a list of toasts down to {@link MAX_TOASTS}: the oldest toasts that are not errors go first, and only when every
 * toast is an error, the oldest errors.
 *
 * @param toasts - the toasts, oldest first
 * @returns the toasts kept, oldest first
 */
function keepNewest(toasts: readonly ToastEntry[]): readonly ToastEntry[] {
  let kept = toasts;
  while (kept.length > MAX_TOASTS) {
    const victim = kept.findIndex((toast) => toast.kind !== "error");
    const index = victim === -1 ? 0 : victim;
    kept = [...kept.slice(0, index), ...kept.slice(index + 1)];
  }
  return kept;
}

/**
 * Creates an empty toast store.
 *
 * @remarks
 * Ids are `toast-1`, `toast-2` and so on, counted per store and never reused. A toast is copied when shown, so a
 * caller that changes its object afterwards changes nothing that shows. At most {@link MAX_TOASTS} toasts are kept;
 * showing another drops the oldest one that is not an error, else the oldest error. Listeners are called
 * synchronously after each change, in the order they subscribed; a listener that subscribes or unsubscribes during a
 * notification takes effect from the next change.
 * Unsubscribing twice does nothing.
 *
 * @example
 * ```ts
 * const store = createToastStore();
 * const id = store.show({ message: "Saved", kind: "success" });
 * store.getSnapshot(); // [{ id, message: "Saved", kind: "success" }]
 * store.dismiss(id);
 * ```
 *
 * @returns the store
 */
export function createToastStore(): ToastStore {
  let toasts: readonly ToastEntry[] = [];
  let counter = 0;
  const listeners = new Set<() => void>();
  const notify = (): void => {
    for (const listener of [...listeners]) {
      listener();
    }
  };
  return {
    show(toast) {
      counter += 1;
      const id = `toast-${counter}`;
      toasts = keepNewest([...toasts, { ...toast, id }]);
      notify();
      return id;
    },
    dismiss(id) {
      const remaining = toasts.filter((toast) => toast.id !== id);
      if (remaining.length !== toasts.length) {
        toasts = remaining;
        notify();
      }
    },
    clear() {
      if (toasts.length > 0) {
        toasts = [];
        notify();
      }
    },
    getSnapshot() {
      return toasts;
    },
    subscribe(listener) {
      const subscription = (): void => listener();
      listeners.add(subscription);
      return () => {
        listeners.delete(subscription);
      };
    },
  };
}

/**
 * The shell's toast store, which the shell's {@link Toaster} shows and the SDK's `useToast` feeds.
 */
export const toastStore: ToastStore = createToastStore();
