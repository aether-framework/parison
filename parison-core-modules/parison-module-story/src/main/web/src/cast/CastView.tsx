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
 * The cast of a story: who is in it, what they are to it, and what is written about them.
 *
 * @packageDocumentation
 */

import { openDocument } from "@parison/module-sdk";
import type { DocumentHandle } from "@parison/module-sdk";
import { Avatar, Button, Combobox, Loading, StateIcon, cn } from "@parison/ui";
import { useId, useMemo } from "react";
import type { ReactElement } from "react";

import type { StoryJson } from "../api.ts";
import { ARC_QUESTIONS } from "../model/arcs.ts";
import type { Moments } from "../points/useMoments.ts";
import { useStoryArcs } from "../service/useStory.ts";

import { CharactersWay } from "./CharactersWay.tsx";
import { castMessages } from "./messages.ts";
import { castOf, ROLES, roleAnswered } from "./people.ts";
import type { CastMember } from "./people.ts";
import { useBeginArc } from "./useBeginArc.ts";
import type { ArcBeginner, Beginning } from "./useBeginArc.ts";
import { useCharacters } from "./useCharacters.ts";

/** The properties of {@link CastView}. */
export interface CastViewProps {
  /** The story. */
  readonly story: DocumentHandle<StoryJson>;
  /** Its moments. */
  readonly moments: Pick<Moments, "status" | "points" | "complete" | "retry">;
}

/**
 * Shows everybody who is in the story already, and lets the person take in another character of the project.
 *
 * @param props - the properties
 * @returns the cast
 */
export function CastView({ story, moments }: CastViewProps): ReactElement {
  const t = castMessages.useT();
  const id = useId();
  const characters = useCharacters();
  const arcs = useStoryArcs();
  const beginner = useBeginArc();
  const { held, canEdit } = story;
  const cast = useMemo(() => castOf({ characters: characters.names, arcs: arcs.arcs, points: moments.points, story: held }), [characters.names, arcs.arcs, moments.points, held]);
  const others = useMemo(() => {
    const there = new Set(cast.map((member) => member.character));
    return [...characters.names].filter(([character]) => !there.has(character)).map(([value, label]) => ({ value, label })).sort((one, other) => one.label.localeCompare(other.label));
  }, [cast, characters.names]);
  if (arcs.status === "loading" || moments.status === "loading" || characters.status === "loading") return <Loading pane />;
  const empty = cast.length === 0;
  const elsewhere = beginner.beginning === null || cast.some((member) => member.character === beginner.beginning?.character) ? null : beginner.beginning;
  /**
   * Begins the arc of somebody who is not in the story yet.
   *
   * @param character - the document id of the character
   */
  const take = (character: string): void => {
    const name = characters.names.get(character);
    if (name !== undefined) beginner.begin(character, name, roleAnswered(held, name));
  };
  return (
    <div className="h-full min-h-0 overflow-auto">
      <div className={cn("mx-auto flex w-full max-w-[calc(68ch+4rem)] flex-col gap-6 px-5 py-6 sm:px-8", empty ? "sm:pt-[12vh]" : null)}>
        <header className="flex flex-col gap-2">
          <h1 id={`${id}-title`} className={cn("text-balance text-foreground", empty ? "text-title" : "text-heading")}>{t(empty ? "cast.none" : "cast.title")}</h1>
          <p className="text-ui max-w-[68ch] text-pretty text-text-secondary">{t("cast.why")}</p>
          {canEdit ? null : <p className="text-ui text-text-secondary">{t("readOnly")}</p>}
        </header>
        {arcs.complete ? null : <Unread told={t("unread.arcs")} onRetry={arcs.retry} />}
        {moments.complete ? null : <Unread told={t("unread.moments")} onRetry={moments.retry} />}
        {empty ? null : (
          <ul aria-label={t("cast.list")} className="flex flex-col divide-y divide-border">
            {cast.map((member) => (
              <Member key={member.character ?? member.arc?.id} member={member} arcsRead={arcs.complete} momentsRead={moments.complete} namesRead={characters.status !== "error"} canEdit={canEdit} beginner={beginner} />
            ))}
          </ul>
        )}
        <div className="flex flex-col items-start gap-2">
          <CharactersWay characters={characters} canEdit={canEdit} main={empty} />
          {!canEdit || characters.status === "off" || others.length === 0 ? null : (
            <>
              <p id={`${id}-other`} className="text-ui font-medium text-foreground">{t("cast.other")}</p>
              <Combobox value={null} options={others} disabled={beginner.beginning?.state === "running"} aria-label={t("cast.other")} aria-describedby={`${id}-creates`} placeholder={t("arc.choose")} emptyText={t("cast.otherEmpty")} className="w-full max-w-sm" onValueChange={take} />
              <p id={`${id}-creates`} className="text-ui text-pretty text-text-secondary">{t("cast.creates")}</p>
            </>
          )}
          <Outcome beginning={elsewhere} />
        </div>
      </div>
    </div>
  );
}

