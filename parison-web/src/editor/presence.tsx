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
 * Who else has a document open, as the explorer, the tabs and the document's header show it, and the state of the
 * live connection.
 *
 * @packageDocumentation
 */

import { actorName, type LivePerson, type LiveStatus } from "@parison/module-sdk";
import type { LiveHost } from "@parison/module-sdk/host";
import { Avatar, cn } from "@parison/ui";
import { CloudOff, Hourglass } from "lucide-react";
import { type ReactElement, useCallback, useEffect, useSyncExternalStore } from "react";
import { useTranslation } from "react-i18next";
import type { TFunction } from "i18next";

import { moduleRuntime } from "@/modules/runtime/runtime";
import { useSavingWaits } from "@/modules/runtime/savingWaits";

/** Nobody. */
const NOBODY: ReadonlyMap<string, readonly LivePerson[]> = new Map();

/** No people on a document. */
const NO_ONE: readonly LivePerson[] = Object.freeze([]);

/** How many avatars a stack shows before it counts the rest. */
const SHOWN = 3;

/**
 * Returns the live channel of the signed-in user's bridge.
 *
 * @returns the channel, or `null` when the shell has none
 */
function liveChannel(): LiveHost | null {
  return moduleRuntime().bridge.live?.() ?? null;
}

/**
 * Follows who else has which document of a project open, for the documents the person can see.
 *
 * @param projectId - the project
 * @returns the people per document id
 */
export function useProjectPresence(projectId: string): ReadonlyMap<string, readonly LivePerson[]> {
  const live = liveChannel();
  const subscribe = useCallback(
    (listener: () => void) => (live === null ? () => undefined : live.subscribePeople(projectId, listener)),
    [live, projectId],
  );
  const read = useCallback(() => (live === null ? NOBODY : live.people(projectId)), [live, projectId]);
  return useSyncExternalStore(subscribe, read, read);
}

/**
 * Follows who else has one document open.
 *
 * @param projectId - the project
 * @param documentId - the document
 * @returns the people, sorted by name
 */
export function useDocumentPresence(projectId: string, documentId: string): readonly LivePerson[] {
  return useProjectPresence(projectId).get(documentId) ?? NO_ONE;
}

/**
 * Holds an entry open on the live channel while the component is mounted, so others see the person on it; a file's
 * tab uses it, as a document's store does for the document.
 *
 * @param projectId - the project
 * @param entryId - the document or file
 */
export function useHoldPresence(projectId: string, entryId: string): void {
  useEffect(() => {
    const live = liveChannel();
    return live === null ? undefined : live.subscribePeers(projectId, entryId, () => undefined);
  }, [projectId, entryId]);
}

/**
 * Follows the state of the live connection.
 *
 * @returns the state
 */
export function useLiveConnection(): LiveStatus {
  const live = liveChannel();
  const subscribe = useCallback((listener: () => void) => (live === null ? () => undefined : live.subscribeStatus(listener)), [live]);
  const read = useCallback((): LiveStatus => (live === null ? "unavailable" : live.status()), [live]);
  return useSyncExternalStore(subscribe, read, read);
}

/**
 * Names people as a sentence part in the interface language: "Ada, Ben and Cem", "Ada、Ben", with each name formed
 * as the language addresses a person.
 *
 * @param people - the people
 * @param language - the interface language
 * @param name - forms one name, such as `Ada` or `Adaさん`
 * @returns the names joined
 */
export function namePeople(people: readonly LivePerson[], language: string, name: (person: LivePerson) => string): string {
  const names = people.map(name);
  return typeof Intl.ListFormat === "function" ? new Intl.ListFormat(language, { type: "conjunction" }).format(names) : names.join(", ");
}

/**
 * Names one person who has a document open, as a sentence addresses them; an agent with its person, "Aiko (via
 * Claude)", never as the person alone.
 *
 * @param t - the shell's translate function
 * @param language - the interface language
 * @param person - the person, or the agent acting for one
 * @returns the name
 */
export function presenceName(t: TFunction, language: string, person: LivePerson): string {
  return person.agent === undefined ? t("presence.person", { name: person.displayName }) : actorName(person, language);
}

/**
 * Tells people and agents apart: an agent shares its person's account id, so it is keyed by its participant id.
 *
 * @param person - the person, or the agent acting for one
 * @returns the key
 */
export function presenceKey(person: LivePerson): string {
  return person.participant ?? person.agent?.connectionId ?? person.id;
}

/**
 * Returns the sentence that says who has a document open, for a label or a description.
 *
 * @param t - the shell's translate function
 * @param language - the interface language
 * @param people - the people
 * @returns the sentence, such as "Open now by Ada and Ben", or an empty text without people
 */
