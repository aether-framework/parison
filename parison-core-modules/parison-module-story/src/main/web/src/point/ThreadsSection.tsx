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
 * The threads a moment belongs to.
 *
 * @packageDocumentation
 */

import { stableId, useDraft, useModuleDocument } from "@parison/module-sdk";
import type { DocumentHandle } from "@parison/module-sdk";
import { Button, Input, cn } from "@parison/ui";
import { Check, Plus } from "lucide-react";
import { useState } from "react";
import type { ReactElement } from "react";

import type { StoryJson } from "../api.ts";
import { setPointThread } from "../model/points.ts";
import { addThread } from "../model/story.ts";
import { STORY_DOCUMENT } from "../service/documents.ts";
import { nextColor } from "../threads/palette.ts";
import { ThreadMark } from "../threads/ThreadMark.tsx";

import { pointMessages } from "./messages.ts";
import type { SectionProps } from "./PeopleSection.tsx";
import { Section } from "./Section.tsx";

/** The properties of {@link ThreadsSection}. */
export interface ThreadsSectionProps extends SectionProps {
  /** The document id of the story. */
  readonly storyId: string;
}

/**
 * Offers the story's threads to switch on and off, and begins a new one on the spot.
 *
 * @param props - the properties
 * @returns the section
 */
export function ThreadsSection({ point, storyId }: ThreadsSectionProps): ReactElement {
  const t = pointMessages.useT();
  const state = useModuleDocument(STORY_DOCUMENT, storyId);
  if (state.status !== "ready") {
    return (
      <Section title={t("threads.title")}>
        {state.status === "loading" ? null : <p className="text-ui text-text-secondary">{t("threads.unread")}</p>}
      </Section>
    );
  }
  const story = state.document;
  const threads = story.content.threads;
  const gone = point.held.threads.filter((entry) => !threads.some((thread) => thread.id === entry.id));
  const toggle = (id: string, on: boolean): void => {
    point.change((content) => setPointThread(content, id, on), { label: t("threads.changed") });
  };
  return (
    <Section title={t("threads.title")}>
      {threads.length === 0 ? <p className="text-ui text-pretty text-text-secondary">{t("threads.none")}</p> : (
        <ul className="flex flex-wrap gap-1.5">
          {threads.map((thread) => {
            const on = point.held.threads.some((entry) => entry.id === thread.id);
            if (!point.canEdit && !on) return null;
            return (
              <li key={thread.id} className="max-w-full">
                <button
                  type="button"
                  aria-pressed={on}
                  disabled={!point.canEdit}
                  onClick={() => toggle(thread.id, !on)}
                  className={cn("text-ui flex min-h-9 max-w-full items-center gap-2 rounded-full border px-3 text-foreground transition-colors focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-ring enabled:cursor-pointer enabled:hover:bg-muted motion-reduce:transition-none", on ? "border-primary bg-muted" : "border-field-edge")}
                >
                  <ThreadMark name={thread.name.trim() === "" ? t("threads.unnamed") : thread.name} color={thread.color} />
                  {on ? <Check aria-hidden className="size-3.5 shrink-0" /> : null}
                </button>
              </li>
            );
          })}
        </ul>
      )}
      {gone.map((entry) => (
        <p key={entry.id} className="text-ui flex flex-wrap items-center gap-2 text-text-secondary">
          {t("threads.gone")}
          {point.canEdit ? <Button variant="link" size="sm" onClick={() => toggle(entry.id, false)}>{t("threads.take")}</Button> : null}
        </p>
      ))}
      {point.canEdit && story.canEdit ? <NewThread story={story} onBegun={(id) => toggle(id, true)} /> : null}
    </Section>
  );
}

/** The properties of {@link NewThread}. */
interface NewThreadProps {
  /** The story. */
  readonly story: DocumentHandle<StoryJson>;
  /** Called with the id of the new thread. */
  readonly onBegun: (id: string) => void;
}

/**
 * Asks for the name of a new thread and begins it.
 *
 * @param props - the properties
 * @returns the button, or the field after it was pressed
 */
function NewThread({ story, onBegun }: NewThreadProps): ReactElement {
  const t = pointMessages.useT();
  const [name, setName] = useState<string | null>(null);
  // A typed name counts as unsaved until the thread begins.
  useDraft("newThread", name === null || name.trim() === "" ? null : { flush: () => false });
  if (name === null) return <Button variant="tertiary" size="sm" className="self-start" onClick={() => setName("")}><Plus aria-hidden />{t("threads.create")}</Button>;
  /** Puts the thread into the story first, so that the moment never names one that is not there. */
  const begin = (): void => {
    if (name.trim() === "") return;
    const thread = { id: stableId(), name: name.trim(), color: nextColor(story.content.threads.map((entry) => entry.color)), question: "" };
    if (story.change((content) => addThread(content, thread), { label: t("threads.create") }) !== "applied") return;
    onBegun(thread.id);
    setName(null);
  };
  return (
    <form className="flex flex-wrap items-center gap-2" onSubmit={(event) => { event.preventDefault(); begin(); }}>
      <Input autoFocus className="min-w-0 flex-1" value={name} aria-label={t("threads.createLabel")} placeholder={t("threads.createLabel")} onChange={(event) => setName(event.target.value)} onKeyDown={(event) => { if (event.key === "Escape" && name === "") setName(null); }} />
      <Button type="submit" variant="secondary" disabled={name.trim() === ""}>{t("threads.begin")}</Button>
    </form>
  );
}
