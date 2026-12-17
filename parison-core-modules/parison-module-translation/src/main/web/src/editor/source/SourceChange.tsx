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
 * The developer's view of a source text whose change outdated translations: what changed, in which languages, and
 * the choice between keeping the translations, putting the earlier text back, and leaving them for the translators.
 *
 * @packageDocumentation
 */

import { useId } from "react";
import type { ReactElement } from "react";

import { useToast } from "@parison/module-sdk";
import { Button, StateIcon, StateLabel } from "@parison/ui";

import { messages } from "../../messages.ts";
import { TableRuleError, keepTranslations, textOf } from "../../table.ts";
import type { TranslationEntry, TranslationTable } from "../../table.ts";
import { bulkChange, keepAllTranslations, revertBulk } from "../bulk/bulk.ts";
import type { BulkChange } from "../bulk/bulk.ts";
import { displayLanguage } from "../document.ts";
import { changeKind, changedSpan, earlierSources, outdatedByChange, restoreSource } from "./source.ts";
import type { ChangeKind } from "./source.ts";

/**
 * Changes the table, as one entry of the undo history.
 *
 * @param update - computes the next table
 * @param options - the label of the change
 */
type Change = (update: (table: TranslationTable) => TranslationTable, options?: { readonly label?: string }) => void;

/**
 * Applies an operation of the model, keeping the content when its rule refuses it.
 *
 * @param table - the current content
 * @param operation - the operation
 * @returns the changed content, or `table` if the operation was refused
 */
function attempt(table: TranslationTable, operation: (table: TranslationTable) => TranslationTable): TranslationTable {
  try {
    return operation(table);
  } catch (error) {
    if (error instanceof TableRuleError) {
      return table;
    }
    throw error;
  }
}

/**
 * The properties of {@link SourceChange}.
 */
export interface SourceChangeProps {
  /** The table. */
  readonly table: TranslationTable;
  /** The string whose source is shown. */
  readonly entry: TranslationEntry;
  /** Whether the person may change the table. */
  readonly canEdit: boolean;
  /** The interface language. */
  readonly uiLanguage: string;
  /** Whether *Keep translations* is the view's primary action: when nothing else in the pane is. */
  readonly primary: boolean;
  /** Changes the table. */
  readonly change: Change;
  /**
   * Says something to screen reader users.
   *
   * @param text - what to say
   */
  readonly announce: (text: string) => void;
  /** Moves on to the next string: after the change is settled, or to leave the translations outdated. */
  readonly onNext: () => void;
  /**
   * Called when the pane put an earlier source text back, so a text field showing the source knows the new text is
   * the person's own.
   *
   * @param text - the source text now
   */
  readonly onRestored?: (text: string) => void;
}

/**
 * The changed source of a string: each earlier text against the current one, the languages outdated by it, and what
 * to do about it.
 *
 * @remarks
 * It answers the developer's question, "which of my changes made translations stale, and does it matter?". The
 * difference is shown as the part that changed, struck through before and underlined now, so a typo fix reads as the
 * one character it is, and a change of only the casing, the punctuation or the spaces says so in words. *Keep
 * translations* makes every outdated translation of the string current again, for a fix that keeps the meaning, and
 * the button *Restore previous text* puts the earlier source back, which does the same by undoing the change; both
 * are one step of the undo history, confirmed in a notice with *Undo*, and move on to the next string. *Leave outdated for
 * translators* moves on and leaves the translations in the translators' *Outdated* queue. When languages were
 * outdated by different changes, each earlier text is listed with its own restore.
 *
 * Nothing is shown while no translation is outdated by a change whose earlier text is known.
 *
 * @param props - the string, the table and what the pane may do
 * @returns the block, or `null`
 */
