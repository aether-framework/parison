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
 * Modal dialogs: a general one and the yes-or-no confirmation.
 *
 * @packageDocumentation
 */

import type { ConfirmRequest } from "@parison/module-sdk";
import { TriangleAlert, X } from "lucide-react";
import { AlertDialog as RadixAlertDialog, Dialog as RadixDialog } from "radix-ui";
import { useRef, useState, type FormEvent, type ReactElement, type ReactNode } from "react";

import { Button } from "../controls/button.tsx";
import { MOTION_OPEN } from "../lib/classes.ts";
import { cn } from "../lib/cn.ts";
import { FOCUSABLE, resolveFocusTarget, useDialogFocus, type FocusTarget } from "../lib/focus.ts";
import { IconButton } from "../controls/icon-button.tsx";
import { useUiT } from "../lib/messages.ts";
import { usePortalContainer } from "./portal.tsx";

/** The width of a dialog: 24, 32 or 44 rem at most. */
export type DialogSize = "sm" | "md" | "lg";

/**
 * The classes of the veil behind a modal dialog, fading in unless the user asks for reduced motion.
 *
 * @remarks
 * One layer below the pane, so the veil never covers its dialog, whichever of the two the portal inserts last; menus
 * and popovers opened from the dialog share the pane's layer and stay above the veil.
 */
const OVERLAY = `fixed inset-0 z-40 bg-black/45 ${MOTION_OPEN}`;

/**
 * The classes of a dialog's pane: dense glass centered in the window, a 14 px radius, a 20 px inset, never wider than
 * the window less 1 rem on each side and never taller than it, fading in unless the user asks for reduced motion.
 */
const PANE =
  "glass-pane-strong fixed top-1/2 left-1/2 z-50 flex max-h-[calc(100dvh-2rem)] max-w-[calc(100vw-2rem)] -translate-1/2 flex-col "
  + `rounded-[14px] p-5 text-foreground outline-none ${MOTION_OPEN}`;

/** The widths of the sizes. */
const WIDTH: Readonly<Record<DialogSize, string>> = { sm: "w-[24rem]", md: "w-[32rem]", lg: "w-[44rem]" };

/** The classes of a dialog's heading. */
const TITLE = "text-heading text-pretty";

/** The classes of the sentence under a dialog's heading. */
const DESCRIPTION = "text-ui text-text-secondary text-pretty";

/** The classes of the row of actions at the bottom of a dialog, the main one last. */
const FOOTER = "flex flex-wrap justify-end gap-2";

/** The classes of a dialog's buttons: the shell's 36 px height and 9 px radius. */
const ACTION = "h-9 rounded-[9px]";

/**
 * The properties of {@link Dialog}.
 */
export interface DialogProps {
  /** Whether the dialog is open. */
  readonly open: boolean;
  /** Called when the dialog wants to open or close: Escape, a click outside, or the close button. */
  readonly onOpenChange: (open: boolean) => void;
  /** The heading, already translated; it names the dialog for assistive technology. */
  readonly title: string;
  /**
   * One or two sentences under the heading that describe the dialog for assistive technology.
   *
   * @defaultValue no description
   */
  readonly description?: string;
  /** The body. */
  readonly children?: ReactNode;
  /**
   * The actions at the bottom, usually buttons, the main one last.
   *
   * @defaultValue no footer
   */
  readonly footer?: ReactNode;
  /**
   * Makes the body and the footer one form: Enter in a field submits it, and so does a footer button with
   * `type="submit"`.
   *
   * @remarks
   * Called after the browser's own validation passed (`required`, `pattern` and the like); the kit has already
   * prevented the page from navigating. The dialog stays open until `open` turns `false`.
   *
   * @defaultValue no form
   */
  readonly onSubmit?: () => void;
  /**
   * The element that takes the focus when the dialog opens; a function is called at that moment.
   *
   * @defaultValue the first focusable element of the body, else the first action, else the close button
   */
  readonly initialFocus?: FocusTarget;
  /**
   * The element that takes the focus back when the dialog closes; a function is called at that moment.
   *
   * @defaultValue the element that opened the dialog, as described on {@link Dialog}
   */
  readonly returnFocus?: FocusTarget;
  /**
   * The width.
   *
   * @defaultValue "md"
   */
  readonly size?: DialogSize;
  /** Extra classes for the dialog's pane. */
  readonly className?: string;
  /**
   * Hears Escape while the dialog is the topmost layer, before the dialog asks to close; `event.preventDefault()`
   * keeps it open, such as when Escape first clears a search field inside and only a second Escape closes.
   *
   * @param event - the key event
   * @defaultValue Escape asks to close the dialog
   */
  readonly onEscapeKeyDown?: (event: KeyboardEvent) => void;
}

