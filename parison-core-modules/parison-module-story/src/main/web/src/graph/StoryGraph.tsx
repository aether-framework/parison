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
 * The graph of a story: how its moments, threads, people and flags hang together, drawn from what is written down.
 *
 * @packageDocumentation
 */

import { layoutTimeline, openDocument, useLanguage, usePreference, useViewState } from "@parison/module-sdk";
import { Button, GraphList, GraphView, Loading, Select } from "@parison/ui";
import { useId, useMemo } from "react";
import type { ReactElement } from "react";

import { preferences } from "../preferences.ts";

import { graphMessages } from "./messages.ts";
import type { StoryReading } from "./reading.ts";
import { flagName, type GraphFilter, momentsFor, NO_FILTER, NO_THREAD, personName, presentFilter, storyGraph, titleOf } from "./storyGraph.ts";
import { useStoryReading } from "./useStoryReading.ts";
import "./graph.css";
import "../module.css";

/** The value of a picker that keeps everything; a picker's value is never empty. */
const ALL = "*";

/** How wide a moment is drawn: two lines of it hold a title that is a short sentence. */
const MOMENT_WIDTH = 216;

/**
 * Shows the story's graph, as a picture or in words. It fills its parent, which needs a height.
 *
 * @returns the graph, or what will be here while there are fewer than two moments
 */
export function StoryGraph(): ReactElement {
  const t = graphMessages.useT();
  const { ready, complete, retry, reading, partName } = useStoryReading();
  const [wantedRows, setRows] = usePreference(preferences.graphRows);
  const [shape, setShape] = usePreference(preferences.graphShape);
  const [view, setView] = usePreference(preferences.graphView);
  const [filter, setFilter] = useViewState<GraphFilter>("graph", NO_FILTER);
  const anyone = reading.people.some((person) => person.moments.length > 0);
  const rows = wantedRows === "people" && anyone ? "people" : "threads";
  const model = useMemo(() => storyGraph(reading, rows, partName, t), [reading, rows, partName, t]);
  const layout = useMemo(() => layoutTimeline(model, { nodeWidth: MOMENT_WIDTH }), [model]);
  const shown = useMemo(() => momentsFor(reading, filter), [reading, filter]);
  if (!ready) return <Loading />;
  const missing = complete ? null : (
    <div role="status" className="flex flex-wrap items-center gap-x-3 gap-y-1 text-ui text-foreground">
      <p>{t("graph.incomplete")}</p>
      <Button size="sm" variant="outline" onClick={retry}>{t("graph.again")}</Button>
    </div>
  );
  if (reading.moments.length < 2) return <Beginning reading={reading}>{missing}</Beginning>;
  return (
    <div className="story-graph flex h-full min-h-0 flex-col">
      <div className="flex shrink-0 flex-col gap-2 border-b border-border px-4 py-3">
        <div className="flex flex-wrap items-center gap-x-4 gap-y-2">
          {anyone ? <Choice label={t("graph.rows")} value={rows} options={[["threads", t("graph.threads")], ["people", t("graph.people")]]} onChoose={setRows} /> : null}
          <Filters reading={reading} filter={filter} onFilter={setFilter} />
          <div className="sm:ms-auto">
            <Choice label={t("graph.shape")} value={shape ?? "picture"} options={[["picture", t("graph.picture")], ["list", t("graph.list")]]} onChoose={setShape} />
          </div>
        </div>
        <div className="flex min-h-7 flex-wrap items-center gap-x-3 gap-y-1 text-ui text-text-secondary">
          <p role="status">{shown === undefined ? t("graph.count", { count: reading.moments.length }) : shown.size === 0 ? t("graph.nothing") : t("graph.shown", { shown: shown.size, count: reading.moments.length })}</p>
          {shown === undefined ? null : <Button size="sm" variant="ghost" onClick={() => setFilter(NO_FILTER)}>{t("graph.clear")}</Button>}
          <EmptyThreads reading={reading} />
        </div>
        {missing}
      </div>
      {shape === "list"
        ? <GraphList label={t("graph.label")} model={model} layout={layout} {...(shown === undefined ? {} : { shown })} onOpen={openDocument} className="min-h-0 flex-1 overflow-auto" />
        : <GraphView label={t("graph.label")} model={model} layout={layout} camera={view} onCamera={setView} {...(shown === undefined ? {} : { shown })} onOpen={openDocument} className="min-h-0 flex-1" />}
    </div>
  );
}

/** The properties of {@link Choice}. */
interface ChoiceProps<T extends string> {
  /** What is chosen here. */
  readonly label: string;
  /** The chosen value. */
  readonly value: T;
  /** The values with their words. */
  readonly options: readonly (readonly [T, string])[];
  /** Chooses a value. */
  readonly onChoose: (value: T) => void;
}

