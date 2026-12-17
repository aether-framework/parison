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
 * The toaster: where toasts appear.
 *
 * @packageDocumentation
 */

import type { ToastKind } from "@parison/module-sdk";
import { CircleAlert, CircleCheck, Info, X, type LucideIcon } from "lucide-react";
import { Toast as Radix } from "radix-ui";
import { useCallback, useEffect, useRef, useSyncExternalStore, type ReactElement } from "react";

import { Button } from "../controls/button.tsx";
import { IconButton } from "../controls/icon-button.tsx";
import { useUiT } from "../lib/messages.ts";
import { toastStore, type ToastEntry, type ToastStore } from "./toast.ts";

/**
 * The properties of {@link Toaster}.
 */
export interface ToasterProps {
  /**
   * The store whose toasts to show.
   *
   * @defaultValue the shell's `toastStore`
   */
  readonly store?: ToastStore;
  /**
   * Holds the toasts back: none is shown, announced or timed out until this turns `false`, and each then has its full
   * time. For while something covers the whole window.
   *
   * @defaultValue false
   */
  readonly held?: boolean;
}

/** No toasts, as shown while they are held back. */
const NO_TOASTS: readonly ToastEntry[] = [];

/**
 * How long a toast stays, in milliseconds, while the pointer is elsewhere and nothing in it has the focus.
 *
 * @remarks
 * A toast with an action, such as "Undo", stays ten seconds, long enough to read what happened and decide. The time
 * stops while the pointer is over the toast or the focus is in the toasts, and restarts in full when both have left.
 */
export const TOAST_DURATION_MS = { plain: 5_000, error: 8_000, action: 10_000 } as const;

/**
 * The key that moves the focus to the toasts, as `KeyboardEvent.key` names it.
 *
 * @remarks
 * A function key types no character on any platform and keyboard layout. Not Radix's default F8, which editors use to
 * move between problems.
 */
export const TOAST_HOTKEY = "F6";

/** Never matches a key: Radix's own hotkey handling is replaced by the toaster's, which knows whether toasts show. */
const NO_RADIX_HOTKEY: string[] = [];

/** The icon and its color per kind; the icon repeats what the text says and is hidden from assistive technology. */
const KIND: Readonly<Record<ToastKind, { readonly icon: LucideIcon; readonly color: string }>> = {
  info: { icon: Info, color: "text-state-progress-text" },
  success: { icon: CircleCheck, color: "text-state-done-text" },
  error: { icon: CircleAlert, color: "text-state-problem-text" },
};

/**
 * Returns how long a toast stays.
 *
 * @param toast - the toast
 * @returns the duration in milliseconds: ten seconds with an action, else longer for an error than for the rest
 */
export function toastDuration(toast: ToastEntry): number {
  if (toast.action !== undefined) {
    return TOAST_DURATION_MS.action;
  }
  return toast.kind === "error" ? TOAST_DURATION_MS.error : TOAST_DURATION_MS.plain;
}

/**
 * Shows the toasts of a store at the bottom of the window and times them out.
 *
 * @remarks
 * Errors are announced assertively, everything else politely. A toast stays while the pointer is over it or it has
 * the focus, and one with an action, such as "Undo", stays ten seconds and is announced, politely, with the key that
 * reaches it. The action is a shortcut only: whatever it does must also be possible elsewhere, because a toast can
 * time out, be dismissed or be pushed out by newer ones. The shell renders one toaster; a module never renders its own.
 *
 * The toasts stack at the bottom right, the newest at the bottom, on dense glass. F6 moves the focus to them while
 * any show (from anywhere, also a text field, since the key types nothing), and Escape or a swipe to the right
 * dismisses one. Choosing a toast's action runs it and closes the toast; a closed toast is removed from the store.
 * When the toast that closes held the focus, the focus returns to the element that had it before F6 moved it, if that
 * element is still in the document, so a keyboard user who chose Undo continues where they were.
 *
 * @example
 * ```tsx
 * <Toaster store={toastStore} />
 * ```
 *
 * @param props - the store and whether the toasts are held back
 * @returns the toaster
 */
