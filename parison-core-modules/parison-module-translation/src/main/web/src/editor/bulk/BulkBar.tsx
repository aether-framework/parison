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
 * The bulk bar of the grid: what can be done to the selected strings at once, each action with the number of strings
 * it applies to.
 *
 * @packageDocumentation
 */

import { useEffect, useId, useLayoutEffect, useMemo, useRef, useState } from "react";
import type { ReactElement, RefObject } from "react";

import { useConfirm, useToast } from "@parison/module-sdk";
import { Button, Dialog, DropdownMenu, GLASS_PANE, IconButton, Input, Label, SideChevron, cn } from "@parison/ui";
import { Check, CheckCheck, Eraser, History, Trash2, X } from "lucide-react";

import { messages } from "../../messages.ts";
import { MAX_LENGTH_LIMIT, isValidMaxLength, isValidSpeaker } from "../../table.ts";
import type { TranslationTable } from "../../table.ts";
import { applyBulk, bulkChange, bulkCounts, revertBulk, selectedEntries } from "./bulk.ts";
import type { BulkAction, BulkChange, BulkValue } from "./bulk.ts";
import { useStructuralQuestions } from "../structural.ts";

/** The module's translate function. */
type T = ReturnType<typeof messages.useT>;

/**
 * Changes the table, as one entry of the undo history.
 *
 * @param update - computes the next table
 * @param options - the label of the change
 */
type Change = (update: (table: TranslationTable) => TranslationTable, options?: { readonly label?: string }) => void;

/**
 * The properties of {@link BulkBar}.
 */
export interface BulkBarProps {
  /** The table. */
  readonly table: TranslationTable;
  /** The ids of the selected strings; ids the table no longer has are ignored. */
  readonly selected: ReadonlySet<string>;
  /** The working language: the language actions work in it. */
  readonly locale: string;
  /** Whether the person may change the table; without, the bar only counts and clears the selection. */
  readonly canEdit: boolean;
  /**
   * Names a language in the interface language.
   *
   * @param tag - the language tag
   * @returns the name
   */
  readonly languageName: (tag: string) => string;
  /** Changes the table; the bar keeps the latest one, so an Undo later acts on the content of that moment. */
  readonly change: Change;
  /** Clears the selection. */
  readonly onClear: () => void;
  /**
   * The view the bar belongs to: while strings are selected, the bulk shortcuts work anywhere in it but in a text
   * field.
   *
   * @defaultValue no shortcuts
   */
  readonly keyScope?: RefObject<HTMLElement | null>;
}

/**
 * The keys of the frequent bulk actions, as `aria-keyshortcuts` names them, and the physical key each needs with Alt
 * and Shift held, so they work on every keyboard layout.
 */
export const BULK_KEYS = {
  confirm: { aria: "Alt+Shift+Enter", code: "Enter" },
  keep: { aria: "Alt+Shift+K", code: "KeyK" },
  approve: { aria: "Alt+Shift+A", code: "KeyA" },
} as const;

/**
 * Tells whether a key went to a place where people type, where a shortcut must not take the key.
 *
 * @param target - the event's target
 * @returns whether it is a text field
 */
function typing(target: EventTarget | null): boolean {
  return target instanceof HTMLElement && (target.isContentEditable || target.closest("input, textarea, select, [role=combobox]") !== null);
}

/**
 * Labels the history entry of an action.
 *
 * @param t - the module's translate function
 * @param action - the action
 * @returns the label
 */
function changeLabel(t: T, action: BulkAction): string {
  switch (action) {
    case "confirm":
      return t("bulk.change.confirm");
    case "keep":
      return t("bulk.change.keep");
    case "approve":
      return t("bulk.change.approve");
    case "copySource":
      return t("bulk.change.copySource");
    case "maxLength":
      return t("bulk.change.maxLength");
    case "speaker":
      return t("bulk.change.speaker");
    case "clear":
      return t("bulk.change.clear");
    case "delete":
      return t("bulk.change.delete");
  }
}

/**
 * Says what an action did, for the notice that offers its Undo.
 *
 * @param t - the module's translate function
 * @param action - the action
 * @param count - how many strings it changed
 * @param language - the working language's name
 * @param value - the value it set
 * @returns the sentence
 */
