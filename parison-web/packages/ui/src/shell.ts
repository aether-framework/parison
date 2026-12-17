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
 * The shell's side of the Parison UI kit: the toast store, the toaster that shows it, and the kit's own strings for
 * the shell to register.
 *
 * @remarks
 * Internal to Parison. Only the shell imports this entry point; a module bundle that imports it fails to build, and
 * the import map does not resolve it. A module shows toasts with the SDK's `useToast`, which reaches this store
 * through the shell.
 *
 * @packageDocumentation
 */

export { UI_NAMESPACE, uiMessages } from "./lib/messages.ts";
export { createToastStore, MAX_TOASTS, toastStore } from "./overlays/toast.ts";
export type { ToastEntry, ToastStore } from "./overlays/toast.ts";
export { TOAST_DURATION_MS, TOAST_HOTKEY, Toaster, toastDuration } from "./overlays/toaster.tsx";
export type { ToasterProps } from "./overlays/toaster.tsx";
