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
 * One moment of the story: what happens, and whatever else the person wants to say about it.
 *
 * @packageDocumentation
 */

import { openDocument, stableId, useDocument, useEditorContext, useLanguage, useProjectWork, useViewState } from "@parison/module-sdk";
import type { JsonPath } from "@parison/module-sdk";
import { Button, Select } from "@parison/ui";
import { Plus } from "lucide-react";
import { useEffect, useId, useLayoutEffect, useRef } from "react";
import type { ReactElement } from "react";

import type { AgreementKey, StoryJson } from "../api.ts";
import { SHAPES, shapeOf, textIn } from "../catalog.ts";
import { messages } from "../messages.ts";
import { addNote, setAgreement, setPointSlot, setPointText } from "../model/points.ts";
import { earlierSlots, slotsOf } from "../model/story.ts";
import { useListAction } from "../points/useListAction.ts";
import { NAME_POINT } from "../service/actions.ts";
import { POINT_DOCUMENT, pointPlace } from "../service/documents.ts";
import { SavingStopped } from "../service/SavingStopped.tsx";
import { TextPlace } from "../service/TextPlace.tsx";
import { useStory, useStoryPoints } from "../service/useStory.ts";

import { FlagsSection } from "./FlagsSection.tsx";
import { pointMessages } from "./messages.ts";
import { NotesSection } from "./NotesSection.tsx";
import { PeopleSection } from "./PeopleSection.tsx";
import type { SectionProps } from "./PeopleSection.tsx";
import { PointWay } from "./PointWay.tsx";
import { Section } from "./Section.tsx";
import { ThreadsSection } from "./ThreadsSection.tsx";
import "../module.css";

/** What a moment can say beyond its sentence, in the order it is offered. */
const EXTRAS = ["people", "threads", "flags", "notes", "part"] as const;

/** One of them. */
type Extra = (typeof EXTRAS)[number];

/**
 * Shows a moment. Only its two texts and what is filled are fields; everything else is offered by name.
 *
 * @returns the view
 */
export function PointView(): ReactElement {
  const t = pointMessages.useT();
  const shared = messages.useT();
  const id = useId();
  const { document: { id: documentId } } = useEditorContext();
  const point = useDocument(POINT_DOCUMENT);
  const { story } = useStory();
  const { points } = useStoryPoints();
  const { documents } = useProjectWork();
  const [asked, setAsked] = useViewState<readonly string[]>("asked", []);
  const area = useRef<HTMLDivElement>(null);
  const opened = useRef<Extra | null>(null);
  useLayoutEffect(() => {
    if (opened.current === null) return;
    const section = area.current?.querySelector(`[data-extra="${opened.current}"]`);
    if (section === null || section === undefined) return;
    opened.current = null;
    // The first thing to answer with, or the section itself for one that only says something.
    (section.querySelector<HTMLElement>("input, textarea, button, [role=combobox]") ?? section.querySelector<HTMLElement>("section"))?.focus();
  });
  const rename = useNameOfTitle(documentId, point.held.title, () => point.flush());

  const content = point.held;
  const filled: Readonly<Record<Extra, boolean>> = {
    people: content.people.length > 0,
    threads: content.threads.length > 0,
    flags: content.flags.length > 0,
    notes: content.notes.length > 0,
    part: content.slotId !== "",
  };
  const possible: Readonly<Record<Extra, boolean>> = { people: true, threads: story !== null, flags: true, notes: true, part: story !== null && story.content.slots.length > 0 };
  const shown = (extra: Extra): boolean => possible[extra] && (filled[extra] || (point.canEdit && asked.includes(extra)));
  const offered = point.canEdit ? EXTRAS.filter((extra) => possible[extra] && !shown(extra)) : [];
  /**
   * Shows what was offered, with the keyboard in it. A note begins at once: an empty section would only ask again.
   *
   * @param extra - what the person chose
   */
  const offer = (extra: Extra): void => {
    opened.current = extra;
    if (extra === "notes" && point.change((held) => addNote(held, stableId(), ""), { label: t("notes.added") }) === "applied") return;
    setAsked([...asked, extra]);
  };
  /**
   * Finds the way to a text that is too long; every text of a moment is on the screen.
   *
   * @param path - the place of the text
   * @returns `here` for a text there is a field for
   */
  const wayTo = (path: JsonPath): "here" | null => (path[0] === "title" || path[0] === "summary" || path[0] === "notes" ? "here" : null);
  const targets = content.serves.map((entry) => ({ id: entry.id, document: documents.find((document) => document.id === entry.target.document) }));
  return (
    <div className="h-full min-h-0 overflow-auto">
      <div ref={area} className="mx-auto flex w-full max-w-[calc(68ch+4rem)] flex-col gap-6 px-5 py-5 sm:px-8">
        <PointWay id={documentId} storyId={story?.id ?? null} points={points} />
        <SavingStopped document={point} told={t("point.stopped")} placeOf={pointPlace} wayTo={wayTo} />
        <h1 className="sr-only">{content.title.trim() === "" ? shared("place.point") : content.title}</h1>
        {point.canEdit ? null : <p className="text-ui text-text-secondary">{shared("field.readOnly")}</p>}
        <div className="flex flex-col gap-1.5" onBlur={rename}>
          <p id={`${id}-title`} className="text-ui font-medium text-foreground">{shared("place.title")}</p>
          <TextPlace document={point} path={["title"]} read={(held) => held.title} write={(held, text) => setPointText(held, "title", text)} labelledBy={`${id}-title`} changeLabel={shared("place.title")} rows={1} className="text-heading min-h-0" />
        </div>
        <div className="flex flex-col gap-1.5">
          <p id={`${id}-summary`} className="text-ui font-medium text-foreground">{shared("place.summary")}</p>
          <TextPlace document={point} path={["summary"]} read={(held) => held.summary} write={(held, text) => setPointText(held, "summary", text)} labelledBy={`${id}-summary`} changeLabel={shared("place.summary")} rows={4} />
        </div>
        {EXTRAS.filter(shown).map((extra) => (
          <div key={extra} data-extra={extra}>
            {extra === "people" ? <PeopleSection point={point} />
              : extra === "flags" ? <FlagsSection point={point} />
                : extra === "notes" ? <NotesSection point={point} />
                  : story === null ? null
                    : extra === "threads" ? <ThreadsSection point={point} storyId={story.id} />
                      : <PartSection point={point} story={story.content} />}
          </div>
        ))}
        {offered.length === 0 ? null : (
          <section aria-labelledby={`${id}-more`} className="flex flex-col gap-2 border-t border-border pt-5">
            <h2 id={`${id}-more`} className="text-ui text-text-secondary">{t("point.more")}</h2>
            <div className="flex flex-wrap gap-1.5">
              {offered.map((extra) => (
                <Button key={extra} variant="secondary" size="sm" onClick={() => offer(extra)}>
                  <Plus aria-hidden />
                  {t(`add.${extra}`)}
                </Button>
              ))}
            </div>
          </section>
        )}
        <Section title={t("point.settled")}>
          <Select
            aria-label={t("point.settled")}
            className="self-start"
            value={content.state}
            disabled={!point.canEdit}
            onValueChange={(next) => point.change((held) => setAgreement(held, next as AgreementKey), { label: t("point.settled") })}
            options={[
              { value: "idea", label: t("point.idea") },
              { value: "drafted", label: t("point.drafted") },
              { value: "agreed", label: t("point.agreed") },
              ...(["idea", "drafted", "agreed"].includes(content.state) ? [] : [{ value: content.state, label: t("point.otherState") }]),
            ]}
          />
        </Section>
        {targets.length === 0 ? null : (
          <Section title={t("point.inGame")}>
            <ul className="flex flex-col items-start gap-1">
              {targets.map(({ id: key, document }) => (
                <li key={key}>
                  {document === undefined ? <span className="text-ui text-text-secondary">{t("point.inGameHidden")}</span> : <Button variant="link" size="sm" onClick={() => openDocument(document.id)}>{document.name}</Button>}
                </li>
              ))}
            </ul>
          </Section>
        )}
      </div>
    </div>
  );
}

