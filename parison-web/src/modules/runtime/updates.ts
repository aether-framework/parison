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
 * Noticing that the server was updated while a tab stayed open, telling an update from a plain restart, and carrying
 * unsaved changes across the reload that follows.
 *
 * @remarks
 * After an update the files the tab loaded may be gone: the shell's hashed chunks and every module's old
 * `/modules/<id>/<version>/` path answer 404. A plain restart of the same version with the same modules leaves every
 * file where it was, so it is no reason to reload. The watcher reads the server's description (its version, its boot
 * id and the fingerprint of its modules) and lets `compareSystem` decide which of the two happened.
 *
 * @packageDocumentation
 */

import type { HostActivity, HostClock } from "@parison/module-sdk/host";

import { compareSystem } from "../../api/system.ts";
import type { SystemInfo } from "../../api/types.ts";

/** How often an open tab asks the server for its description, besides on focus and after a failed load. */
export const UPDATE_CHECK_INTERVAL_MS = 5 * 60 * 1000;

/** The session storage key under which a reload for an update is remembered across it. */
export const RELOAD_MARK_KEY = "parison.reload.update";

/** How long after the marked reload the mark still counts; an older one is stale and ignored. */
export const RELOAD_MARK_TTL_MS = 2 * 60 * 1000;

/** The least time between two checks that focusing the window starts; switching windows often costs one request. */
export const FOCUS_CHECK_INTERVAL_MS = 30 * 1000;

/**
 * What changed in an update, as the notice words it.
 */
export interface ServerUpdate {
  /** The version the server runs now, for example `0.2.0`. */
  readonly version: string;
  /** Whether Parison itself has a new version; `false` when only the set of modules or one of them changed. */
  readonly versionChanged: boolean;
}

/**
 * What the update watcher needs from the shell; tests pass their own.
 */
export interface UpdateWatcherDependencies {
  /**
   * Reads the server's description.
   *
   * @returns the description, or `null` when the server could not be asked
   */
  readonly readSystem: () => Promise<SystemInfo | null>;
  /**
   * The description the page read when it loaded, as the baseline, or absent to take the first one the watcher reads.
   *
   * @remarks
   * The watcher may start long after the page loaded; a server that was updated in between would otherwise go
   * unnoticed. A read that failed, `null`, leaves the first later read as the baseline.
   */
  readonly baseline?: Promise<SystemInfo | null>;
  /** The clock that times the periodic checks. */
  readonly clock: HostClock;
  /**
   * Listens for focus and visibility changes of the window.
   *
   * @param listener - called with each change
   * @returns a function that stops listening
   */
  readonly activity: (listener: (activity: HostActivity) => void) => () => void;
  /**
   * Called once, when Parison or a module was updated since the tab loaded.
   *
   * @param update - the version the server runs now and whether it is new
   */
  readonly onUpdated: (update: ServerUpdate) => void;
  /**
   * Called when the server restarted with the same version and modules after at least one read had failed while it
   * was away, so the shell can say quietly that it is reachable again. A restart nobody noticed is not told.
   */
  readonly onReconnected?: () => void;
}

/**
 * The watcher of the server's description, as {@link createUpdateWatcher} makes it.
 */
export interface UpdateWatcher {
  /**
   * Asks the server now, for example after a module file could not be loaded.
   *
   * @returns a promise that settles when the answer was handled; it never rejects
   */
  check(): Promise<void>;
  /**
   * Tells whether Parison or a module was updated.
   *
   * @returns `true` once an update was seen; a plain restart never counts
   */
  changed(): boolean;
  /**
   * Stops the periodic checks and the focus listener.
   */
  stop(): void;
}

