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
 * The columns other modules add to the grid through the slot `core.translation/columns@1`: loading their code,
 * running their hooks once per column in the contributor's scope, and rendering their cells contained.
 *
 * @packageDocumentation
 */

import { useEffect, useLayoutEffect, useMemo, useState } from "react";
import type { ComponentType, ReactElement, ReactNode } from "react";

import { ContributionOutlet, useContributionT, useSlot } from "@parison/module-sdk";

import type { EntryCellProps, EntryColumn, EntryColumnImplementation, EntryView } from "../api.ts";
import { messages } from "../messages.ts";
import { ownerView, speakerRefOf, type TranslationEntry } from "../table.ts";
import type { ContributedColumnView } from "./Grid.tsx";

/** What the source component of a column reports: its title and its data. */
interface Reported {
  /** The title the column's code gives, or `null` when it names itself by its contribution's `title`. */
  readonly title: string | null;
  /** The column's data. */
  readonly data: unknown;
}

/** The properties of the component that runs a column's hooks. */
interface SourceProps {
  /**
   * Receives the column's title and data whenever they change.
   *
   * @param title - the title from the column's code, or `null`
   * @param data - the data
   */
  readonly report: (title: string | null, data: unknown) => void;
}

/**
 * Stands in for the `useTitle` of a column that names itself by its contribution's `title`.
 *
 * @returns `null`
 */
const useNoTitle = (): null => null;

/** The loaded code of every column, by its contribution's value: loaded once. */
const implementations = new WeakMap<EntryColumn, Promise<EntryColumnImplementation<unknown>>>();

/** The source component of every loaded column. */
const sources = new WeakMap<EntryColumnImplementation<unknown>, ComponentType<SourceProps>>();

/** The load functions the outlets get, per column: the same function every time, so the outlet loads once. */
const loaders = new WeakMap<
  EntryColumn,
  { readonly source: () => Promise<ComponentType<SourceProps>>; readonly cell: () => Promise<ComponentType<EntryCellProps<unknown>>> }
>();

/**
 * Does nothing; stands in for a callback of a column that just appeared.
 *
 * @returns nothing
 */
const noop = (): void => undefined;

/** The view of every string passed to the cells, kept while the string does not change. */
const views = new WeakMap<TranslationEntry, EntryView>();

/**
 * Loads a column's code once.
 *
 * @param column - the contribution's value
 * @returns the code
 */
function implementationOf(column: EntryColumn): Promise<EntryColumnImplementation<unknown>> {
  let known = implementations.get(column);
  if (known === undefined) {
    known = column.load();
    // A failed load is tried again on the next attempt.
    known.catch(() => implementations.delete(column));
    implementations.set(column, known);
  }
  return known;
}

/**
 * Returns the component that runs a column's hooks and reports what they return; it renders nothing.
 *
 * @param implementation - the column's code
 * @returns the component
 */
function sourceOf(implementation: EntryColumnImplementation<unknown>): ComponentType<SourceProps> {
  let known = sources.get(implementation);
  if (known === undefined) {
    // Fixed per column, so the same hooks run on every render.
    const useTitle = implementation.useTitle ?? useNoTitle;
    const Source = ({ report }: SourceProps): null => {
      const title = useTitle();
      const data = implementation.useData();
      useLayoutEffect(() => report(title, data), [report, title, data]);
      return null;
    };
    known = Source;
    sources.set(implementation, known);
  }
  return known;
}

/**
 * Returns the load functions of a column's outlets.
 *
 * @param column - the contribution's value
 * @returns the loader of the source component and of the cell component
 */
function loadersOf(column: EntryColumn): NonNullable<ReturnType<typeof loaders.get>> {
  let known = loaders.get(column);
  if (known === undefined) {
    known = {
      source: async () => sourceOf(await implementationOf(column)),
      cell: async () => (await implementationOf(column)).Cell,
    };
    loaders.set(column, known);
  }
  return known;
}

/**
 * Returns the view of a string a contributed cell receives.
 *
 * @param entry - the string
 * @returns its id, key, speaker, speaker document and owner
 */
function viewOf(entry: TranslationEntry): EntryView {
  let known = views.get(entry);
  if (known === undefined) {
    known = Object.freeze({ id: entry.id, key: entry.key, speaker: entry.speaker ?? null, speakerRef: speakerRefOf(entry), owner: ownerView(entry) });
    views.set(entry, known);
  }
  return known;
}

/**
 * Tells its owner, once, that the outlet it stands in for failed.
 *
 * @param props - what to call, and what to show
 * @returns what to show
 */
