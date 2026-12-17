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
 * The cast of a project: every character by face and name, with its role, where it is right now on the world clock
 * and whether something about it needs fixing, then the archetypes they are built on. New characters and archetypes
 * are made here, and the cast's roles, activities and fields are kept in their own tabs.
 *
 * @packageDocumentation
 */

import { openDocument, useDocument, useModuleDocuments, useProblems, useViewState } from "@parison/module-sdk";
import { Input, Loading, NO_FIELD_DRAFTS, StateIcon, StateLabel, Tabs } from "@parison/ui";
import type { FieldSchemaDrafts } from "@parison/ui";
import { CircleDot, Footprints, House, MapPin, Search } from "lucide-react";
import { useMemo, useState } from "react";
import type { ReactElement } from "react";

import { messages } from "../messages.ts";
import { faceOf, roleName, useArchetypes, useCast } from "../service/characters.ts";
import type { ArchetypeEntry } from "../service/characters.ts";
import { ARCHETYPE_DOCUMENT, CAST_DOCUMENT, CHARACTER_DOCUMENT } from "../service/documents.ts";
import type { CastJson } from "../service/documents.ts";
import { Face } from "../service/Face.tsx";
import { stringRef, useStoredTexts } from "../service/texts.ts";
import type { StringRefJson } from "../service/texts.ts";
import { resolve } from "../editor/inherit/model/inheritance.ts";
import { TieWriters } from "../editor/relations/TieWriters.tsx";

import { CastFields, FIELD_DRAFTS_KEY, unfinishedDrafts } from "./edit/CastFields.tsx";
import { CastVocabulary } from "./edit/CastVocabulary.tsx";
import { castEditorMessages } from "./edit/messages.ts";
import type { CastMember } from "./edit/model/castEdits.ts";
import { NewCharacter } from "./edit/NewCharacter.tsx";
import { axisMinute, nowOf } from "./today.ts";
import type { Now } from "./today.ts";
import { useCastDay, useClockNow, useMapNames } from "./useCastDay.ts";
import "../module.css";

/** A character as a card shows it. */
interface Member {
  /** The document id. */
  readonly id: string;
  /** The name people know it by. */
  readonly name: string;
  /** Whether the name is a stand-in because it has none. */
  readonly unnamed: boolean;
  /** Its role's name, or `null`. */
  readonly role: string | null;
  /** Its face. */
  readonly portrait: ReturnType<typeof faceOf>;
  /** The archetype it is built on, or `null`. */
  readonly archetype: string | null;
}

/** The tabs of the cast view. */
const TABS = ["members", "vocabulary", "fields"] as const;

/** A tab of the cast view. */
type Tab = (typeof TABS)[number];

/**
 * Formats a minute of the day as a clock time.
 *
 * @param minute - the minute, 0 to 1439
 * @returns the time, such as `08:05`
 */
function clockTime(minute: number): string {
  const hours = Math.floor(minute / 60) % 24;
  return `${String(hours).padStart(2, "0")}:${String(minute % 60).padStart(2, "0")}`;
}

/**
 * Shows the project's cast.
 *
 * @returns the view
 */