/**
 * Starts watching the server for updates.
 *
 * @remarks
 * The baseline is the description read when the page loaded, or else the first one read. The watcher asks again when
 * the window regains focus, at most once per {@link FOCUS_CHECK_INTERVAL_MS}, every {@link UPDATE_CHECK_INTERVAL_MS}
 * and on {@link UpdateWatcher.check}. A read that fails changes nothing: a server that is down is not yet a new
 * server. When the version or the module fingerprint differs from the baseline, `onUpdated` runs once and the watcher
 * stops. A new boot id alone is a restart: the watcher takes the new description as its baseline and goes on, and
 * tells `onReconnected` only when a read had failed while the server was away.
 *
 * @example
 * ```ts
 * const watcher = createUpdateWatcher({
 *   readSystem: () => getSystem().catch(() => null),
 *   clock,
 *   activity,
 *   onUpdated: (update) => showUpdateNotice(update.version),
 * });
 * loader.onUnreachable = () => void watcher.check();
 * ```
 *
 * @param dependencies - how to read the description, the clock, the window's activity and what to do on a change
 * @returns the watcher
 */
export function createUpdateWatcher(dependencies: UpdateWatcherDependencies): UpdateWatcher {
  let baseline: SystemInfo | null = null;
  let changed = false;
  let stopped = false;
  let failing = false;
  let cancelTimer: () => void = () => undefined;
  let lastCheck = Number.NEGATIVE_INFINITY;
  const baselineRead = (dependencies.baseline ?? Promise.resolve(null)).then(
    (system) => {
      baseline ??= system;
    },
    () => undefined,
  );

  const check = async (): Promise<void> => {
    if (stopped) {
      return;
    }
    lastCheck = dependencies.clock.now();
    await baselineRead;
    let current: SystemInfo | null;
    try {
      current = await dependencies.readSystem();
    } catch {
      current = null;
    }
    if (stopped) {
      return;
    }
    if (current === null) {
      failing = true;
      return;
    }
    const wasFailing = failing;
    failing = false;
    if (baseline === null) {
      baseline = current;
      return;
    }
    const change = compareSystem(baseline, current);
    if (change === "updated") {
      const update: ServerUpdate = { version: current.version, versionChanged: baseline.version !== current.version };
      changed = true;
      stop();
      dependencies.onUpdated(update);
    } else if (change === "restarted") {
      baseline = current;
      if (wasFailing) {
        dependencies.onReconnected?.();
      }
    }
  };

  const tick = (): void => {
    cancelTimer = dependencies.clock.schedule(() => {
      void check().then(() => {
        if (!stopped) {
          tick();
        }
      });
    }, UPDATE_CHECK_INTERVAL_MS);
  };

  const unsubscribe = dependencies.activity((activity) => {
    if (activity === "focus" && dependencies.clock.now() - lastCheck >= FOCUS_CHECK_INTERVAL_MS) {
      void check();
    }
  });

  const stop = (): void => {
    stopped = true;
    cancelTimer();
    unsubscribe();
  };

  void check();
  tick();

  return {
    check,
    changed: () => changed,
    stop,
  };
}

/**
 * Remembers in the session's storage that the page is about to reload because the server was updated.
 *
 * @param storage - the session storage, or `null` when there is none
 * @param now - the current time in milliseconds since the epoch
 */
export function markUpdateReload(storage: Storage | null, now: number): void {
  try {
    storage?.setItem(RELOAD_MARK_KEY, String(now));
  } catch {
    // Without storage the backups are offered instead of restored at once.
  }
}

/**
 * Reads and removes the mark of a reload for an update.
 *
 * @param storage - the session storage, or `null` when there is none
 * @param now - the current time in milliseconds since the epoch
 * @returns `true` when the page was reloaded for an update within {@link RELOAD_MARK_TTL_MS}
 */
export function takeUpdateReload(storage: Storage | null, now: number): boolean {
  try {
    const value = storage?.getItem(RELOAD_MARK_KEY) ?? null;
    if (value === null) {
      return false;
    }
    storage?.removeItem(RELOAD_MARK_KEY);
    const at = Number(value);
    return Number.isFinite(at) && now - at >= 0 && now - at <= RELOAD_MARK_TTL_MS;
  } catch {
    return false;
  }
}