/** The properties of {@link PartSection}. */
interface PartSectionProps extends SectionProps {
  /** The story with its parts. */
  readonly story: StoryJson;
}

/** The choice of no part; a list cannot hold an empty value. */
const NO_PART = "-";

/**
 * Asks in which part of the story the moment stands, and shows the question that part answers.
 *
 * @param props - the properties
 * @returns the section
 */
function PartSection({ point, story }: PartSectionProps): ReactElement {
  const t = pointMessages.useT();
  const language = useLanguage();
  const shape = shapeOf(story.shape);
  const parts = [...(shape === null ? [] : slotsOf(story, shape)), ...earlierSlots(story, SHAPES, [{ id: "", content: point.held }])];
  const slotId = point.held.slotId;
  const entry = parts.find((part) => part.slot.id === slotId)?.entry ?? null;
  return (
    <Section title={t("point.part")}>
      <Select
        aria-label={t("point.part")}
        value={slotId === "" ? NO_PART : slotId}
        disabled={!point.canEdit}
        onValueChange={(next) => point.change((held) => setPointSlot(held, next === NO_PART ? "" : next), { label: t("point.part") })}
        options={[
          { value: NO_PART, label: t("point.noPart") },
          ...parts.map((part) => ({ value: part.slot.id, label: part.entry === null ? t("point.unknownPart") : textIn(part.entry.label, language) })),
          ...(slotId === "" || parts.some((part) => part.slot.id === slotId) ? [] : [{ value: slotId, label: t("point.unknownPart") }]),
        ]}
      />
      {entry === null ? null : <p className="text-ui text-pretty text-text-secondary">{textIn(entry.question, language)}</p>}
    </Section>
  );
}

/**
 * Lets the name of the document follow the title when the person leaves the title, as long as nobody gave the document
 * a name of its own. The name is only a help in other lists, so a failure says nothing; the next time tries again.
 *
 * @param id - the document id
 * @param title - the title now
 * @param save - saves the title first
 * @returns what to do when the title loses the keyboard
 */
function useNameOfTitle(id: string, title: string, save: () => Promise<unknown>): () => void {
  const run = useListAction(NAME_POINT);
  const { documents, refresh } = useProjectWork();
  const version = documents.find((document) => document.id === id)?.version;
  const latest = useRef({ title, version });
  const moved = useRef<(() => void) | null>(null);
  useEffect(() => {
    latest.current = { title, version };
    moved.current?.();
  });
  const named = useRef(title);
  return () => {
    const { title: next } = latest.current;
    const was = named.current;
    if (next === was || next.trim() === "") return;
    void (async () => {
      await save();
      const { version: current } = latest.current;
      if (current === undefined) return;
      try {
        await run({ id, version: current, was });
      } catch (error: unknown) {
        // The project's list may still show the version before the save; read it again and try once more.
        if (typeof error !== "object" || error === null || !("status" in error) || error.status !== 409) throw error;
        refresh();
        await new Promise<void>((resolve) => {
          const timer = setTimeout(resolve, 1500);
          moved.current = () => {
            clearTimeout(timer);
            resolve();
          };
        });
        moved.current = null;
        const { version: later } = latest.current;
        if (later === undefined) return;
        await run({ id, version: later, was });
      }
      named.current = next;
    })().catch(() => undefined);
  };
}