function doneMessage(t: T, action: BulkAction, count: number, language: string, value: BulkValue): string {
  switch (action) {
    case "confirm":
      return t("bulk.done.confirm", { count, language });
    case "keep":
      return t("bulk.done.keep", { count });
    case "approve":
      return t("bulk.done.approve", { count, language });
    case "copySource":
      return t("bulk.done.copySource", { count, language });
    case "maxLength":
      return value.maxLength === undefined ? t("bulk.done.maxLengthRemoved", { count }) : t("bulk.done.maxLength", { count, max: value.maxLength });
    case "speaker":
      return value.speaker === undefined || value.speaker === "" ? t("bulk.done.speakerRemoved", { count }) : t("bulk.done.speaker", { count, speaker: value.speaker });
    case "clear":
      return t("bulk.done.clear", { count, language });
    case "delete":
      return t("bulk.done.delete", { count });
  }
}

/** The actions that ask for a value in a dialog first. */
type Asking = "maxLength" | "speaker";

/**
 * The bulk bar: the number of selected strings, the actions that apply to them, and a way to clear the selection.
 *
 * @remarks
 * It answers "what can I do to all of these at once?". Each action names how many of the selected strings it applies
 * to and is left out when that number is 0, so a selection of finished strings offers no Confirm. The frequent
 * ones, *Confirm drafts*, *Keep translations* and *Approve*, are on the bar; the rest is under *More*. None of them is the
 * primary action: which one is right depends on what the person means to do. On a narrow screen only the first of the
 * frequent ones stays on the bar; the others move to the top of *More*, so German and Japanese labels do not stack the
 * bar three rows high.
 *
 * Every action is one step of the undo history and is followed by a notice with *Undo*, which puts back exactly the
 * strings it changed, unless someone changed one of them since. Clearing translations and deleting strings ask first,
 * naming what is lost. Without edit rights the bar only counts the selection and clears it.
 *
 * @param props - the table, the selection, the working language and what the bar may do
 * @returns the bar, or `null` without a selection
 */
