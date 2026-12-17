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
 * How long the server keeps the content history, read once per page.
 *
 * @packageDocumentation
 */

import { useContext, useEffect, useState } from "react";

import type { HostBridge } from "../contracts/host.ts";
import { HostContext } from "../host/bridge-helpers.ts";
import type { HistoryRetention } from "./types.ts";

/** What a read of the retention gave, or will give. */
interface RetentionRead {
  /** The read. */
  readonly done: Promise<HistoryRetention | null>;
  /** The answer once it arrived; `undefined` before. */
  value: HistoryRetention | null | undefined;
}

/**
 * The reads by the bridge's read function: a view's bridge may be a copy of the shell's, and the copy shares the
 * function, so the page reads the retention once.
 */
const reads = new WeakMap<HostBridge["readHistoryRetention"], RetentionRead>();

/**
 * Reads the retention through a bridge once, sharing the read with every later caller.
 *
 * @param bridge - the bridge
 * @returns the read
 */
function readOf(bridge: HostBridge): RetentionRead {
  const read = bridge.readHistoryRetention;
  let known = reads.get(read);
  if (known === undefined) {
    const made: RetentionRead = {
      done: Promise.resolve()
        .then(() => bridge.readHistoryRetention())
        .then(
          (value) => value,
          () => null,
        ),
      value: undefined,
    };
    void made.done.then((value) => {
      made.value = value;
    });
    reads.set(read, made);
    known = made;
  }
  return known;
}

/**
 * Returns how long the server keeps the content history, or `null` while it is not known.
 *
 * @remarks
 * For the line under a history that tells people how far back it reaches; the kit's `HistoryList` uses it for its
 * default line. The server's administrator sets both bounds, so a module never states them from memory. The value is
 * read once per page and is the same for every caller; it is `null` before it arrives, outside the host, and when the
 * server does not say.
 *
 * @example
 * ```tsx
 * const retention = useHistoryRetention();
 * const line = retention === null ? null : t("history.kept", { days: retention.days, count: retention.maxPerPath });
 * ```
 *
 * @returns the retention, or `null`
 * @category History
 */
export function useHistoryRetention(): HistoryRetention | null {
  const bridge = useContext(HostContext);
  const read = bridge === null ? null : readOf(bridge);
  const [, setArrived] = useState(0);
  useEffect(() => {
    if (read === null || read.value !== undefined) {
      return undefined;
    }
    let live = true;
    void read.done.then(() => {
      if (live) {
        setArrived((count) => count + 1);
      }
    });
    return () => {
      live = false;
    };
  }, [read]);
  return read?.value ?? null;
}
