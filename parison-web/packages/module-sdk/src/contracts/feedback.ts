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
 * The shapes of the host's feedback: toasts, confirmations and a view's own state.
 *
 * @packageDocumentation
 */

/**
 * How a toast is colored and announced: errors are announced assertively, everything else politely.
 *
 * @category Shell
 */
export type ToastKind = "info" | "success" | "error";

/**
 * The one action a toast can offer, such as "Undo".
 *
 * @remarks
 * A toast with an action stays for ten seconds and pauses while the pointer or focus is on it.
 *
 * @category Shell
 */
export interface ToastAction {
  /** The button's text, already translated. */
  readonly label: string;
  /**
   * Runs when the user chooses the action; the toast closes afterwards.
   */
  readonly run: () => void;
}

/**
 * A short notice in the shell's toaster.
 *
 * @remarks
 * Toasts are for news the user can miss without harm: a change merged, a removal that can be undone. Anything the user
 * must decide goes into a confirmation instead. Messages are translated by the caller.
 *
 * @example
 * ```ts
 * const toast = useToast();
 * toast({ message: t("removed", { count: ids.length }), action: { label: t("undo"), run: () => history.undo() } });
 * ```
 *
 * @category Shell
 */
export interface Toast {
  /** The text, already translated. */
  readonly message: string;
  /**
   * The kind.
   *
   * @defaultValue "info"
   */
  readonly kind?: ToastKind;
  /**
   * The action the toast offers.
   *
   * @defaultValue no action
   */
  readonly action?: ToastAction;
}

/**
 * A question the user answers with yes or no, shown by the shell as a modal dialog.
 *
 * @example
 * ```ts
 * const confirm = useConfirm();
 * if (await confirm({ title: t("removeLocale.title"), confirmLabel: t("remove"), destructive: true })) { … }
 * ```
 *
 * @category Shell
 */
export interface ConfirmRequest {
  /** The question, already translated; the dialog's heading. */
  readonly title: string;
  /**
   * One or two sentences that say what follows from confirming.
   *
   * @defaultValue no description
   */
  readonly description?: string;
  /**
   * One sentence that states what is lost by confirming, shown under the description, in the problem tone when
   * {@link ConfirmRequest.destructive} is set. The host passes it through unchanged.
   *
   * @defaultValue no consequence
   */
  readonly consequence?: string;
  /** The text of the confirming button, a verb such as "Remove". */
  readonly confirmLabel: string;
  /**
   * The text of the canceling button.
   *
   * @defaultValue the host's word for cancel
   */
  readonly cancelLabel?: string;
  /**
   * Whether confirming destroys something; the confirming button is then styled as destructive and the dialog
   * focuses the canceling button first.
   *
   * @defaultValue false
   */
  readonly destructive?: boolean;
}

/**
 * Sets a view state: to a value, or to the result of a function of the current value, as React's state setters do.
 *
 * @typeParam S - the state
 * @category Context
 */
export type ViewStateSetter<S> = (next: S | ((current: S) => S)) => void;
