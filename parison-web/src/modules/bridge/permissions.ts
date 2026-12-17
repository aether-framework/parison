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
 * The person's permissions in a project, for what the shell mounts outside a document view.
 *
 * @packageDocumentation
 */

import type { Permissions } from "@parison/module-sdk";
import { useCallback, useRef, useSyncExternalStore } from "react";

import { moduleRuntime } from "@/modules/runtime/runtime";

/**
 * Follows the person's permissions in a project.
 *
 * @param projectId - the project
 * @returns the permissions, as last known
 */
export function usePermissionsOf(projectId: string): Permissions {
  const { bridge } = moduleRuntime();
  const last = useRef<Permissions | null>(null);
  const subscribe = useCallback((listener: () => void) => bridge.subscribePermissions(projectId, listener), [bridge, projectId]);
  const read = useCallback((): Permissions => {
    const next = bridge.permissions(projectId);
    const previous = last.current;
    // The bridge may return a new object on every read; keep the last one while nothing changed.
    if (previous !== null && previous.role === next.role && previous.canEdit === next.canEdit) {
      return previous;
    }
    last.current = next;
    return next;
  }, [bridge, projectId]);
  return useSyncExternalStore(subscribe, read, read);
}