export function BulkBar(props: BulkBarProps): ReactElement | null {
  const { table, selected, locale, canEdit, languageName } = props;
  const t = messages.useT();
  const toast = useToast();
  const confirm = useConfirm();
  const questions = useStructuralQuestions();
  const changeRef = useRef(props.change);
  useLayoutEffect(() => {
    changeRef.current = props.change;
  });
  const [asking, setAsking] = useState<Asking | null>(null);
  const ids = useMemo(() => selectedEntries(table, selected).map((entry) => entry.id), [table, selected]);
  const counts = useMemo(() => bulkCounts(table, ids, locale), [table, ids, locale]);
  const language = languageName(locale);
  const barRef = useRef<HTMLDivElement>(null);
  const keyScope = props.keyScope;

  // The frequent actions have keys while they apply; the listener runs before the view's own keys see the event.
  useEffect(() => {
    const scope = keyScope?.current ?? null;
    if (scope === null || !canEdit || ids.length === 0) {
      return undefined;
    }
    const listener = (event: KeyboardEvent): void => {
      if (!event.altKey || !event.shiftKey || event.ctrlKey || event.metaKey || event.isComposing || typing(event.target)) {
        return;
      }
      const action = (Object.keys(BULK_KEYS) as (keyof typeof BULK_KEYS)[]).find((each) => BULK_KEYS[each].code === event.code);
      if (action === undefined || counts[action] === 0) {
        return;
      }
      event.preventDefault();
      event.stopPropagation();
      barRef.current?.querySelector<HTMLButtonElement>(`[data-bulk-action="${action}"]`)?.click();
    };
    scope.addEventListener("keydown", listener, { capture: true });
    return () => scope.removeEventListener("keydown", listener, { capture: true });
  }, [keyScope, canEdit, ids.length, counts]);

  if (ids.length === 0) {
    return null;
  }

  const undo = (change: BulkChange): void => {
    let skipped = 0;
    changeRef.current(
      (current) => {
        const reverted = revertBulk(current, change);
        skipped = reverted.skipped;
        return reverted.table;
      },
      { label: t("bulk.change.undo") },
    );
    if (skipped > 0) {
      toast({ message: t("bulk.done.skipped", { count: skipped }) });
    }
  };

  const run = (action: BulkAction, value: BulkValue = {}): void => {
    // The change is computed against the content of the moment it applies to, which is when it is recorded.
    const recorded: { change: BulkChange | null } = { change: null };
    changeRef.current(
      (current) => {
        const next = applyBulk(current, action, ids, locale, value);
        recorded.change = bulkChange(current, next);
        return next;
      },
      { label: changeLabel(t, action) },
    );
    const change = recorded.change;
    if (change === null || change.after.size === 0) {
      return;
    }
    if (action === "delete") {
      props.onClear();
    }
    toast({
      message: doneMessage(t, action, change.after.size, language, value),
      action: { label: t("bulk.done.undo"), run: () => undo(change) },
    });
  };

  // Approving is the reviewers' step: anybody else is asked first, with what it means for the review.
  const act = (action: "confirm" | "keep" | "approve"): void => {
    if (action !== "approve") {
      run(action);
      return;
    }
    void questions.approve(counts.approve, language).then((go) => {
      if (go) {
        run(action);
      }
    });
  };

  const clear = async (): Promise<void> => {
    const count = counts.clear;
    const confirmed = await confirm({
      title: t("bulk.clear.title", { count, language }),
      description: t("bulk.clear.text", { language }),
      consequence: t("bulk.clear.consequence", { count }),
      confirmLabel: t("bulk.clear.confirm", { count }),
      cancelLabel: t("bulk.clear.keep"),
      destructive: true,
    });
    if (confirmed) {
      run("clear");
    }
  };

  const remove = async (): Promise<void> => {
    const count = counts.delete;
    const confirmed = await confirm({
      title: t("bulk.delete.title", { count }),
      description: t("bulk.delete.text"),
      consequence: t("bulk.delete.consequence", { count, languages: table.locales.length }),
      confirmLabel: t("bulk.delete.confirm", { count }),
      cancelLabel: t("bulk.delete.keep"),
      destructive: true,
    });
    if (confirmed) {
      run("delete");
    }
  };

  // Whether the menu holds anything besides the string actions, which always apply.
  const languageActions = counts.copySource > 0 || counts.clear > 0;
  // The direct actions that apply, in their order. On a narrow screen only the first stays on the bar and the others
  // move into More, so the bar keeps to one or two rows in every language.
  const direct = [
    { action: "confirm" as const, shown: counts.confirm > 0, icon: <Check aria-hidden />, label: t("bulk.action.confirm", { count: counts.confirm, language }) },
    { action: "keep" as const, shown: counts.keep > 0, icon: <History aria-hidden />, label: t("bulk.action.keep", { count: counts.keep }) },
    { action: "approve" as const, shown: counts.approve > 0, icon: <CheckCheck aria-hidden />, label: t("bulk.action.approve", { count: counts.approve, language }) },
  ].filter((entry) => entry.shown);
  const folded = direct.slice(1);

  return (
    <div
      ref={barRef}
      role="group"
      aria-label={t("bulk.label")}
      className={cn(GLASS_PANE, "mx-2 mb-2 flex shrink-0 flex-wrap items-center gap-x-2 gap-y-1.5 rounded-[14px] px-3 py-1.5")}
    >
      <p role="status" className="figures me-1 text-ui font-medium text-foreground">
        {t("status.selected", { count: ids.length })}
      </p>
      {canEdit ? (
        <>
          {direct.map((entry, index) => (
            <Button
              key={entry.action}
              type="button"
              variant="secondary"
              size="sm"
              className={index === 0 ? undefined : "max-sm:hidden"}
              data-bulk-action={entry.action}
              aria-keyshortcuts={props.keyScope === undefined ? undefined : BULK_KEYS[entry.action].aria}
              onClick={() => act(entry.action)}
            >
              {entry.icon}
              {entry.label}
            </Button>
          ))}
          <DropdownMenu.Root>
            <DropdownMenu.Trigger asChild>
              <Button type="button" variant="tertiary" size="sm" className="gap-1.5">
                {t("bulk.action.more")}
                <SideChevron side="top" />
              </Button>
            </DropdownMenu.Trigger>
            <DropdownMenu.Content side="top" align="start" className="min-w-60">
              {folded.map((entry) => (
                <DropdownMenu.Item key={entry.action} className="gap-2 sm:hidden" onSelect={() => act(entry.action)}>
                  {entry.label}
                </DropdownMenu.Item>
              ))}
              {folded.length > 0 ? <DropdownMenu.Separator className="sm:hidden" /> : null}
              {counts.copySource > 0 ? (
                <DropdownMenu.Item onSelect={() => run("copySource")}>{t("bulk.action.copySource", { count: counts.copySource })}</DropdownMenu.Item>
              ) : null}
              {languageActions ? <DropdownMenu.Separator /> : null}
              <DropdownMenu.Item onSelect={() => setAsking("maxLength")}>{t("bulk.action.maxLength")}</DropdownMenu.Item>
              <DropdownMenu.Item onSelect={() => setAsking("speaker")}>{t("bulk.action.speaker")}</DropdownMenu.Item>
              <DropdownMenu.Separator />
              {counts.clear > 0 ? (
                <DropdownMenu.Item className="gap-2 text-state-problem-text" onSelect={() => void clear()}>
                  <Eraser aria-hidden className="size-4" />
                  {t("bulk.action.clear", { count: counts.clear, language })}
                </DropdownMenu.Item>
              ) : null}
              <DropdownMenu.Item className="gap-2 text-state-problem-text" onSelect={() => void remove()}>
                <Trash2 aria-hidden className="size-4" />
                {t("bulk.action.delete", { count: counts.delete })}
              </DropdownMenu.Item>
            </DropdownMenu.Content>
          </DropdownMenu.Root>
        </>
      ) : (
        <p className="text-caption text-text-secondary">{t("bulk.readOnly")}</p>
      )}
      <IconButton label={t("status.clearSelection")} icon={<X />} className="ms-auto" onClick={props.onClear} />
      {asking === null ? null : (
        <ValueDialog
          key={asking}
          kind={asking}
          count={ids.length}
          initial={sharedValue(table, ids, asking)}
          onApply={(value) => {
            setAsking(null);
            run(asking, value);
          }}
          onClose={() => setAsking(null)}
        />
      )}
    </div>
  );
}