export function Toaster({ store = toastStore, held = false }: ToasterProps): ReactElement {
  const t = useUiT();
  const subscribe = useCallback((listener: () => void) => store.subscribe(listener), [store]);
  const snapshot = useCallback(() => store.getSnapshot(), [store]);
  const stored = useSyncExternalStore(subscribe, snapshot, snapshot);
  const toasts = held ? NO_TOASTS : stored;
  const viewport = useRef<HTMLOListElement>(null);
  const before = useRef<HTMLElement | null>(null);
  const showing = toasts.length > 0;
  useEffect(() => {
    if (!showing) {
      return undefined;
    }
    const onKeyDown = (event: KeyboardEvent): void => {
      if (event.key === TOAST_HOTKEY && !event.altKey && !event.ctrlKey && !event.metaKey && !event.shiftKey) {
        event.preventDefault();
        const active = document.activeElement;
        if (active instanceof HTMLElement && viewport.current?.contains(active) !== true) {
          before.current = active;
        }
        viewport.current?.focus();
      }
    };
    document.addEventListener("keydown", onKeyDown);
    return () => document.removeEventListener("keydown", onKeyDown);
  }, [showing]);
  return (
    <Radix.Provider swipeDirection="right" label={t("notification")}>
      {toasts.map((toast) => (
        <ToastItem
          key={toast.id}
          toast={toast}
          onClosed={() => {
            const focused = viewport.current?.contains(document.activeElement) === true;
            store.dismiss(toast.id);
            const target = before.current;
            if (focused && target?.isConnected === true) {
              target.focus();
            }
          }}
          dismissLabel={t("dismiss")}
          actionHint={toast.action === undefined ? "" : t("toastAction", { hotkey: TOAST_HOTKEY, label: toast.action.label })}
        />
      ))}
      <Radix.Viewport
        ref={viewport}
        hotkey={NO_RADIX_HOTKEY}
        label={t("notifications", { hotkey: TOAST_HOTKEY })}
        className="pointer-events-none fixed right-0 bottom-0 z-[100] flex max-h-dvh w-[min(24rem,100vw)] flex-col gap-2 p-4 outline-none"
      />
    </Radix.Provider>
  );
}

/**
 * The properties of {@link ToastItem}.
 */
interface ToastItemProps {
  /** The toast. */
  readonly toast: ToastEntry;
  /** Called once the toast closed, by time, by Escape, by a swipe, by its close button or by its action. */
  readonly onClosed: () => void;
  /** The label of the close button, already translated. */
  readonly dismissLabel: string;
  /** The sentence announced in place of the action button, which says how to reach it; empty without an action. */
  readonly actionHint: string;
}

/**
 * One toast on dense glass: the kind's icon, the message, the action if there is one, and a close button.
 *
 * @param props - the toast, what happens when it closed, the close button's label and the action's hint
 * @returns the toast
 */
function ToastItem({ toast, onClosed, dismissLabel, actionHint }: ToastItemProps): ReactElement {
  const kind = KIND[toast.kind ?? "info"];
  const Icon = kind.icon;
  return (
    <Radix.Root
      type={toast.kind === "error" ? "foreground" : "background"}
      duration={toastDuration(toast)}
      onOpenChange={(open) => (open ? undefined : onClosed())}
      className={
        "glass-pane-strong pointer-events-auto flex items-start gap-2.5 rounded-[12px] py-2.5 pr-2.5 pl-3 text-ui text-foreground "
        + "data-[state=open]:animate-in data-[state=open]:fade-in-0 data-[state=open]:slide-in-from-bottom-2 "
        + "motion-reduce:data-[state=open]:animate-none "
        + "data-[swipe=move]:translate-x-[var(--radix-toast-swipe-move-x)] data-[swipe=cancel]:translate-x-0 "
        + "data-[swipe=cancel]:transition-transform motion-reduce:data-[swipe=cancel]:transition-none data-[swipe=end]:hidden"
      }
    >
      <Icon aria-hidden className={`mt-0.5 size-4 shrink-0 ${kind.color}`} />
      <Radix.Description className="min-w-0 flex-1 text-pretty break-words">{toast.message}</Radix.Description>
      {toast.action === undefined ? null : (
        <Radix.Action altText={actionHint} asChild>
          <Button type="button" variant="secondary" size="sm" className="h-7 shrink-0 rounded-[7px] px-2.5 text-ui font-medium" onClick={toast.action.run}>
            {toast.action.label}
          </Button>
        </Radix.Action>
      )}
      <Radix.Close asChild>
        <IconButton label={dismissLabel} icon={<X />} className="size-6 shrink-0 [&_svg:not([class*='size-'])]:size-3.5" />
      </Radix.Close>
    </Radix.Root>
  );
}