export function presenceSentence(t: TFunction, language: string, people: readonly LivePerson[]): string {
  if (people.length === 0) {
    return "";
  }
  return t("presence.openBy", {
    names: namePeople(people, language, (person) => presenceName(t, language, person)),
    count: people.length,
  });
}

/**
 * Returns the sentence that says who has a document open, in the interface language.
 *
 * @param people - the people
 * @returns the sentence, or an empty text without people
 */
export function usePresenceSentence(people: readonly LivePerson[]): string {
  const { t, i18n } = useTranslation();
  return presenceSentence(t, i18n.language, people);
}

/**
 * The avatars of the people who have a document open: up to three, overlapping, and the count of the rest.
 *
 * @remarks
 * Decoration beside a text that names the people: the caller puts {@link usePresenceSentence} into the element's
 * accessible name or description, and the stack shows it as its tooltip. An agent shows with its robot badge, or as
 * its own square avatar when it appears as a participant of its own. Each avatar carries an edge of the presence
 * color, which says "here now", the difference to the explorer's "changed since your last visit" avatar.
 *
 * @param props - the people, extra classes, and the tooltip
 * @returns the stack, or `null` without people
 */
export function PresenceAvatars({
  people,
  title,
  className,
}: {
  readonly people: readonly LivePerson[];
  readonly title: string;
  readonly className?: string;
}): ReactElement | null {
  if (people.length === 0) {
    return null;
  }
  const shown = people.slice(0, people.length > SHOWN ? SHOWN - 1 : SHOWN);
  const rest = people.length - shown.length;
  return (
    <span aria-hidden title={title} data-presence="" className={cn("flex shrink-0 items-center", className)}>
      {shown.map((person) => (
        <Avatar
          key={presenceKey(person)}
          person={person}
          className="-ms-1 size-6 border-2 border-live text-caption ring-2 ring-background first:ms-0 forced-colors:border-[CanvasText]"
        />
      ))}
      {rest > 0 ? (
        <span className="-ms-1 inline-flex h-6 min-w-6 items-center justify-center rounded-full border border-border bg-secondary px-1 text-caption font-semibold tabular-nums text-foreground ring-2 ring-background">
          +{rest}
        </span>
      ) : null}
    </span>
  );
}

/**
 * Who else is in the document, written out in its header, and a note while the live connection is down or changes wait.
 *
 * @remarks
 * The names are visible text, so nobody has to hover to learn who is there; a long list is cut and the whole sentence
 * stays in the tooltip. While the connection is down nobody's presence is current, so the people give way to an
 * "Reconnecting…" note in the offline hue with its icon, which says that saving goes on. A note in the same hue says
 * when a busy server has kept the document's changes waiting for a while; the people stay beside it.
 *
 * @param props - the project and the document
 * @returns the presence, or `null` when nobody else is there, the connection is fine and nothing waits
 */
export function DocumentPresence({ projectId, documentId }: { readonly projectId: string; readonly documentId: string }): ReactElement | null {
  const { t, i18n } = useTranslation();
  const people = useDocumentPresence(projectId, documentId);
  const status = useLiveConnection();
  const waits = useSavingWaits(documentId);
  const sentence = usePresenceSentence(people);
  if (status === "offline") {
    return (
      <p title={t("presence.offlineHint")} data-live="offline" className="flex h-7 shrink-0 items-center gap-1.5 text-caption font-medium text-state-offline-text">
        <CloudOff aria-hidden className="size-3.5 shrink-0" />
        <span>{t("presence.offline")}</span>
        <span className="sr-only">{t("presence.offlineHint")}</span>
      </p>
    );
  }
  const waiting = waits ? (
    <p title={t("presence.waitingHint")} data-live="waiting" className="flex h-7 shrink-0 items-center gap-1.5 text-caption font-medium text-state-offline-text">
      <Hourglass aria-hidden className="size-3.5 shrink-0" />
      <span>{t("presence.waiting")}</span>
      <span className="sr-only">{t("presence.waitingHint")}</span>
    </p>
  ) : null;
  if (people.length === 0) {
    return waiting;
  }
  const names = namePeople(people, i18n.language, (person) => presenceName(t, i18n.language, person));
  const here = (
    <p className="flex min-w-0 shrink items-center gap-2 text-ui text-text-secondary" title={sentence}>
      <PresenceAvatars people={people} title={sentence} />
      <span className="sr-only">{sentence}</span>
      <span aria-hidden className="max-w-[28rem] truncate">
        {t("presence.here", { names, count: people.length })}
      </span>
    </p>
  );
  return (
    <>
      {here}
      {waiting}
    </>
  );
}
