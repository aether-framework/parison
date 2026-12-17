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
 * The status of a story: how settled its moments are, which parts are open, what is left loose and what nobody touched
 * for a while. It reports in words and never rates what is written.
 *
 * @packageDocumentation
 */

import { openDocument, useLanguage, useProjectWork } from "@parison/module-sdk";
import { Button, Loading, StateIcon, StateLabel } from "@parison/ui";
import { CalendarClock } from "lucide-react";
import { useId, useMemo, useState } from "react";
import type { ReactElement, ReactNode } from "react";

import { useStoryReading } from "../graph/useStoryReading.ts";

import { statusMessages } from "./messages.ts";
import { UNTOUCHED_DAYS, storyStatus } from "./status.ts";
import type { StatusNote, StoryStatus as Status } from "./status.ts";

/** The strings of the status. */
type Words = ReturnType<typeof statusMessages.useT>;

/**
 * Shows the status of the story of the project.
 *
 * @returns the view
 */
export function StoryStatus(): ReactElement {
  const t = statusMessages.useT();
  const id = useId();
  const numbers = new Intl.NumberFormat(useLanguage());
  const { ready, complete, retry, reading, partName } = useStoryReading();
  const { documents } = useProjectWork();
  // The days are counted from when the page opened, so the list does not reorder itself while someone reads it.
  const [now] = useState(() => Date.now());
  const status = useMemo(() => storyStatus(reading, documents, now), [reading, documents, now]);
  if (!ready) return <Loading pane />;
  const figure = (count: number): string => numbers.format(count);
  const nothing = reading.moments.length === 0 && reading.slots.length === 0;
  return (
    <div className="h-full min-h-0 overflow-auto">
      <div className="mx-auto flex w-full max-w-[calc(68ch+4rem)] flex-col gap-8 px-5 py-6 sm:px-8">
        <header className="flex flex-col gap-2">
          <h1 className="text-heading text-balance text-foreground">{t("status.title")}</h1>
          <p className="text-ui text-pretty text-text-secondary">{t("status.why")}</p>
        </header>
        {complete ? null : (
          <div role="status" className="flex flex-wrap items-center gap-x-3 gap-y-1 text-ui text-foreground">
            <p className="flex items-start gap-2"><StateIcon state="problem" className="mt-0.5 shrink-0" />{t("status.unread")}</p>
            <Button size="sm" variant="outline" onClick={retry}>{t("status.retry")}</Button>
          </div>
        )}
        {nothing ? <p className="text-ui text-pretty text-foreground">{t("status.empty")}</p> : (
          <>
            <Section id={`${id}-states`} title={t("status.states")}>
              <p className="text-ui figures text-text-secondary">{t("status.total", { count: reading.moments.length, figure: figure(reading.moments.length) })}</p>
              <States status={status} t={t} figure={figure} />
            </Section>
            <Section id={`${id}-parts`} title={t("status.parts")}>
              {status.parts.length === 0 ? <p className="text-ui text-text-secondary">{t("status.noShape")}</p> : (
                <ul className="flex flex-col divide-y divide-border">
                  {status.parts.map((part) => (
                    <li key={part.id} className="flex flex-wrap items-baseline justify-between gap-x-4 gap-y-1 py-2">
                      <span className="text-ui text-foreground">{partName(part.id) ?? "–"}</span>
                      <span className="text-ui flex flex-wrap items-center gap-x-3 text-text-secondary">
                        {part.progress === "filled" ? <StateLabel state="done" label={t("status.filled")} />
                          : part.progress === "open" ? <StateLabel state="missing" label={t("status.open")} />
                            : <span className="inline-flex items-center gap-1.5"><CalendarClock aria-hidden className="size-4 shrink-0" />{t("status.later")}</span>}
                        <span className="figures">{part.moments === 0 ? t("status.inPartNone") : t("status.inPart", { count: part.moments, figure: figure(part.moments) })}</span>
                      </span>
                    </li>
                  ))}
                </ul>
              )}
            </Section>
            <Section id={`${id}-notes`} title={t("status.notes")}>
              {status.notes.length === 0 ? <p className="text-ui text-text-secondary">{t("status.noNotes")}</p> : (
                <ul className="flex flex-col gap-2">
                  {status.notes.map((note, index) => <Note key={`${note.code}:${note.document ?? ""}:${String(index)}`} note={note} t={t} />)}
                </ul>
              )}
            </Section>
            <Section id={`${id}-untouched`} title={t("status.untouched")}>
              <p className="text-ui text-pretty text-text-secondary">{t(status.untouched.shown.length === 0 ? "status.noUntouched" : "status.untouchedWhy", { days: figure(UNTOUCHED_DAYS) })}</p>
              {status.untouched.shown.length === 0 ? null : (
                <ul className="flex flex-col divide-y divide-border">
                  {status.untouched.shown.map((moment) => (
                    <li key={moment.id} className="flex flex-wrap items-baseline justify-between gap-x-4 gap-y-1 py-1.5">
                      <MomentLink id={moment.id} title={moment.title} t={t} />
                      <span className="text-ui figures text-text-secondary">{t("status.days", { count: moment.days, figure: figure(moment.days) })}</span>
                    </li>
                  ))}
                </ul>
              )}
              {status.untouched.more === 0 ? null : <p className="text-ui figures text-text-secondary">{t("status.more", { count: status.untouched.more, figure: figure(status.untouched.more) })}</p>}
            </Section>
          </>
        )}
      </div>
    </div>
  );
}