export function CastView(): ReactElement {
  const t = messages.useT();
  const et = castEditorMessages.useT();
  const handle = useDocument(CAST_DOCUMENT);
  const characters = useModuleDocuments(CHARACTER_DOCUMENT);
  const archetypeDocuments = useModuleDocuments(ARCHETYPE_DOCUMENT);
  const archetypes = useArchetypes();
  const cast = useCast();
  const [tab, setTab] = useViewState<Tab>("tab", "members");
  const [fieldDrafts] = useViewState<FieldSchemaDrafts>(FIELD_DRAFTS_KEY, NO_FIELD_DRAFTS);
  const unfinished = unfinishedDrafts(fieldDrafts);
  const [query, setQuery] = useState("");
  const resolved = useMemo(
    () => characters.documents.map((document) => ({ document, resolution: resolve(document.id, document.content, archetypes.lookup) })),
    [characters, archetypes],
  );
  const nameRefs = useMemo(() => {
    const refs = new Map<string, StringRefJson>();
    for (const { document, resolution } of resolved) {
      const ref = stringRef(resolution.values.name);
      if (ref !== null) refs.set(document.id, ref);
    }
    return refs;
  }, [resolved]);
  const names = useStoredTexts(nameRefs);
  const members = useMemo<Member[]>(
    () =>
      resolved
        .map(({ document, resolution }) => {
          const text = names.get(document.id)?.trim() ?? "";
          const name = text || document.name;
          return {
            id: document.id,
            name: name || t("cast.unnamed"),
            unnamed: name === "",
            role: roleName(resolution.values.role, cast),
            portrait: faceOf(resolution.values.portraits, cast),
            archetype: document.content.inherits?.archetype.document ?? null,
          };
        })
        .sort((a, b) => Number(a.unnamed) - Number(b.unnamed) || a.name.localeCompare(b.name)),
    [resolved, names, cast, t],
  );
  const castMembers = useMemo<CastMember[]>(
    () => [
      ...members.map((member) => ({ id: member.id, name: member.name, content: characters.documents.find((document) => document.id === member.id)?.content })),
      ...archetypeDocuments.documents.map((document) => ({ id: document.id, name: document.name || t("cast.unnamedArchetype"), content: document.content })),
    ],
    [members, characters, archetypeDocuments, t],
  );
  const now = useClockNow();
  const revision = characters.documents.map((document) => `${document.id}@${String(document.version)}`).join(",");
  const day = useCastDay(now, revision);
  const places = useMemo(() => {
    const byCharacter = new Map<string, Now>();
    if (day.result === null || now === null) return byCharacter;
    const minute = axisMinute(now.minute, day.result.from);
    for (const simulated of day.result.characters) byCharacter.set(simulated.character, nowOf(simulated, minute));
    return byCharacter;
  }, [day.result, now]);
  const mapIds = [...places.values()].flatMap((place) => (place.kind === "at" && place.map !== null ? [place.map] : place.kind === "walking" && place.to !== null ? [place.to] : []));
  const mapNames = useMapNames(mapIds);
  const needle = query.trim().toLocaleLowerCase();
  const shown = needle === "" ? members : members.filter((member) => member.name.toLocaleLowerCase().includes(needle) || (member.role?.toLocaleLowerCase().includes(needle) ?? false));
  if (characters.status === "loading") return <Loading pane />;
  const canEdit = handle.canEdit;
  return (
    <div className="flex h-full min-h-0 flex-col gap-6 overflow-auto px-6 py-6">
      <header className="flex flex-wrap items-end justify-between gap-4">
        <div className="flex flex-col gap-1">
          <h1 className="text-title text-foreground">{t("cast.title")}</h1>
          <p className="text-ui text-text-secondary">
            {now === null ? t("cast.noClock") : t("cast.clock", { day: now.day + 1, time: clockTime(now.minute) })}
          </p>
        </div>
        <NewCharacter kind="character" archetypes={archetypes} canCreate={canEdit} />
      </header>
      {canEdit ? null : <p className="text-ui text-text-secondary">{et("readOnly")}</p>}
      <TieWriters tell="notice" />
      <Tabs.Root value={tab} onValueChange={(next) => setTab(next as Tab)} className="flex flex-col gap-6">
        <Tabs.List aria-label={et("tabs.label")}>
          {TABS.map((entry) => (
            <Tabs.Trigger key={entry} value={entry}>
              {et(`tabs.${entry}`)}
              {entry === "fields" && unfinished > 0 ? (
                <span className="ml-1.5 inline-flex items-center gap-1 text-caption text-state-unsaved-text">
                  <CircleDot aria-hidden className="size-3" />
                  {et("fields.unfinished", { count: unfinished })}
                </span>
              ) : null}
            </Tabs.Trigger>
          ))}
        </Tabs.List>
        <Tabs.Content value="members" className="flex flex-col gap-8">
          {members.length === 0 ? null : (
            <div className="relative w-full max-w-xs">
              <Search aria-hidden className="pointer-events-none absolute top-1/2 left-3 size-4 -translate-y-1/2 text-text-secondary" />
              <Input type="search" value={query} onChange={(event) => setQuery(event.target.value)} placeholder={t("cast.find")} aria-label={t("cast.findLabel")} className="pl-9" />
            </div>
          )}
          {day.failure === null ? null : <p className="text-ui text-text-secondary">{t("cast.nowFailed", { reason: day.failure })}</p>}
          {members.length === 0 ? (
            <section className="flex max-w-lg flex-col gap-2 py-4">
              <h2 className="text-heading text-foreground">{et("empty.title")}</h2>
              <p className="text-ui text-text-secondary">{canEdit ? et("empty.body") : t("cast.noneHint")}</p>
            </section>
          ) : shown.length === 0 ? (
            <p className="text-ui text-text-secondary">{t("cast.noMatch", { query: query.trim() })}</p>
          ) : (
            <ul className="grid grid-cols-[repeat(auto-fill,minmax(18rem,1fr))] gap-3">
              {shown.map((member) => (
                <MemberCard key={member.id} member={member} now={now === null ? null : (places.get(member.id) ?? (day.working ? "working" : { kind: "unknown" }))} mapNames={mapNames} cast={cast} />
              ))}
            </ul>
          )}
          <ArchetypeList archetypes={archetypes.list} members={members} action={canEdit ? <NewCharacter kind="archetype" archetypes={archetypes} canCreate /> : null} />
        </Tabs.Content>
        <Tabs.Content value="vocabulary">
          <CastVocabulary handle={handle} members={castMembers} />
        </Tabs.Content>
        <Tabs.Content value="fields">
          <CastFields handle={handle} />
        </Tabs.Content>
      </Tabs.Root>
    </div>
  );
}