/**
 * A modal dialog on prism glass: the heading, a body, and actions at the bottom.
 *
 * @remarks
 * Built on the Radix dialog: focus moves into the dialog and is trapped there, Escape and a click outside close it,
 * and the rest of the page is hidden from assistive technology meanwhile. The content is portalled into the
 * container of the nearest `PortalContainerProvider`, else to the end of the document body.
 *
 * Focus goes to `initialFocus`, else to the first focusable element of the body, else to the first action, else to
 * the close button in the top corner; a field with `autoFocus` takes it instead (give only one of the two). When the
 * dialog closes, the focus goes to `returnFocus`, else back to the element that opened the dialog. A dialog opened
 * from a menu entry returns it to the menu's trigger, because the entry is gone with its menu. When the opener has
 * left the document (the dialog removed the row it was opened from), the focus goes to the nearest of the opener's
 * former ancestors that can take it, else to the document body; pass `returnFocus` to choose a better place, such as
 * the next row.
 *
 * With `onSubmit`, the body and the footer form one `form`, so Enter in a field submits. The body scrolls when the
 * dialog would be taller than the window; the heading and the actions stay in place. The dialog is controlled: it
 * closes only when `onOpenChange` sets `open` to `false`.
 *
 * @example
 * ```tsx
 * <Dialog
 *   open={open}
 *   onOpenChange={setOpen}
 *   title={t("addLocale.title")}
 *   onSubmit={add}
 *   footer={<Button type="submit">{t("addLocale.add")}</Button>}
 * >
 *   <Input aria-label={t("addLocale.code")} required value={code} onChange={(event) => setCode(event.target.value)} />
 * </Dialog>
 * ```
 *
 * @param props - the state, the heading, the body, the actions and the focus targets
 * @returns the dialog
 */
export function Dialog({
  open,
  onOpenChange,
  title,
  description,
  children,
  footer,
  onSubmit,
  initialFocus,
  returnFocus,
  size = "md",
  className,
  onEscapeKeyDown,
}: DialogProps): ReactElement {
  const t = useUiT();
  const container = usePortalContainer();
  const pane = useRef<HTMLDivElement>(null);
  const close = useRef<HTMLButtonElement>(null);
  const onCloseAutoFocus = useDialogFocus(open, returnFocus);
  const body =
    children === undefined || children === null ? null : (
      <div data-dialog-body className="-m-1 min-h-0 overflow-y-auto p-1">
        {children}
      </div>
    );
  const actions =
    footer === undefined || footer === null ? null : (
      <div data-dialog-footer className={FOOTER}>
        {footer}
      </div>
    );
  return (
    <RadixDialog.Root open={open} onOpenChange={onOpenChange}>
      <RadixDialog.Portal container={container}>
        <RadixDialog.Overlay className={OVERLAY} />
        <RadixDialog.Content
          ref={pane}
          {...(description === undefined ? { "aria-describedby": undefined } : {})}
          className={cn(PANE, WIDTH[size], "gap-5", className)}
          onCloseAutoFocus={onCloseAutoFocus}
          {...(onEscapeKeyDown === undefined ? {} : { onEscapeKeyDown })}
          onOpenAutoFocus={(event) => {
            // Radix would focus the first focusable element, which is the close button in the corner; the content
            // and the actions come first.
            const first =
              resolveFocusTarget(initialFocus)
              ?? pane.current?.querySelector<HTMLElement>(`[data-dialog-body] ${FOCUSABLE}, [data-dialog-footer] ${FOCUSABLE}`)
              ?? close.current;
            if (first !== null && first !== undefined) {
              event.preventDefault();
              first.focus();
            }
          }}
        >
          <div className="flex items-start gap-3">
            <div className="flex min-w-0 flex-1 flex-col gap-1.5 pt-1">
              <RadixDialog.Title className={TITLE}>{title}</RadixDialog.Title>
              {description === undefined ? null : <RadixDialog.Description className={DESCRIPTION}>{description}</RadixDialog.Description>}
            </div>
            <RadixDialog.Close asChild>
              <IconButton ref={close} label={t("close")} icon={<X />} className="-mt-1 -me-1" />
            </RadixDialog.Close>
          </div>
          {onSubmit === undefined ? (
            <>
              {body}
              {actions}
            </>
          ) : (
            <form
              className="flex min-h-0 flex-col gap-5"
              onSubmit={(event: FormEvent<HTMLFormElement>) => {
                event.preventDefault();
                onSubmit();
              }}
            >
              {body}
              {actions}
            </form>
          )}
        </RadixDialog.Content>
      </RadixDialog.Portal>
    </RadixDialog.Root>
  );
}

