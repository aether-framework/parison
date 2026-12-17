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
 * The hooks for the host's toasts and confirmations.
 *
 * @packageDocumentation
 */

import { useCallback } from "react";

import type { ConfirmRequest, Toast } from "../contracts/feedback.ts";
import { useHostBridge } from "../host/bridge-helpers.ts";

/**
 * Returns the function that shows a toast in the shell's toaster.
 *
 * @returns the function; stable for the lifetime of the host
 * @throws Error if called outside the host's provider
 * @category Shell
 */
export function useToast(): (toast: Toast) => void {
  const bridge = useHostBridge("useToast");
  return useCallback((toast: Toast) => bridge.toast(toast), [bridge]);
}

/**
 * Returns the function that asks the user a yes-or-no question in the shell's modal dialog.
 *
 * @example
 * ```ts
 * const confirm = useConfirm();
 * const remove = async () => {
 *   if (await confirm({ title: t("remove.title"), confirmLabel: t("remove.confirm"), destructive: true })) {
 *     document.change((table) => removeLocale(table, locale));
 *   }
 * };
 * ```
 *
 * @returns the function, whose promise resolves to `true` when the user confirmed; stable for the lifetime of the
 *   host
 * @throws Error if called outside the host's provider
 * @category Shell
 */
export function useConfirm(): (request: ConfirmRequest) => Promise<boolean> {
  const bridge = useHostBridge("useConfirm");
  return useCallback((request: ConfirmRequest) => bridge.confirm(request), [bridge]);
}