/**
 * Returns the value the selected strings share, to start the dialog with it.
 *
 * @param table - the table
 * @param ids - the selected strings
 * @param kind - the value asked for
 * @returns the shared value as text, or the empty string when they differ or have none
 */
function sharedValue(table: TranslationTable, ids: readonly string[], kind: Asking): string {
  const values = new Set(selectedEntries(table, ids).map((entry) => (kind === "maxLength" ? (entry.maxLength?.toString() ?? "") : (entry.speaker ?? ""))));
  return values.size === 1 ? ([...values][0] ?? "") : "";
}

/**
 * The dialog that asks for the maximum length or the speaker of the selected strings.
 *
 * @param props - which value, how many strings, the value to start with, and what to do with the answer
 * @returns the dialog
 */
function ValueDialog(props: {
  readonly kind: Asking;
  readonly count: number;
  readonly initial: string;
  readonly onApply: (value: BulkValue) => void;
  readonly onClose: () => void;
}): ReactElement {
  const { kind, count } = props;
  const t = messages.useT();
  const fieldId = useId();
  const errorId = useId();
  const [text, setText] = useState(props.initial);
  const [error, setError] = useState<string | null>(null);
  const empty = text.trim() === "";
  const length = kind === "maxLength";

  const submit = (): void => {
    if (length) {
      const max = empty ? undefined : Number(text.trim());
      if (max !== undefined && !(/^\d+$/.test(text.trim()) && isValidMaxLength(max))) {
        setError(t("bulk.maxLength.invalid"));
        return;
      }
      props.onApply({ maxLength: max });
      return;
    }
    const speaker = text.trim();
    if (speaker !== "" && !isValidSpeaker(speaker)) {
      setError(t("bulk.speaker.invalid"));
      return;
    }
    props.onApply({ speaker });
  };

  return (
    <Dialog
      open
      onOpenChange={(open) => {
        if (!open) {
          props.onClose();
        }
      }}
      size="sm"
      title={length ? t("bulk.maxLength.title") : t("bulk.speaker.title")}
      description={length ? t("bulk.maxLength.text", { count }) : t("bulk.speaker.text", { count })}
      onSubmit={submit}
      footer={
        <>
          <Button type="button" variant="tertiary" onClick={props.onClose}>
            {length ? t("bulk.maxLength.cancel") : t("bulk.speaker.cancel")}
          </Button>
          <Button type="submit">
            {empty ? (length ? t("bulk.maxLength.remove") : t("bulk.speaker.remove")) : length ? t("bulk.maxLength.apply") : t("bulk.speaker.apply")}
          </Button>
        </>
      }
    >
      <div className="flex flex-col gap-1.5">
        <Label htmlFor={fieldId}>{length ? t("bulk.maxLength.label") : t("bulk.speaker.label")}</Label>
        <Input
          id={fieldId}
          value={text}
          inputMode={length ? "numeric" : undefined}
          maxLength={length ? String(MAX_LENGTH_LIMIT).length : undefined}
          aria-invalid={error !== null}
          aria-describedby={error === null ? undefined : errorId}
          className={length ? "figures w-32" : undefined}
          onChange={(event) => {
            setText(event.target.value);
            setError(null);
          }}
        />
        {error === null ? null : (
          <p id={errorId} role="alert" className="text-ui text-state-problem-text">
            {error}
          </p>
        )}
      </div>
    </Dialog>
  );
}