/** The properties of {@link MemberCard}. */
interface MemberCardProps {
  /** The character. */
  readonly member: Member;
  /** Where it is, `"working"` while that is worked out, or `null` without a clock. */
  readonly now: Now | "working" | null;
  /** The names of maps by id. */
  readonly mapNames: ReadonlyMap<string, string>;
  /** The cast, for the names of activities. */
  readonly cast: CastJson;
}

/**
 * Shows one character: face, name, role, where it is and what needs fixing. The whole card opens it.
 *
 * @param props - the properties
 * @returns the card
 */
function MemberCard({ member, now, mapNames, cast }: MemberCardProps): ReactElement {
  const t = messages.useT();
  const problems = useProblems(member.id);
  const count = problems.problems.filter((problem) => problem.severity !== "info").length;
  return (
    <li>
      <button
        type="button"
        onClick={() => openDocument(member.id)}
        aria-label={t("cast.open", { name: member.name })}
        className="flex h-full w-full items-start gap-3 rounded-lg border border-border bg-card p-3 text-left transition-colors hover:bg-glass-hover focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-ring"
      >
        <Face portrait={member.portrait} name={member.name} />
        <span className="flex min-w-0 flex-1 flex-col gap-0.5">
          <span className={member.unnamed ? "text-heading truncate text-text-secondary" : "text-heading truncate text-foreground"}>{member.name}</span>
          {member.role === null ? null : <span className="text-ui truncate text-text-secondary">{member.role}</span>}
          {now === null ? null : <NowLine now={now} mapNames={mapNames} cast={cast} />}
          {count === 0 ? null : <StateLabel state="problem" label={t("cast.problems", { count })} className="mt-1" />}
        </span>
      </button>
    </li>
  );
}

/** The properties of {@link NowLine}. */
interface NowLineProps {
  /** Where the character is. */
  readonly now: Now | "working";
  /** The names of maps by id. */
  readonly mapNames: ReadonlyMap<string, string>;
  /** The cast. */
  readonly cast: CastJson;
}

/**
 * Says where a character is right now.
 *
 * @param props - the properties
 * @returns the line
 */
