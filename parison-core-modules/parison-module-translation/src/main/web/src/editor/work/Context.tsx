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
 * The context of the string in focus: the strings around it, the other languages, its key, and the blocks other
 * modules contribute through the slot `core.translation/context@1`.
 *
 * @packageDocumentation
 */

import { useMemo } from "react";
import type { ReactElement } from "react";

import { ContributionOutlet, useSlot } from "@parison/module-sdk";
import type { ResolvedContribution } from "@parison/module-sdk";
import { Button, StateIcon, cn } from "@parison/ui";
import { Copy } from "lucide-react";

import type { EntryContextBlock, EntryContextProps, EntryView } from "../../api.ts";
import { messages } from "../../messages.ts";
import { textState } from "../../states.ts";
import { isApproved, textOf } from "../../table.ts";
import { ownerView, speakerRefOf, type TranslationEntry, type TranslationTable } from "../../table.ts";
import { displayLanguage } from "../document.ts";
import { stateLook } from "./words.ts";

/**
 * The properties of {@link Context}.
 */
export interface ContextProps {
  /** The table. */
  readonly table: TranslationTable;
  /** The string in focus. */
  readonly entry: TranslationEntry;
  /** The language being written. */
  readonly locale: string;
  /** The interface language. */
  readonly uiLanguage: string;
  /** Whether the person may change the table, which lets another language's text be taken as a start. */
  readonly canEdit: boolean;
  /**
   * Takes another language's text into the field as a starting point; absent when that makes no sense, as for the
   * source.
   */
  readonly onUseText?: (text: string) => void;
  /**
   * Says something to screen reader users.
   *
   * @param text - what to say
   */
  readonly announce: (text: string) => void;
}

/**
 * The context block: nearby strings, other languages, the key and the contributed blocks.
 *
 * @remarks
 * Every part is reference: it helps to understand the string and never asks for a decision. A contributed block is
 * loaded lazily, renders as the contributing module, and is contained: when it throws, a short note naming the
 * module takes its place.
 *
 * @param props - the string and its table
 * @returns the block
 */
