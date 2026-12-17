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
 * The hook that lists a view's keyboard shortcuts in the shell's shortcut sheet.
 *
 * @packageDocumentation
 */

import { useEffect } from "react";

import type { ViewShortcutGroup } from "../contracts/context.ts";
import { useActingModule, useViewScope } from "../host/bridge-helpers.ts";

/**
 * Lists the view's keyboard shortcuts in the shortcut sheet, which the person opens with `?` anywhere in the project.
 *
 * @remarks
 * The sheet is for reference; teach the frequent keys where they are used, for example in a footer of hints. List
 * the shortcuts the view has now, in the interface language, grouped the way the person thinks of them, such as one
 * group per region of the view. The sheet shows them under the shell's own keys, such as save and undo, and drops
 * them when the view unmounts. Passing an equal list again costs nothing.
 *
 * @example
 * ```tsx
 * const t = messages.useT();
 * useShortcuts([
 *   { title: t("keys.map"), shortcuts: [{ keys: "B", action: t("keys.brush") }, { keys: "E", action: t("keys.eraser") }] },
 * ]);
 * ```
 *
 * @param groups - the shortcuts by group; `null` or empty for none
 * @throws Error if called outside a module view
 * @category Shell
 */
export function useShortcuts(groups: readonly ViewShortcutGroup[] | null): void {
  const { scope, bridge } = useViewScope("useShortcuts");
  const acting = useActingModule() ?? scope.moduleId;
  const documentId = scope.context.document.id;
  const key = groups === null || groups.length === 0 ? null : JSON.stringify(groups);
  useEffect(() => {
    if (key === null) {
      bridge.reportShortcuts(documentId, acting, null);
      return undefined;
    }
    bridge.reportShortcuts(documentId, acting, JSON.parse(key) as readonly ViewShortcutGroup[]);
    return () => bridge.reportShortcuts(documentId, acting, null);
  }, [bridge, documentId, acting, key]);
}
