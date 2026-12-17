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
 * The roles characters play and the activities their stops name, each led by the question it answers. Every row
 * says who uses it; removing one that is in use asks first and names who keeps it.
 *
 * @packageDocumentation
 */

import { stableId, useConfirm, useDraft, useDraftPlaces, useKeptEntries, useLeftDraft } from "@parison/module-sdk";
import type { DocumentHandle, RemovedEntry } from "@parison/module-sdk";
import { Button, IconButton, Input, KeptEntryItem } from "@parison/ui";
import { Plus, Trash2 } from "lucide-react";
import { useId, useRef, useState } from "react";
import type { FormEvent, ReactElement } from "react";

import { CommitInput } from "../../editor/inherit/ui/CommitInput.tsx";
import { took } from "../../editor/inherit/ui/guarded.ts";
import type { CastJson } from "../../service/documents.ts";
import { useFocusLater } from "../../service/focus.ts";

import { castEditorMessages } from "./messages.ts";
import { activityUses, addActivity, addRole, rekeyActivity, removeActivity, removeRole, renameActivity, renameRole, roleUses } from "./model/castEdits.ts";
import type { CastMember } from "./model/castEdits.ts";

/** What the places of the roles' names start with. */
const ROLE = "role:";

/** What the places of the activities' fields start with. */
const ACTIVITY = "activity:";

/** The properties of {@link CastVocabulary}. */
export interface CastVocabularyProps {
  /** The cast document. */
  readonly handle: DocumentHandle<CastJson>;
  /** The characters and archetypes, by the names people know them by. */
  readonly members: readonly CastMember[];
}

/**
 * Joins names for a sentence, the first few and then how many more.
 *
 * @param names - the names
 * @returns the joined names
 */
function joined(names: readonly string[]): string {
  return names.length <= 4 ? names.join(", ") : `${names.slice(0, 4).join(", ")} +${String(names.length - 4)}`;
}

/**
 * Shows the roles and the activities.
 *
 * @param props - the properties
 * @returns the editors
 */
export function CastVocabulary({ handle, members }: CastVocabularyProps): ReactElement {
  return (
    <div className="flex max-w-3xl flex-col gap-10">
      <Roles handle={handle} members={members} />
      <Activities handle={handle} members={members} />
    </div>
  );
}

/** The properties of {@link AddRow}. */
interface AddRowProps {
  /** The field's place among the document's drafts. */
  readonly draftKey: string;
  /** Whether nothing can be added now; a name being typed stays in the field. */
  readonly readOnly: boolean;
  /** The label of the field. */
  readonly label: string;
  /** The text shown while the field is empty. */
  readonly placeholder: string;
  /** The button's text. */
  readonly button: string;
  /** What to say when the button is pressed with no name typed. */
  readonly missing: string;
  /**
   * Adds the entry.
   *
   * @param name - the typed name
   * @returns whether it was added
   */
  readonly onAdd: (name: string) => boolean;
}

/**
 * A field and a button that add an entry by its name.
 *
 * @param props - the properties
 * @returns the row
 */
function AddRow({ draftKey, readOnly, label, placeholder, button, missing, onAdd }: AddRowProps): ReactElement | null {
  const left = useLeftDraft(draftKey);
  const [name, setName] = useState(left ?? "");
  // A name typed for something not added yet is not in the document: it waits here, and the page never reads as saved.
  useDraft(draftKey, name.trim() === "" ? null : { flush: () => false, text: name });
  const [empty, setEmpty] = useState(false);
  const input = useRef<HTMLInputElement>(null);
  const problem = useId();
  const submit = (event: FormEvent): void => {
    event.preventDefault();
    if (readOnly) return;
    if (name.trim() === "") {
      setEmpty(true);
      input.current?.focus();
      return;
    }
    if (onAdd(name)) setName("");
  };
  if (readOnly && name.trim() === "") return null;
  return (
    <form onSubmit={submit} className="flex max-w-md flex-col gap-1">
      <div className="flex items-center gap-2">
        <Input
          ref={input}
          aria-label={label}
          value={name}
          readOnly={readOnly}
          placeholder={placeholder}
          autoComplete="off"
          aria-invalid={empty || undefined}
          aria-describedby={empty ? problem : undefined}
          onChange={(event) => {
            setName(event.target.value);
            setEmpty(false);
          }}
        />
        <Button type="submit" variant="secondary" disabled={readOnly}>
          <Plus aria-hidden className="size-4" />
          {button}
        </Button>
      </div>
      {empty ? (
        <p id={problem} role="alert" className="text-caption text-state-problem-text">
          {missing}
        </p>
      ) : null}
    </form>
  );
}