export function Context(props: ContextProps): ReactElement {
  const { table, entry, locale } = props;
  const t = messages.useT();
  const contributions = useSlot("core.translation/context@1");
  const speakerRef = speakerRefOf(entry);
  const owner = ownerView(entry);
  const ownerDocument = owner?.document ?? null;
  const ownerSlot = owner?.slot ?? null;
  const ownerModule = owner?.module ?? null;
  const view = useMemo(
    (): EntryView => ({
      id: entry.id,
      key: entry.key,
      speaker: entry.speaker ?? null,
      speakerRef,
      owner: ownerDocument === null || ownerSlot === null || ownerModule === null ? null : { document: ownerDocument, slot: ownerSlot, module: ownerModule },
    }),
    [entry.id, entry.key, entry.speaker, speakerRef, ownerDocument, ownerSlot, ownerModule],
  );
  const index = table.entries.findIndex((each) => each.id === entry.id);
  const nearby = index < 0 ? [] : table.entries.slice(Math.max(0, index - 2), index + 3);
  const others = table.locales.filter((each) => each !== locale && each !== table.sourceLocale);
  const name = (tag: string): string => displayLanguage(tag, props.uiLanguage);

  const copyKey = (): void => {
    void navigator.clipboard?.writeText(entry.key).then(
      () => props.announce(t("work.context.copied")),
      () => undefined,
    );
  };

  return (
    <aside aria-label={t("work.context.title")} className="flex min-w-0 flex-col gap-5 border-t border-border pt-4 @min-[50rem]/focus:border-t-0 @min-[50rem]/focus:border-s @min-[50rem]/focus:ps-5 @min-[50rem]/focus:pt-0">
      <section className="flex min-w-0 flex-col gap-1.5">
        <h2 className="text-caption text-text-secondary">{t("work.context.nearby")}</h2>
        <ol className="flex min-w-0 flex-col">
          {nearby.map((each) => {
            const current = each.id === entry.id;
            const state = textState(table, each, locale);
            const text = textOf(each, locale);
            return (
              <li
                key={each.id}
                aria-current={current ? "true" : undefined}
                className={cn("grid min-w-0 grid-cols-[1rem_minmax(0,1fr)] gap-x-2 rounded-md px-1.5 py-1 text-ui", current && "bg-glass-selected")}
              >
                <StateIcon state={state === "done" && isApproved(each.texts[locale] ?? { text: "" }) ? "approved" : state} label={stateLook(t, state)} className="mt-0.5" />
                <span className="min-w-0">
                  <span lang={table.sourceLocale} dir="auto" className={cn("block truncate", current ? "font-medium text-foreground" : "text-text-secondary")}>
                    {textOf(each, table.sourceLocale) ?? "—"}
                  </span>
                  {locale === table.sourceLocale || text === undefined ? null : (
                    <span lang={locale} dir="auto" className="block truncate text-caption text-muted-foreground">
                      {text}
                    </span>
                  )}
                </span>
              </li>
            );
          })}
        </ol>
      </section>

      {others.length === 0 ? null : (
        <section className="flex min-w-0 flex-col gap-1.5">
          <h2 className="text-caption text-text-secondary">{t("work.context.otherLanguages")}</h2>
          <ul className="flex min-w-0 flex-col gap-1">
            {others.map((other) => {
              const text = textOf(entry, other);
              const state = textState(table, entry, other);
              const take = props.onUseText;
              return (
                <li key={other} className="grid min-w-0 grid-cols-[minmax(0,1fr)_auto] items-start gap-x-2 text-ui">
                  <span className="min-w-0">
                    <span className="flex items-center gap-1.5 text-caption text-text-secondary">
                      <StateIcon state={state} label={stateLook(t, state)} />
                      {name(other)}
                    </span>
                    <span lang={other} dir="auto" className={cn("block", text === undefined ? "text-muted-foreground" : "text-foreground")}>
                      {text ?? t("work.context.none")}
                    </span>
                  </span>
                  {text === undefined || take === undefined || !props.canEdit ? null : (
                    <Button type="button" variant="tertiary" size="sm" className="h-7 px-2" onClick={() => take(text)}>
                      {t("work.context.useText")}
                      <span className="sr-only"> ({name(other)})</span>
                    </Button>
                  )}
                </li>
              );
            })}
          </ul>
        </section>
      )}

      <section className="flex min-w-0 flex-col gap-1">
        <h2 className="text-caption text-text-secondary">{t("work.context.key")}</h2>
        <div className="flex min-w-0 items-center gap-1">
          <code title={entry.key} className="min-w-0 truncate font-mono text-caption text-muted-foreground">
            {entry.key}
          </code>
          <Button type="button" variant="tertiary" size="sm" className="h-7 shrink-0 px-2" onClick={copyKey}>
            <Copy aria-hidden className="size-3.5" />
            {t("work.context.copyKey")}
          </Button>
        </div>
      </section>

      {contributions.map((contribution) => (
        <ContributedBlock key={contribution.key} contribution={contribution} props={{ entry: view, language: locale }} />
      ))}
    </aside>
  );
}

/**
 * One block another module contributes, under a caption with that module's name.
 *
 * @remarks
 * A contribution with nothing to say about the entry renders nothing; its block then hides with its caption, so no
 * module's name stands over an empty space.
 *
 * @param props - the contribution and what its component receives
 * @returns the block
 */
function ContributedBlock({
  contribution,
  props,
}: {
  readonly contribution: ResolvedContribution<EntryContextBlock>;
  readonly props: EntryContextProps;
}): ReactElement {
  const t = messages.useT();
  const module = contribution.module.displayName;
  return (
    <section aria-label={t("work.context.from", { module })} className="flex min-w-0 flex-col gap-1.5 has-[[data-parison-contribution]:empty]:hidden" data-contribution={contribution.key}>
      <h2 className="text-caption text-text-secondary">{module}</h2>
      <div className="min-w-0 text-ui text-foreground">
        <ContributionOutlet
          contribution={contribution}
          load={contribution.value.load}
          props={props}
          fallback={
            <p className="flex items-center gap-1.5 text-ui text-text-secondary">
              <StateIcon state="problem" />
              {t("work.context.failed", { module })}
            </p>
          }
        />
      </div>
    </section>
  );
}