/**
 * Offers two ways to look at the same thing, side by side.
 *
 * @param props - the values
 * @returns the buttons
 */
function Choice<T extends string>({ label, value, options, onChoose }: ChoiceProps<T>): ReactElement {
  return (
    <div role="group" aria-label={label} className="flex gap-1">
      {options.map(([option, words]) => (
        <Button key={option} size="sm" variant={option === value ? "secondary" : "ghost"} aria-pressed={option === value} onClick={() => onChoose(option)}>{words}</Button>
      ))}
    </div>
  );
}

/** The properties of {@link Filters}. */
interface FiltersProps {
  /** The story as read. */
  readonly reading: StoryReading;
  /** What the person chose. */
  readonly filter: GraphFilter;
  /** Chooses. */
  readonly onFilter: (filter: GraphFilter) => void;
}

/**
 * Offers what the graph can be narrowed to: only what occurs in a moment, and no picker without a choice.
 *
 * @param props - the story and the filter
 * @returns the pickers
 */
function Filters({ reading, filter, onFilter }: FiltersProps): ReactElement {
  const t = graphMessages.useT();
  const present = presentFilter(reading, filter);
  const loose = reading.moments.some((moment) => moment.threads.length === 0);
  const threads = reading.threads.filter((thread) => thread.moments.length > 0).map((thread) => ({ value: thread.id, label: thread.name.trim() === "" ? t("graph.unnamedThread") : thread.name }));
  const pickers = [
    { key: "thread", label: t("graph.thread"), all: t("graph.allThreads"), options: threads.length > 0 && loose ? [...threads, { value: NO_THREAD, label: t("graph.noThread") }] : threads },
    { key: "person", label: t("graph.person"), all: t("graph.allPeople"), options: reading.people.filter((person) => person.moments.length > 0).map((person) => ({ value: person.id, label: personName(person, t) })) },
    { key: "flag", label: t("graph.flag"), all: t("graph.allFlags"), options: reading.flags.map((flag) => ({ value: flag.id, label: flagName(flag, t) })) },
  ] as const;
  return (
    <>
      {pickers.filter((picker) => picker.options.length > 0).map(({ key, label, all, options }) => (
        <div key={key} className="min-w-0 max-w-48">
          <Select aria-label={label} value={present[key] ?? ALL} options={[{ value: ALL, label: all }, ...options]} onValueChange={(value) => onFilter({ ...present, [key]: value === ALL ? null : value })} />
        </div>
      ))}
    </>
  );
}

/**
 * Names the threads that no moment is in yet: they have no line, so a sentence says that they are there.
 *
 * @param props - the story as read
 * @returns the sentence, or nothing
 */
function EmptyThreads({ reading }: { readonly reading: StoryReading }): ReactElement | null {
  const t = graphMessages.useT();
  const language = useLanguage();
  const empty = reading.threads.filter((thread) => thread.moments.length === 0);
  if (empty.length === 0) return null;
  const names = empty.map((thread) => thread.name.trim() === "" ? t("graph.unnamedThread") : t("graph.quoted", { name: thread.name }));
  return <p>{t("graph.empty", { count: empty.length, names: new Intl.ListFormat(language, { type: "conjunction" }).format(names) })}</p>;
}

/** The properties of {@link Beginning}. */
interface BeginningProps {
  /** The story as read. */
  readonly reading: StoryReading;
  /** What could not be read. */
  readonly children: ReactElement | null;
}

/**
 * Says what will be here while there is nothing to connect yet.
 *
 * @param props - the story
 * @returns the words, with the way to the one moment
 */
function Beginning({ reading, children }: BeginningProps): ReactElement {
  const t = graphMessages.useT();
  const title = useId();
  const [moment] = reading.moments;
  return (
    <section aria-labelledby={title} className="h-full min-h-0 overflow-auto">
      <div className="mx-auto flex max-w-[62ch] flex-col items-start gap-4 px-5 py-10 sm:px-8 sm:pt-[12vh]">
        {children}
        <h2 id={title} className="text-title text-balance text-foreground">{t(moment === undefined ? "graph.begin.none" : "graph.begin.one")}</h2>
        <p className="text-reading text-pretty text-foreground">{t("graph.begin.text")}</p>
        <p className="text-ui text-pretty text-text-secondary">{t("graph.begin.from")}</p>
        {moment === undefined ? null : <Button variant="outline" className="h-auto max-w-full whitespace-normal py-1.5 text-start" onClick={() => openDocument(moment.id)}>{t("graph.begin.open", { title: titleOf(moment, t) })}</Button>}
      </div>
    </section>
  );
}