/** The properties of {@link Unread}. */
interface UnreadProps {
  /** What is missing. */
  readonly told: string;
  /** Reads it again. */
  readonly onRetry: () => void;
}

/**
 * Says that not everything could be read, so that nobody takes what is missing for empty.
 *
 * @param props - the properties
 * @returns the message with a way to read again
 */
function Unread({ told, onRetry }: UnreadProps): ReactElement {
  const t = castMessages.useT();
  return (
    <div role="alert" className="flex flex-col items-start gap-2">
      <p className="text-ui flex items-start gap-2 text-foreground">
        <StateIcon state="problem" className="mt-0.5 shrink-0" />
        {told}
      </p>
      <Button variant="secondary" size="sm" onClick={onRetry}>{t("characters.readAgain")}</Button>
    </div>
  );
}

/** The properties of {@link Member}. */
interface MemberProps {
  /** The member. */
  readonly member: CastMember;
  /** Whether every arc could be read. */
  readonly arcsRead: boolean;
  /** Whether every moment could be read. */
  readonly momentsRead: boolean;
  /** Whether the characters could be read. */
  readonly namesRead: boolean;
  /** Whether the person may write. */
  readonly canEdit: boolean;
  /** What begins an arc. */
  readonly beginner: ArcBeginner;
}

/**
 * Shows one person of the story.
 *
 * @param props - the properties
 * @returns the row
 */
function Member({ member, arcsRead, momentsRead, namesRead, canEdit, beginner }: MemberProps): ReactElement {
  const t = castMessages.useT();
  const { arc, character, moments } = member;
  const known = member.name ?? (namesRead ? t("cast.unnamed") : "…");
  const name = character === null ? t("cast.nobodys", { name: known }) : known;
  const role = ROLES.find((entry) => entry === member.role);
  const written = arc !== null ? t("cast.answered", { answered: member.answered, count: ARC_QUESTIONS.length }) : t(arcsRead ? "cast.notBegun" : "cast.notRead");
  const there = momentsRead ? (moments === 0 ? t("cast.noMoment") : t("cast.moments", { count: moments })) : moments === 0 ? t("cast.momentsUnread") : t("cast.momentsAtLeast", { count: moments });
  const mine = beginner.beginning?.character === character && arc === null ? beginner.beginning : null;
  return (
    <li className="flex flex-col gap-3 py-4">
      <div className="flex flex-wrap items-center gap-x-4 gap-y-3">
        {member.name === null ? null : <span aria-hidden className="shrink-0"><Avatar person={{ displayName: member.name, username: member.name }} className="size-9" /></span>}
        <div className="flex min-w-0 flex-1 basis-56 flex-col items-start gap-0.5">
          {arc === null ? <p className="text-reading wrap-anywhere text-foreground">{name}</p> : (
            <Button variant="link" className="text-reading h-auto min-h-7 max-w-full justify-start px-0 text-left whitespace-normal wrap-anywhere" aria-label={t("cast.open", { name })} onClick={() => openDocument(arc.id)}>{name}</Button>
          )}
          <p className="text-ui text-pretty text-text-secondary">{member.role === null ? t("cast.noRole") : role === undefined ? t("cast.newerRole") : t(`roles.${role}`)}</p>
        </div>
        <ul className="text-ui flex flex-col text-text-secondary sm:items-end">
          <li>{written}</li>
          <li>{there}</li>
        </ul>
        {arc !== null || !canEdit || character === null || !member.found || member.name === null ? null : (
          <Button variant="secondary" size="sm" aria-disabled={beginner.beginning?.state === "running" ? true : undefined} aria-label={t("cast.beginNamed", { name })} onClick={() => beginner.begin(character, known, member.role)}>{t("cast.begin")}</Button>
        )}
      </div>
      <Outcome beginning={mine} />
    </li>
  );
}

/**
 * Says what became of an arc the person asked for.
 *
 * @param props - the arc, `null` for none
 * @returns the message, read aloud when it changes
 */
function Outcome({ beginning }: { readonly beginning: Beginning | null }): ReactElement {
  const t = castMessages.useT();
  return (
    <div role="status" className="empty:hidden">
      {beginning === null ? null : beginning.state === "running" ? <p className="text-ui text-text-secondary">{t("cast.beginning", { name: beginning.name })}</p> : (
        <p className="text-ui flex items-start gap-2 text-foreground">
          <StateIcon state="problem" className="mt-0.5 shrink-0" />
          {beginning.state === "failed" ? t("cast.failed", { name: beginning.name, reason: beginning.reason }) : t(`cast.${beginning.state}`, { name: beginning.name })}
        </p>
      )}
    </div>
  );
}