function NowLine({ now, mapNames, cast }: NowLineProps): ReactElement {
  const t = messages.useT();
  const place = (map: string | null): string => (map === null ? t("cast.now.unknownMap") : (mapNames.get(map) ?? t("cast.now.unknownMap")));
  const line = (icon: ReactElement | null, text: string, quiet = false): ReactElement => (
    <span className={quiet ? "text-ui flex items-start gap-1.5 text-text-secondary" : "text-ui flex items-start gap-1.5 text-foreground"}>
      {icon}
      <span className="line-clamp-2 min-w-0">{text}</span>
    </span>
  );
  if (now === "working") return line(null, t("cast.now.working"), true);
  switch (now.kind) {
    case "at": {
      if (now.home) return line(<House aria-hidden className="mt-0.5 size-4 shrink-0 text-text-secondary" />, now.map === null ? t("cast.now.home") : t("cast.now.homeAt", { place: place(now.map) }));
      const activity = now.activity === null ? null : (cast.activities?.find((entry) => entry.id === now.activity)?.name ?? null);
      return line(
        <MapPin aria-hidden className="mt-0.5 size-4 shrink-0 text-text-secondary" />,
        activity === null ? t("cast.now.at", { place: place(now.map) }) : t("cast.now.atDoing", { activity, place: place(now.map) }),
      );
    }
    case "walking":
      return line(
        <Footprints aria-hidden className="mt-0.5 size-4 shrink-0 text-text-secondary" />,
        now.to === null ? t("cast.now.walkingSomewhere") : now.late > 0 ? t("cast.now.walkingLate", { place: place(now.to), late: now.late }) : t("cast.now.walking", { place: place(now.to) }),
      );
    case "noPlan":
      return (
        <span className="text-ui flex items-start gap-1.5 text-foreground">
          <StateIcon state="outdated" />
          <span className="line-clamp-2 min-w-0">{now.reason === "REUSE_CYCLE" ? t("cast.now.cycle") : now.home ? t("cast.now.noPlanHome") : t("cast.now.noPlan")}</span>
        </span>
      );
    default:
      return line(null, t("cast.now.unknown"), true);
  }
}

/** The properties of {@link ArchetypeList}. */
interface ArchetypeListProps {
  /** The archetypes. */
  readonly archetypes: readonly ArchetypeEntry[];
  /** The characters. */
  readonly members: readonly Member[];
  /** The button that makes an archetype, or `null` when the person may not. */
  readonly action: ReactElement | null;
}

/**
 * Lists the archetypes with how many characters are built on each.
 *
 * @param props - the properties
 * @returns the section, or nothing without archetypes and without the right to make one
 */
function ArchetypeList({ archetypes, members, action }: ArchetypeListProps): ReactElement | null {
  const t = messages.useT();
  if (archetypes.length === 0 && action === null) return null;
  return (
    <section aria-labelledby="cast-archetypes" className="flex flex-col gap-3">
      <div className="flex flex-wrap items-end justify-between gap-4">
        <div className="flex flex-col gap-1">
          <h2 id="cast-archetypes" className="text-heading text-foreground">
            {t("cast.archetypes")}
          </h2>
          <p className="text-ui text-text-secondary">{t("cast.archetypesHint")}</p>
        </div>
        {action}
      </div>
      <ul className="flex flex-col">
        {archetypes.map((archetype) => {
          const count = members.filter((member) => member.archetype === archetype.id).length;
          const name = archetype.name || t("cast.unnamedArchetype");
          return (
            <li key={archetype.id}>
              <button
                type="button"
                onClick={() => openDocument(archetype.id)}
                className="flex min-h-9 w-full items-baseline justify-between gap-4 rounded-md px-2 py-1.5 text-left hover:bg-glass-hover focus-visible:outline-2 focus-visible:outline-ring"
              >
                <span className="text-ui truncate text-foreground">{name}</span>
                <span className="text-caption shrink-0 text-text-secondary">{count === 0 ? t("cast.builtOnNone") : t("cast.builtOn", { count })}</span>
              </button>
            </li>
          );
        })}
      </ul>
    </section>
  );
}