/**
 * A question for {@link ConfirmDialog}: the host's confirmation request, plus the sentence that names what is lost.
 */
export interface ConfirmDialogRequest extends ConfirmRequest {
  /**
   * What the user loses or changes by confirming, as one concrete sentence: "Aiko loses access to the project at
   * once." It stands apart under the description, in the problem text color when the request is `destructive`, so
   * the consequence is read before the button is pressed.
   *
   * @remarks
   * Name the thing and the count, never "this item". Where the change can be undone, say so with an undo toast
   * after the answer, not in this sentence.
   *
   * @defaultValue no consequence line
   */
  readonly consequence?: string;
  /**
   * Whether the dialog starts on the canceling button although nothing is destroyed: for a change that hands out
   * rights, such as making someone an administrator, which a stray Enter must not confirm. A `destructive` question
   * always starts there.
   *
   * @defaultValue false: a question that destroys nothing starts on the answer that goes on
   */
  readonly cautious?: boolean;
}

/**
 * The properties of {@link ConfirmDialog}.
 */
export interface ConfirmDialogProps {
  /** The question to ask; the dialog is open while it is not `null`. */
  readonly request: ConfirmDialogRequest | null;
  /** Called once per question with the answer: `true` for the confirming button, `false` for anything else. */
  readonly onResolve: (confirmed: boolean) => void;
  /**
   * The element that takes the focus back when the dialog closes; a function is called at that moment, after
   * `onResolve`, so it can name what the answer changed.
   *
   * @defaultValue the element that asked, as for {@link Dialog}
   */
  readonly returnFocus?: FocusTarget;
}

/**
 * The question being shown and its number, which changes with every new question.
 */
interface Showing {
  /** The request shown, or `null` while closed. */
  readonly request: ConfirmDialogRequest | null;
  /** Counts the questions shown; the content is mounted afresh for each. */
  readonly key: number;
}

/**
 * The dialog that asks a yes-or-no question, as `useConfirm` shows it.
 *
 * @remarks
 * Built on the Radix alert dialog, so a click outside does not dismiss it; Escape and the canceling button answer
 * `false`, the confirming button `true`. For a destructive request the confirming button is styled destructive and
 * the canceling button has the focus first, so Enter never destroys by accident; otherwise the confirming button
 * has it. A destructive question also shows a warning mark in the problem color beside its heading, and its
 * `consequence` sentence, when it has one, stands under the description in the problem text color, so the loss is
 * never carried by color alone. The two buttons share the footer's width, and where a language's labels do not fit side by side they stack
 * at full width, so the pair never wraps ragged.
 *
 * A question is one request object between two changes of `request`. `onResolve` is called exactly once per
 * question, however many ways the dialog is closed; the caller then sets `request` to `null` or to the next question.
 * A next question that follows at once, without `null` in between, is shown afresh: the dialog is announced again
 * and the focus rule applies to it, so a destructive question after a harmless one starts on the canceling button.
 * The same request object counts as a new question only after `request` was `null`; a caller that asks the same
 * question twice in a row passes a copy. When the dialog closes, the focus returns as for {@link Dialog}.
 *
 * @example
 * ```tsx
 * <ConfirmDialog request={pending?.request ?? null} onResolve={(confirmed) => pending?.resolve(confirmed)} />
 * ```
 *
 * @param props - the request, the answer callback and the focus target
 * @returns the dialog
 */
