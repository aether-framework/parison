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
 * The editor of a character or an archetype: its face and name on top, its sections below.
 *
 * @packageDocumentation
 */

import { actionRef, openDocument, useAction, useConfirm, useDocument, useEditorContext, useLanguage, useModuleDocuments, useService, useViewState } from "@parison/module-sdk";
import { Button, IconButton, Tabs } from "@parison/ui";
import { Trash2 } from "lucide-react";
import { useState } from "react";
import type { ReactElement } from "react";

import { messages } from "../../messages.ts";
import { faceOf, roleName, useArchetypes, useCast, useResolution } from "../../service/characters.ts";
import { ARCHETYPE_DOCUMENT, CHARACTER_DOCUMENT } from "../../service/documents.ts";
import { Face } from "../../service/Face.tsx";
import { stringRef, useStoredText } from "../../service/texts.ts";
import { Aspects, useLastAspects } from "../aspects/Aspects.tsx";
import { TeamFields } from "../fields/TeamFields.tsx";
import { sectionMessages } from "../inherit/ui/messages.ts";
import { Misfits } from "../inherit/ui/Misfits.tsx";
import { Day, Look } from "../look/Look.tsx";
import type { SectionCast, SectionProps } from "../inherit/ui/section.ts";
import { Basics, HomeGuide } from "../basics/Basics.tsx";
import { useAdoptName } from "../basics/useAdoptName.ts";
import { Profile } from "../profile/Profile.tsx";
import { Relations } from "../relations/Relations.tsx";
import { TieWriters } from "../relations/TieWriters.tsx";
import { Social } from "../social/Social.tsx";
import { useTextDrafts, useTextEdits, useTextField } from "../profile/textStore.ts";

import { heldSentences, holdersOf } from "./held.ts";
import { SECTIONS } from "./sections.ts";
import type { Section } from "./sections.ts";
import "../../module.css";

/** Moves a character or archetype to the trash with its texts. */
export const CHARACTER_TRASH = actionRef<{ readonly character: string; readonly version: number }, { readonly texts: number }>("core.npc.character_trash", 1);

/** The properties of {@link CharacterFrame}. */
interface CharacterFrameProps {
  /** What the document is. */
  readonly kind: "character" | "archetype";
}

/**
 * Edits the open character.
 *
 * @returns the editor
 */
export function CharacterEditor(): ReactElement {
  return <CharacterFrame kind="character" />;
}

/**
 * Edits the open archetype.
 *
 * @returns the editor
 */
export function ArchetypeEditor(): ReactElement {
  return <CharacterFrame kind="archetype" />;
}

/**
 * Lays out a character or archetype: its face, name and role, then its sections.
 *
 * @param props - the properties
 * @returns the editor
 */