function Failed({ onFail, children = null }: { readonly onFail: () => void; readonly children?: ReactNode }): ReactNode {
  useEffect(() => onFail(), [onFail]);
  return children;
}

/**
 * The columns other modules contribute, ready for the grid.
 */
export interface ContributedColumns {
  /** The keys of the columns in their order. */
  readonly keys: readonly string[];
  /** The columns, by key. */
  readonly views: ReadonlyMap<string, ContributedColumnView>;
  /** The hidden components that run each column's hooks; render them once, anywhere inside the view. */
  readonly sources: ReactElement;
}

/**
 * Gathers the contributed columns of the grid.
 *
 * @remarks
 * A column is titled from its contribution's `title`, a key in the contributor's strings, from the first moment, or
 * by its code's `useTitle` once loaded. Each column's code loads when the grid first shows it. One hidden component
 * per column runs `useTitle` and `useData` inside the contributor's scope; each cell renders the column's `Cell` through `ContributionOutlet`, also in that
 * scope. A column whose hooks or cells throw shows `—` in its cells and says so in its header with a way to try
 * again; repeated failures switch it off for the session, and a contributor turned off in the project takes its
 * column with it.
 *
 * @returns the columns
 */
export function useContributedColumns(): ContributedColumns {
  const t = messages.useT();
  const contributorT = useContributionT();
  const contributions = useSlot("core.translation/columns@1");
  const [reported, setReported] = useState<ReadonlyMap<string, Reported>>(new Map());
  const [failed, setFailed] = useState<ReadonlySet<string>>(new Set());
  const [attempts, setAttempts] = useState<ReadonlyMap<string, number>>(new Map());
  const keys = useMemo(() => contributions.map((each) => each.key), [contributions]);
  const keyList = keys.join("\u0000");
  // One reporter and one failure callback per column, the same functions while the columns stay, so the hidden
  // components do not report again on every render.
  const callbacks = useMemo(() => {
    const made = new Map<string, { readonly report: (title: string | null, data: unknown) => void; readonly fail: () => void }>();
    for (const key of keyList === "" ? [] : keyList.split("\u0000")) {
      made.set(key, {
        report: (title, data) =>
          setReported((current) => {
            const before = current.get(key);
            if (before !== undefined && before.title === title && Object.is(before.data, data)) {
              return current;
            }
            return new Map(current).set(key, { title, data });
          }),
        fail: () => setFailed((current) => (current.has(key) ? current : new Set([...current, key]))),
      });
    }
    return made;
  }, [keyList]);

  const columnViews = useMemo(() => {
    const result = new Map<string, ContributedColumnView>();
    for (const contribution of contributions) {
      const key = contribution.key;
      const module = contribution.module.displayName;
      const known = reported.get(key);
      const broken = failed.has(key);
      const attempt = attempts.get(key) ?? 0;
      const load = loadersOf(contribution.value).cell;
      const onFail = callbacks.get(key)?.fail ?? noop;
      const declared = contribution.value.title;
      result.set(key, {
        key,
        title:
          known?.title ??
          (declared === undefined ? t("grid.contributedLoading", { module }) : contributorT(contribution, declared)),
        width: contribution.value.width ?? "normal",
        failure: broken ? t("grid.contributedFailed", { module }) : null,
        retry: t("grid.retry"),
        onRetry: () => {
          setFailed((current) => new Set([...current].filter((each) => each !== key)));
          setAttempts((current) => new Map(current).set(key, attempt + 1));
        },
        cell: (entry) =>
          broken ? (
            <span aria-hidden className="text-text-secondary">—</span>
          ) : known === undefined ? null : (
            <ContributionOutlet
              key={attempt}
              contribution={contribution}
              load={load}
              props={{ entry: viewOf(entry), data: known.data }}
              fallback={
                <Failed onFail={onFail}>
                  <span aria-hidden className="text-text-secondary">—</span>
                </Failed>
              }
            />
          ),
      });
    }
    return result;
  }, [contributions, reported, failed, attempts, callbacks, t, contributorT]);

  const sourceElements = (
    <div hidden>
      {contributions.map((contribution) =>
        failed.has(contribution.key) ? null : (
          <ContributionOutlet
            key={`${contribution.key} ${attempts.get(contribution.key) ?? 0}`}
            contribution={contribution}
            load={loadersOf(contribution.value).source}
            props={{ report: callbacks.get(contribution.key)?.report ?? noop }}
            fallback={<Failed onFail={callbacks.get(contribution.key)?.fail ?? noop} />}
          />
        ),
      )}
    </div>
  );

  return { keys, views: columnViews, sources: sourceElements };
}