/**
 * The roles: name, who plays it, remove; and a field to add one.
 *
 * @param props - the properties
 * @returns the section
 */
function Roles({ handle, members }: CastVocabularyProps): ReactElement {
  const t = castEditorMessages.useT();
  const confirm = useConfirm();
  const heading = useId();
  const focusLater = useFocusLater();
  const toHeading = (): void => document.getElementById(heading)?.focus();
  const letGo = (removed: RemovedEntry): void => {
    removed.letGo();
    toHeading();
  };
  const readOnly = !handle.canEdit;
  // With one someone else removed while its name was typed still among them, until the person decided.
  const rows = useKeptEntries(handle, { path: ["roles"], idKey: "key", read: (cast) => cast.roles ?? [] });
  useDraftPlaces(ROLE, readOnly ? null : rows.map((row) => row.entry.key));
  const remove = async (key: string, name: string): Promise<void> => {
    const uses = roleUses(key, members);
    if (uses.length > 0) {
      const agreed = await confirm({
        title: t("roles.removeTitle", { name }),
        description: t("roles.removeBody", { names: joined(uses.map((use) => use.name)) }),
        consequence: t("roles.removeConsequence"),
        confirmLabel: t("roles.removeLabel"),
        destructive: true,
      });
      if (!agreed) return;
    }
    handle.change((current) => removeRole(current, key), { label: t("undo.removeRole") });
  };
  return (
    <section aria-labelledby={heading} className="flex flex-col gap-3">
      <div className="flex flex-col gap-1">
        <h2 id={heading} tabIndex={-1} className="text-heading text-foreground outline-none">
          {t("roles.question")}
        </h2>
        <p className="text-ui max-w-prose text-text-secondary">{t("roles.intro")}</p>
      </div>
      {rows.length === 0 ? (
        <p className="text-ui text-text-secondary">{t("roles.empty")}</p>
      ) : (
        <ul className="flex flex-col divide-y divide-border">
          {rows.map((row) => {
            const role = row.entry;
            const players = roleUses(role.key, members).length;
            return (
              <KeptEntryItem key={row.key} row={row} canEdit={handle.canEdit} className="py-2" onGone={toHeading}>
                <div className="flex flex-wrap items-center gap-x-4 gap-y-1">
                  <CommitInput
                    id={`${heading}-role-${role.key}`}
                    value={role.name}
                    label={t("roles.name", { name: role.name })}
                    readOnly={readOnly}
                    className="w-64"
                    check={(text) => (text.trim() === "" ? t("create.nameMissing") : null)}
                    onCommit={(next) => took(row.change((current) => renameRole(current, role.key, next), { label: t("undo.renameRole") }))}
                    draftKey={`${ROLE}${role.key}`}
                  />
                  <span className="text-caption font-mono text-text-secondary">{t("roles.key", { key: role.key })}</span>
                  <span className="text-caption flex-1 text-text-secondary">{players === 0 ? t("roles.unused") : t("roles.players", { count: players })}</span>
                  {readOnly ? null : (
                    <IconButton size="compact" variant="tertiary" label={t("roles.remove", { name: role.name })} icon={<Trash2 />} onClick={() => (row.removed === null ? void remove(role.key, role.name) : letGo(row.removed))} />
                  )}
                </div>
              </KeptEntryItem>
            );
          })}
        </ul>
      )}
      <AddRow
        draftKey="newRole"
        readOnly={readOnly}
        label={t("roles.addLabel")}
        placeholder={t("roles.addPlaceholder")}
        button={t("roles.add")}
        missing={t("create.nameMissing")}
        onAdd={(name) => {
          const added = addRole(handle.content, name)?.roles?.at(-1);
          if (added === undefined) return false;
          focusLater(`${heading}-role-${added.key}`);
          return took(handle.change((current) => addRole(current, name) ?? current, { label: t("undo.addRole") }));
        }}
      />
    </section>
  );
}

/**
 * The activities: name, export key, how many stops name it, remove; and a field to add one.
 *
 * @param props - the properties
 * @returns the section
 */