function CharacterFrame({ kind }: CharacterFrameProps): ReactElement {
  const t = messages.useT();
  const st = sectionMessages.useT();
  const type = kind === "archetype" ? ARCHETYPE_DOCUMENT : CHARACTER_DOCUMENT;
  const handle = useDocument(type);
  const context = useEditorContext();
  const id = context.document.id;
  const content = handle.content;
  const lastAspects = useLastAspects(content);
  const archetypes = useArchetypes();
  const cast = useCast();
  const resolution = useResolution(id, content, archetypes.lookup);
  const store = useTextEdits();
  useTextDrafts(store, id);
  const translation = useService("core.translation/strings@1", "^1.0") !== null;
  const name = useStoredText(stringRef(resolution.values.name));
  const description = useStoredText(stringRef(resolution.values.description));
  const [section, setSection] = useViewState<Section>("section", "profile");
  const readOnly = !handle.canEdit;
  const nameField = useTextField(store, id, "name");
  const typed = nameField.draft;
  const shownName = (typed ?? name.text ?? "").trim() || context.document.name || t(kind === "archetype" ? "cast.unnamedArchetype" : "cast.unnamed");
  const archetypeId = content.inherits?.archetype.document ?? null;
  const archetypeName = archetypeId === null ? null : (archetypes.list.find((entry) => entry.id === archetypeId)?.name ?? null);
  const inheritedFrom = (slot: "name" | "description"): string | undefined => {
    const from = resolution.valueFrom[slot];
    if (from === undefined || from === id) return undefined;
    return archetypes.list.find((entry) => entry.id === from)?.name ?? undefined;
  };
  // Until the archetypes are read, what the character inherits is unknown, and a first edit could hide it. An
  // archetype that is gone holds nothing back; one that could not be read does, and the person can read it again or
  // build on another.
  const unread = resolution.broken?.kind === "missing" ? resolution.broken.archetype : null;
  const waiting = unread !== null && archetypes.loading;
  const failed = unread !== null && !waiting && archetypes.failed.includes(unread);
  const role = roleName(resolution.values.role, cast);
  useAdoptName({ id, documentName: context.document.name, named: resolution.values.name !== undefined, chainKnown: resolution.broken === null, canEdit: !readOnly, translation, typing: typed !== null || nameField.stored !== null });
  const sectionProps: SectionProps = {
    id,
    name: shownName,
    archetype: kind === "archetype",
    handle,
    resolution,
    archetypes,
    cast: cast as SectionCast,
    readOnly: readOnly || waiting || failed,
  };
  return (
    <div className="flex h-full min-h-0 flex-col overflow-auto">
      <header className="flex flex-wrap items-center gap-4 px-6 pt-6 pb-4">
        <Face portrait={faceOf(resolution.values.portraits, cast)} name={shownName} size="header" />
        <div className="flex min-w-0 flex-1 flex-col gap-1">
          <h1 className="text-title truncate text-foreground">{shownName}</h1>
          <p className="text-ui flex flex-wrap items-center gap-x-3 gap-y-1 text-text-secondary">
            {kind === "archetype" ? <span>{t("editor.archetype")}</span> : <span>{role === null ? t("editor.noRole") : t("editor.role", { role })}</span>}
            {archetypeId === null ? null : (
              <button
                type="button"
                className="rounded-sm underline decoration-border underline-offset-4 hover:text-foreground hover:decoration-current focus-visible:outline-2 focus-visible:outline-ring"
                onClick={() => openDocument(archetypeId)}
              >
                {t("editor.builtOn", { name: archetypeName ?? t("cast.unnamedArchetype") })}
              </button>
            )}
          </p>
        </div>
        {readOnly ? null : <TrashButton id={id} name={shownName} />}
      </header>
      {readOnly ? <p className="text-ui px-6 pb-2 text-text-secondary">{t("editor.readOnly")}</p> : null}
      <div role="status" className="contents">
        {(waiting || failed) && !readOnly ? (
          <div className="flex flex-wrap items-center gap-x-3 gap-y-1 px-6 pb-2">
            <p className="text-ui max-w-prose text-text-secondary">{t(waiting ? "editor.archetypeWaiting" : "editor.archetypeFailed")}</p>
            {failed ? (
              <Button variant="ghost" size="sm" onClick={archetypes.retry}>
                {t("editor.archetypeRetry")}
              </Button>
            ) : null}
          </div>
        ) : null}
      </div>
      <TieWriters tell="notice" className="mx-6 mb-3" />
      <Misfits handle={handle} cast={cast} readOnly={readOnly} />
      <HomeGuide {...sectionProps} />
      <Tabs.Root value={section} onValueChange={(next) => setSection(next as Section)} className="flex flex-1 flex-col">
        <Tabs.List aria-label={t("editor.sections", { name: shownName })} className="mx-6">
          {SECTIONS.map((entry) => (
            <Tabs.Trigger key={entry} value={entry}>
              {entry === "profile" || entry === "look" || entry === "day" ? t(`editor.${entry}`) : st(`tabs.${entry}`)}
            </Tabs.Trigger>
          ))}
        </Tabs.List>
        <Tabs.Content value="profile" className="px-6 py-6">
          <Profile
            store={store}
            owner={id}
            name={name}
            description={description}
            inheritedFrom={{ name: inheritedFrom("name"), description: inheritedFrom("description") }}
            exportKey={content.key}
            translation={translation}
            readOnly={sectionProps.readOnly}
          />
          <div className="mt-8">
            <Basics {...sectionProps} />
          </div>
        </Tabs.Content>
        <Tabs.Content value="look" className="px-6 py-6">
          <Look {...sectionProps} />
        </Tabs.Content>
        <Tabs.Content value="fields" className="px-6 py-6">
          <TeamFields {...sectionProps} />
        </Tabs.Content>
        <Tabs.Content value="aspects" className="px-6 py-6">
          <Aspects {...sectionProps} last={lastAspects} />
        </Tabs.Content>
        <Tabs.Content value="relations" className="px-6 py-6">
          <Relations {...sectionProps} />
        </Tabs.Content>
        <Tabs.Content value="social" className="px-6 py-6">
          <Social {...sectionProps} />
        </Tabs.Content>
        <Tabs.Content value="day" className="px-6 py-6">
          <Day {...sectionProps} />
        </Tabs.Content>
      </Tabs.Root>
    </div>
  );
}

/** The properties of {@link TrashButton}. */
interface TrashButtonProps {
  /** The document id. */
  readonly id: string;
  /** The name people know it by. */
  readonly name: string;
}

/**
 * Moves the character to the trash with its texts, after the person confirms.
 *
 * @param props - the properties
 * @returns the button and, after a failure, why
 */
function TrashButton({ id, name }: TrashButtonProps): ReactElement {
  const t = messages.useT();
  const language = useLanguage();
  const confirm = useConfirm();
  const trash = useAction(CHARACTER_TRASH);
  const characters = useModuleDocuments(CHARACTER_DOCUMENT);
  const archetypes = useModuleDocuments(ARCHETYPE_DOCUMENT);
  const [failure, setFailure] = useState<string | null>(null);
  const version = [...characters.documents, ...archetypes.documents].find((document) => document.id === id)?.version;
  const run = async (): Promise<void> => {
    const sure = await confirm({ title: t("editor.trashTitle", { name }), consequence: t("editor.trashConsequence"), confirmLabel: t("editor.trash") });
    if (!sure || version === undefined) return;
    setFailure(null);
    try {
      await trash.run({ character: id, version });
    } catch (error: unknown) {
      const holders = holdersOf(error);
      if (holders !== null) {
        const list = new Intl.ListFormat(language, { type: "conjunction" });
        setFailure(
          heldSentences(holders)
            .map((sentence) => t(`editor.${sentence.key}`, { name, names: list.format(sentence.names) }))
            .join(" "),
        );
        return;
      }
      setFailure(t("editor.trashFailed", { name, reason: error instanceof Error ? error.message : String(error) }));
    }
  };
  return (
    <div className="flex flex-col items-end gap-1">
      <IconButton label={t("editor.trash")} icon={<Trash2 />} disabled={trash.pending || version === undefined} onClick={() => void run()} />
      {failure === null ? null : (
        <p role="alert" className="text-ui max-w-xs text-right text-foreground">
          {failure}
        </p>
      )}
    </div>
  );
}