export function ConfirmDialog({ request, onResolve, returnFocus }: ConfirmDialogProps): ReactElement {
  const t = useUiT();
  const container = usePortalContainer();
  const confirm = useRef<HTMLButtonElement>(null);
  const open = request !== null;
  const onCloseAutoFocus = useDialogFocus(open, returnFocus);
  const [showing, setShowing] = useState<Showing>({ request, key: 0 });
  if (showing.request !== request) {
    setShowing({ request, key: request === null ? showing.key : showing.key + 1 });
  }
  // The key of the question last answered: a second close of the same question (the action's click followed by
  // Radix's own close, or a second Escape before the caller re-rendered) must not answer it again.
  const answered = useRef(-1);
  const answer = (confirmed: boolean): void => {
    if (request === null || answered.current === showing.key) {
      return;
    }
    answered.current = showing.key;
    onResolve(confirmed);
  };
  const destructive = request?.destructive === true;
  const startOnCancel = destructive || request?.cautious === true;
  return (
    <RadixAlertDialog.Root open={open} onOpenChange={(next) => (next ? undefined : answer(false))}>
      <RadixAlertDialog.Portal container={container}>
        <RadixAlertDialog.Overlay className={OVERLAY} />
        <RadixAlertDialog.Content
          key={showing.key}
          {...(request?.description === undefined && request?.consequence === undefined ? { "aria-describedby": undefined } : {})}
          className={cn(PANE, "w-[26rem] gap-4")}
          onCloseAutoFocus={onCloseAutoFocus}
          onOpenAutoFocus={(event) => {
            // Radix focuses the canceling button; a question that destroys nothing and hands out no rights focuses
            // the answer that goes on.
            if (!startOnCancel && confirm.current !== null) {
              event.preventDefault();
              confirm.current.focus();
            }
          }}
        >
          <div className="flex items-start gap-3">
            {destructive ? (
              <span
                aria-hidden
                className="flex size-8 shrink-0 items-center justify-center rounded-full bg-state-problem-wash text-state-problem-text"
              >
                <TriangleAlert className="size-4" />
              </span>
            ) : null}
            <div className="flex min-w-0 flex-1 flex-col gap-1.5 pt-1">
              <RadixAlertDialog.Title className={TITLE}>{request?.title ?? ""}</RadixAlertDialog.Title>
              {request?.description === undefined && request?.consequence === undefined ? null : (
                <RadixAlertDialog.Description asChild>
                  <div className="flex flex-col gap-2">
                    {request.description === undefined ? null : <p className={DESCRIPTION}>{request.description}</p>}
                    {request.consequence === undefined ? null : (
                      <p className={`text-ui text-pretty ${destructive ? "text-state-problem-text font-medium" : "text-foreground"}`}>
                        {request.consequence}
                      </p>
                    )}
                  </div>
                </RadixAlertDialog.Description>
              )}
            </div>
          </div>
          <div className={cn(FOOTER, "[&>*]:flex-auto")}>
            <RadixAlertDialog.Cancel asChild>
              <Button type="button" variant="ghost" className={ACTION}>
                {request?.cancelLabel ?? t("cancel")}
              </Button>
            </RadixAlertDialog.Cancel>
            <RadixAlertDialog.Action asChild>
              <Button
                ref={confirm}
                type="button"
                variant={destructive ? "destructive" : "default"}
                className={cn(ACTION, "font-semibold", destructive && "text-background")}
                onClick={() => answer(true)}
              >
                {request?.confirmLabel ?? ""}
              </Button>
            </RadixAlertDialog.Action>
          </div>
        </RadixAlertDialog.Content>
      </RadixAlertDialog.Portal>
    </RadixAlertDialog.Root>
  );
}