export function SourceChange(props: SourceChangeProps): ReactElement | null {
  const { table, entry, canEdit, uiLanguage } = props;
  const t = messages.useT();
  const toast = useToast();
  const headingId = useId();
  const hintId = useId();
  const groups = earlierSources(table, entry);
  if (groups.length === 0) {
    return null;
  }
  const current = textOf(entry, table.sourceLocale) ?? "";
  const outdated = groups.reduce((sum, group) => sum + group.locales.length, 0);
  const several = groups.length > 1;

  // Settles the change as one step of the undo history, says so in a notice with Undo, and moves on.
  const settle = (operation: (table: TranslationTable) => TranslationTable, label: string, message: string): void => {
    const recorded: { change: BulkChange | null } = { change: null };
    props.change(
      (latest) => {
        const next = attempt(latest, operation);
        recorded.change = bulkChange(latest, next);
        return next;
      },
      { label },
    );
    const done = recorded.change;
    if (done !== null && done.after.size > 0) {
      toast({
        message,
        action: { label: t("source.undo"), run: () => props.change((latest) => revertBulk(latest, done).table, { label }) },
      });
    }
    props.onNext();
  };
  const keep = (): void => settle((each) => keepAllTranslations(each, entry.id), t("source.change.keep"), t("source.kept", { count: outdated }));
  const restore = (earlier: string): void => {
    props.onRestored?.(earlier);
    settle((each) => restoreSource(each, entry.id, earlier), t("source.change.restore"), t("source.restored"));
  };

  return (
    <section aria-labelledby={headingId} className="flex min-w-0 flex-col gap-3 rounded-lg border border-state-outdated/50 bg-state-outdated-wash px-3 py-3">
      <h3 id={headingId} className="flex items-center gap-1.5 text-ui font-medium text-foreground">
        <StateIcon state="outdated" />
        {several ? t("source.titleSeveral") : t("source.title")}
      </h3>
      {groups.map((group) => {
        const span = changedSpan(group.text, current);
        return (
          <div key={group.text} className="flex min-w-0 flex-col gap-2">
            <dl className="grid grid-cols-[auto_minmax(0,1fr)] gap-x-3 gap-y-1 text-ui">
              <dt className="text-text-secondary">{t("source.before")}</dt>
              <dd lang={table.sourceLocale} dir="auto" className="min-w-0 whitespace-pre-wrap text-foreground">
                {span.start}
                {span.removed === "" ? null : (
                  <del className="rounded-sm bg-foreground/15 px-0.5 decoration-foreground decoration-2">
                    <span className="sr-only">{t("source.removed")} </span>
                    {span.removed}
                  </del>
                )}
                {span.end}
              </dd>
              <dt className="text-text-secondary">{t("source.now")}</dt>
              <dd lang={table.sourceLocale} dir="auto" className="min-w-0 whitespace-pre-wrap text-foreground">
                {span.start}
                {span.added === "" ? null : (
                  <ins className="rounded-sm bg-foreground/15 px-0.5 font-medium underline decoration-foreground decoration-2 underline-offset-3">
                    <span className="sr-only">{t("source.added")} </span>
                    {span.added}
                  </ins>
                )}
                {span.end}
              </dd>
            </dl>
            <KindNote kind={changeKind(group.text, current)} />
            <div className="flex min-w-0 flex-wrap items-center gap-x-3 gap-y-1 text-ui">
              <span className="text-text-secondary">{t("source.outdatedIn")}</span>
              {group.locales.map((locale) => (
                <StateLabel key={locale} state="outdated" label={displayLanguage(locale, uiLanguage)} />
              ))}
              {several && canEdit ? (
                <Button type="button" variant="link" size="sm" className="h-auto px-1" onClick={() => restore(group.text)}>
                  {t("source.restoreThis")}
                </Button>
              ) : null}
            </div>
          </div>
        );
      })}
      {canEdit ? (
        <div className="flex min-w-0 flex-col gap-2 border-t border-state-outdated/30 pt-3">
          <p id={hintId} className="text-caption text-text-secondary">
            {t("source.keepHint")}
          </p>
          <div className="flex min-w-0 flex-wrap items-center gap-2">
            <Button type="button" variant={props.primary ? "primary" : "secondary"} onClick={keep} aria-describedby={hintId}>
              {t("source.keep", { count: outdated })}
            </Button>
            {several ? null : (
              <Button type="button" variant="secondary" onClick={() => restore(groups[0]?.text ?? current)}>
                {t("source.restore")}
              </Button>
            )}
            <Button
              type="button"
              variant="tertiary"
              onClick={() => {
                props.announce(t("source.left"));
                props.onNext();
              }}
            >
              {t("source.leave")}
            </Button>
          </div>
        </div>
      ) : null}
    </section>
  );
}

/**
 * Says that a change cannot have changed the meaning, when it only touched the casing, the punctuation or the spaces.
 *
 * @param props - the kind of change, or `null` when the wording changed
 * @returns the sentence, or `null`
 */
function KindNote({ kind }: { readonly kind: ChangeKind | null }): ReactElement | null {
  const t = messages.useT();
  if (kind === null) {
    return null;
  }
  const text = kind === "casing" ? t("source.kind.casing") : kind === "punctuation" ? t("source.kind.punctuation") : t("source.kind.whitespace");
  return <p className="text-ui font-medium text-foreground">{text}</p>;
}

/**
 * Returns the function that offers to keep the translations right after a source edit, in a notice: the moment a
 * typo fix is made is the moment to settle it.
 *
 * @remarks
 * Call it after the change, with the table and the entry as they were before it, or as they are after it, and the
 * source text before and after: the notice appears only when the change outdated translations, says how many, and
 * its *Keep translations* keeps exactly those written against the text before the change.
 *
 * @example
 * ```ts
 * const offerKeep = useKeepOffer(change);
 * offerKeep(table, entry, previous, text);
 * ```
 *
 * @param change - changes the table
 * @returns the function
 */
export function useKeepOffer(change: Change): (table: TranslationTable, entry: TranslationEntry, previous: string, next: string) => void {
  const t = messages.useT();
  const toast = useToast();
  return (table, entry, previous, next) => {
    const count = outdatedByChange(table, entry, previous, next);
    if (count === 0) {
      return;
    }
    toast({
      message: t("source.edited", { key: entry.key, count }),
      action: {
        label: t("source.keepAction"),
        run: () => change((latest) => attempt(latest, (each) => keepTranslations(each, entry.id, previous)), { label: t("source.change.keep") }),
      },
    });
  };
}