/**
 * A region that names the question it answers.
 *
 * @param props - the id of its heading, the question and what answers it
 * @returns the region
 */
function Section({ id, title, children }: { readonly id: string; readonly title: string; readonly children: ReactNode }): ReactElement {
  return (
    <section aria-labelledby={id} className="flex flex-col gap-3">
      <h2 id={id} className="text-ui font-medium text-foreground">{title}</h2>
      {children}
    </section>
  );
}

/**
 * The moments by state, in words with their counts.
 *
 * @param props - the status, the strings and how a number is written
 * @returns the list
 */
function States({ status, t, figure }: { readonly status: Status; readonly t: Words; readonly figure: (count: number) => string }): ReactElement {
  const rows = (["idea", "drafted", "agreed", "other"] as const).filter((state) => state !== "other" || status.counts.other > 0);
  return (
    <dl className="grid grid-cols-[minmax(0,1fr)_auto] gap-x-6 gap-y-1 sm:max-w-sm">
      {rows.map((state) => (
        <div key={state} className="contents">
          <dt className="text-ui text-foreground">{t(`status.${state}`)}</dt>
          <dd className="text-ui figures text-end text-foreground">{figure(status.counts[state])}</dd>
        </div>
      ))}
    </dl>
  );
}

/**
 * One loose end as a sentence, with a way to the document it lies in.
 *
 * @param props - the note and the strings
 * @returns the entry
 */
function Note({ note, t }: { readonly note: StatusNote; readonly t: Words }): ReactElement {
  const moment = note.moment === "" ? t("status.untitled") : note.moment;
  const name = note.name === "" ? t("status.someone") : note.name;
  return (
    <li className="flex flex-wrap items-baseline gap-x-3 gap-y-0.5">
      <span className="text-ui text-pretty wrap-anywhere text-foreground">{t(`status.note.${note.code}`, { moment, name })}</span>
      {note.document === null ? null : (
        <Button variant="link" size="sm" className="h-auto min-h-6 px-0" aria-label={t("status.openMoment", { moment: note.moment === "" ? name : moment })} onClick={() => openDocument(note.document ?? "")}>
          {t("status.openShort")}
        </Button>
      )}
    </li>
  );
}

/**
 * A way to a moment's own page.
 *
 * @param props - the document, its title and the strings
 * @returns the button
 */
function MomentLink({ id, title, t }: { readonly id: string; readonly title: string; readonly t: Words }): ReactElement {
  return (
    <Button variant="link" size="sm" className="h-auto min-h-6 px-0 text-left whitespace-normal wrap-anywhere" onClick={() => openDocument(id)}>
      {title === "" ? t("status.untitled") : title}
    </Button>
  );
}