function Activities({ handle, members }: CastVocabularyProps): ReactElement {
  const t = castEditorMessages.useT();
  const confirm = useConfirm();
  const heading = useId();
  const focusLater = useFocusLater();
  const toHeading = (): void => document.getElementById(heading)?.focus();
  const letGo = (removed: RemovedEntry): void => {
    removed.letGo();
    toHeading();
  };
  const readOnly = !handle.canEdit;
  // With one someone else removed while it was typed in still among them, until the person decided.
  const rows = useKeptEntries(handle, { path: ["activities"], read: (cast) => cast.activities ?? [] });
  useDraftPlaces(ACTIVITY, readOnly ? null : rows.flatMap(({ entry }) => [`${entry.id}:name`, `${entry.id}:key`]));
  const remove = async (id: string, name: string): Promise<void> => {
    const uses = activityUses(id, members);
    if (uses.length > 0) {
      const agreed = await confirm({
        title: t("activities.removeTitle", { name }),
        description: t("activities.removeBody", { names: joined(uses.map((use) => use.member.name)) }),
        consequence: t("activities.removeConsequence"),
        confirmLabel: t("activities.removeLabel"),
        destructive: true,
      });
      if (!agreed) return;
    }
    handle.change((current) => removeActivity(current, id), { label: t("undo.removeActivity") });
  };
  const keyReason = (id: string, key: string): string | null => {
    const outcome = rekeyActivity(handle.content, id, key);
    if (outcome === "invalid") return t("activities.keyInvalid");
    return outcome === "taken" ? t("activities.keyTaken", { key }) : null;
  };
  const rekey = (change: typeof handle.change, id: string, key: string): boolean => {
    let refused = false;
    const outcome = change(
      (current) => {
        const applied = rekeyActivity(current, id, key);
        refused = applied === "invalid" || applied === "taken";
        return typeof applied === "string" ? current : applied;
      },
      { label: t("undo.rekeyActivity") },
    );
    return !refused && took(outcome);
  };
  return (
    <section aria-labelledby={heading} className="flex flex-col gap-3">
      <div className="flex flex-col gap-1">
        <h2 id={heading} tabIndex={-1} className="text-heading text-foreground outline-none">
          {t("activities.question")}
        </h2>
        <p className="text-ui max-w-prose text-text-secondary">{t("activities.intro")}</p>
      </div>
      {rows.length === 0 ? (
        <p className="text-ui text-text-secondary">{t("activities.empty")}</p>
      ) : (
        <ul className="flex flex-col divide-y divide-border">
          {rows.map((row) => {
            const activity = row.entry;
            const stops = activityUses(activity.id, members).reduce((sum, use) => sum + use.stops, 0);
            return (
              <KeptEntryItem key={row.key} row={row} canEdit={handle.canEdit} className="py-2" onGone={toHeading}>
                <div className="flex flex-wrap items-center gap-x-4 gap-y-1">
                  <CommitInput
                    id={`${heading}-activity-${activity.id}`}
                    value={activity.name}
                    label={t("activities.name", { name: activity.name })}
                    readOnly={readOnly}
                    className="w-64"
                    check={(text) => (text.trim() === "" ? t("create.nameMissing") : null)}
                    onCommit={(next) => took(row.change((current) => renameActivity(current, activity.id, next), { label: t("undo.renameActivity") }))}
                    draftKey={`${ACTIVITY}${activity.id}:name`}
                  />
                  <CommitInput
                    value={activity.key}
                    label={t("activities.key", { name: activity.name })}
                    readOnly={readOnly}
                    className="w-48 font-mono"
                    check={(text) => keyReason(activity.id, text.trim())}
                    onCommit={(next) => rekey(row.change, activity.id, next.trim())}
                    draftKey={`${ACTIVITY}${activity.id}:key`}
                  />
                  <span className="text-caption flex-1 text-text-secondary">{stops === 0 ? t("activities.unused") : t("activities.stops", { count: stops })}</span>
                  {readOnly ? null : (
                    <IconButton size="compact" variant="tertiary" label={t("activities.remove", { name: activity.name })} icon={<Trash2 />} onClick={() => (row.removed === null ? void remove(activity.id, activity.name) : letGo(row.removed))} />
                  )}
                </div>
              </KeptEntryItem>
            );
          })}
        </ul>
      )}
      {readOnly ? null : <p className="text-caption max-w-prose text-text-secondary">{t("activities.keyHint")}</p>}
      <AddRow
        draftKey="newActivity"
        readOnly={readOnly}
        label={t("activities.addLabel")}
        placeholder={t("activities.addPlaceholder")}
        button={t("activities.add")}
        missing={t("create.nameMissing")}
        onAdd={(name) => {
          const id = stableId();
          if (addActivity(handle.content, name, id) === null) return false;
          focusLater(`${heading}-activity-${id}`);
          return took(handle.change((current) => addActivity(current, name, id) ?? current, { label: t("undo.addActivity") }));
        }}
      />
    </section>
  );
}
