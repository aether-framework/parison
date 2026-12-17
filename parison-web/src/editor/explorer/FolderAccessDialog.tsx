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
 * The dialog in which a project's owners and administrators set who sees and who changes a folder.
 *
 * @packageDocumentation
 */

import { Button, Checkbox, cn, Dialog, ErrorMessage, Loading } from "@parison/ui";
import { toastStore } from "@parison/ui/shell";
import { Lock, ShieldCheck } from "lucide-react";
import { useEffect, useId, useState, type ReactElement } from "react";
import { useTranslation } from "react-i18next";

import { folderKeys, getFolderAccess, setFolderAccess, type Folder, type FolderAccess, type FolderRestriction } from "@/api/folders";
import { getProjectTeams, type ProjectTeams } from "@/api/organizations";
import { getMembers } from "@/api/parison";
import { hasRole, type ProjectMember } from "@/api/types";
import { invalidate } from "@/data/resource";

/**
 * One side of a folder's access as the dialog edits it.
 */
interface Side {
  /** Whether only the chosen teams and people are admitted. */
  readonly restricted: boolean;
  /** The ids of the chosen teams. */
  readonly teams: readonly string[];
  /** The usernames of the chosen people. */
  readonly people: readonly string[];
}

/**
 * Reads one side of a folder's access into the form the dialog edits.
 *
 * @param restriction - the side as the server sent it
 * @returns the side
 */
function sideOf(restriction: FolderRestriction): Side {
  return { restricted: restriction.restricted, teams: restriction.teams.map((team) => team.id), people: restriction.people.map((person) => person.username) };
}

/**
 * Adds a value to a list or takes it out.
 *
 * @param list - the list
 * @param value - the value
 * @param present - whether it should be in the list
 * @returns the list after the change
 */
function toggled(list: readonly string[], value: string, present: boolean): readonly string[] {
  return present ? [...new Set([...list, value])] : list.filter((entry) => entry !== value);
}

/**
 * The properties of {@link FolderAccessDialog}.
 */
export interface FolderAccessDialogProps {
  /** The project. */
  readonly projectId: string;
  /** The folder. */
  readonly folder: Folder;
  /** Called when the dialog closes, saved or not. */
  readonly onClose: () => void;
}

/**
 * Lets a project's owner or administrator say who sees a folder and who changes it, with everything inside it.
 *
 * @remarks
 * Two questions, each answered by "everyone in the project" or "only the teams and people chosen here", with the
 * project's teams and its members below the second answer. Owners and administrators are not listed: they always see
 * and change everything, which the description says. A person a chosen team already admits shows ticked, through
 * which team, so whoever sets the rule sees who is in. Folders above that limit this one too are named, so the person
 * knows a rule here is not the whole story. Choosing who may change a folder they may not see does not admit them,
 * which a note under the second question says. Security is said plainly, in the secondary ink with a lock, never in a
 * state color. Saving is the dialog's one primary action; it is refused with a sentence while a restricted side names
 * nobody, and a toast says it was saved.
 *
 * @param props - the project, the folder, and what closing does
 * @returns the dialog
 */
export function FolderAccessDialog({ projectId, folder, onClose }: FolderAccessDialogProps): ReactElement {
  const { t } = useTranslation();
  const [access, setAccess] = useState<FolderAccess | null>(null);
  const [teams, setTeams] = useState<ProjectTeams | null>(null);
  const [members, setMembers] = useState<readonly ProjectMember[] | null>(null);
  const [view, setView] = useState<Side>({ restricted: false, teams: [], people: [] });
  const [change, setChange] = useState<Side>({ restricted: false, teams: [], people: [] });
  const [failure, setFailure] = useState<unknown>(null);
  const [saving, setSaving] = useState(false);
  const [tried, setTried] = useState(false);
  const id = useId();

  useEffect(() => {
    const controller = new AbortController();
    Promise.all([
      getFolderAccess(projectId, folder.id, controller.signal),
      getProjectTeams(projectId, controller.signal).catch(() => null),
      getMembers(projectId, controller.signal),
    ]).then(
      ([loaded, projectTeams, people]) => {
        setAccess(loaded);
        setView(sideOf(loaded.view));
        setChange(sideOf(loaded.change));
        setTeams(projectTeams);
        setMembers(people);
      },
      (reason: unknown) => {
        if (!controller.signal.aborted) {
          setFailure(reason);
        }
      },
    );
    return () => controller.abort();
  }, [projectId, folder.id]);

  const empty = (side: Side): boolean => side.restricted && side.teams.length === 0 && side.people.length === 0;
  const invalid = empty(view) || empty(change);

  const save = (): void => {
    setTried(true);
    if (access === null || invalid) {
      return;
    }
    setSaving(true);
    setFailure(null);
    setFolderAccess(projectId, folder.id, { view, change }, access.folder.version)
      .then(() => {
        invalidate(folderKeys.tree(projectId));
        invalidate(folderKeys.access(projectId, folder.id));
        toastStore.show({ kind: "success", message: t("folders.accessDialog.saved", { name: folder.name }) });
        onClose();
      })
      .catch((reason: unknown) => setFailure(reason))
      .finally(() => setSaving(false));
  };

  // Owners and administrators always see and change everything; naming them here would suggest otherwise.
  const people = (members ?? []).filter((member) => !hasRole(member.role, "ADMIN"));
  const teamList = teams?.teams.filter((team) => !hasRole(team.role, "ADMIN")) ?? [];

  const question = (key: "view" | "change", side: Side, set: (side: Side) => void): ReactElement => {
    const legend = `${id}-${key}`;
    const radio = (restricted: boolean, label: string): ReactElement => (
      <label
        className={cn(
          "flex min-h-9 cursor-pointer items-center gap-2.5 rounded-[8px] border px-3 py-1.5 text-ui has-[:focus-visible]:ring-2 has-[:focus-visible]:ring-ring",
          side.restricted === restricted ? "border-primary bg-glass-selected font-medium" : "border-border hover:bg-glass-hover",
        )}
      >
        <input type="radio" name={legend} className="sr-only" checked={side.restricted === restricted} onChange={() => set({ ...side, restricted })} />
        {restricted ? <Lock aria-hidden className="size-4 shrink-0 text-text-secondary" /> : null}
        <span>{label}</span>
      </label>
    );
    return (
      <fieldset className="flex flex-col gap-2" aria-describedby={key === "change" ? `${id}-view-first` : undefined}>
        <legend className="mb-1 text-heading">{t(`folders.accessDialog.${key}`)}</legend>
        <div className="grid gap-2 sm:grid-cols-2">
          {radio(false, key === "view" ? t("folders.accessDialog.everyone") : t("folders.accessDialog.everyoneChange"))}
          {radio(true, t("folders.accessDialog.only"))}
        </div>
        {side.restricted ? (
          <div className="flex flex-col gap-3 ps-1 pt-1">
            {teams?.organization === null || teams === null ? null : (
              <div className="flex flex-col gap-1.5">
                <span className="text-caption text-muted-foreground">{t("folders.accessDialog.teams")}</span>
                {teamList.length === 0 ? <span className="text-ui text-text-secondary">{t("folders.accessDialog.noTeams")}</span> : null}
                {teamList.map((team) => (
                  <label key={team.team.id} className="flex min-h-8 items-center gap-2.5 text-ui">
                    <Checkbox checked={side.teams.includes(team.team.id)} onCheckedChange={(checked) => set({ ...side, teams: toggled(side.teams, team.team.id, checked) })} />
                    <span className="truncate">{team.team.name}</span>
                  </label>
                ))}
              </div>
            )}
            <div className="flex flex-col gap-1.5">
              <span className="text-caption text-muted-foreground">{t("folders.accessDialog.people")}</span>
              {people.map((person) => {
                // A person a chosen team already admits is admitted whether or not they are ticked here.
                const through = teamList.filter((team) => side.teams.includes(team.team.id) && team.members.some((member) => member.username === person.username)).map((team) => team.team.name);
                return (
                  <label key={person.username} className="flex min-h-8 items-center gap-2.5 text-ui">
                    <Checkbox
                      checked={side.people.includes(person.username) || through.length > 0}
                      disabled={through.length > 0 && !side.people.includes(person.username)}
                      onCheckedChange={(checked) => set({ ...side, people: toggled(side.people, person.username, checked) })}
                    />
                    <span className="truncate">{person.displayName}</span>
                    {through.length === 0 ? null : <span className="truncate text-caption text-text-secondary">{t("folders.accessDialog.via", { teams: through.join(", ") })}</span>}
                  </label>
                );
              })}
            </div>
            {tried && empty(side) ? (
              <p role="alert" className="text-caption text-state-problem-text">
                {t("folders.accessDialog.nobody")}
              </p>
            ) : null}
          </div>
        ) : null}
        {key === "change" ? (
          <p id={`${id}-view-first`} className="text-caption text-text-secondary">
            {t("folders.accessDialog.viewFirst")}
          </p>
        ) : null}
      </fieldset>
    );
  };

  const inherited =
    access === null || access.inherited.length === 0
      ? null
      : access.inherited
          .map((above) =>
            t("folders.accessDialog.inheritedLine", {
              folder: above.name,
              what: [above.viewRestricted ? t("folders.accessDialog.inheritedView") : null, above.changeRestricted ? t("folders.accessDialog.inheritedChange") : null]
                .filter((part) => part !== null)
                .join(" · "),
            }),
          )
          .join("; ");

  return (
    <Dialog
      open
      size="md"
      onOpenChange={(open) => (open ? null : onClose())}
      title={t("folders.accessDialog.title", { name: folder.name })}
      description={t("folders.accessDialog.description")}
      onSubmit={save}
      footer={
        <>
          <Button type="button" variant="tertiary" onClick={onClose}>
            {t("common.cancel")}
          </Button>
          <Button type="submit" disabled={access === null || saving}>
            {t("folders.accessDialog.save")}
          </Button>
        </>
      }
    >
      <div className="flex flex-col gap-5">
        <p className="flex items-start gap-2 text-ui text-text-secondary">
          <ShieldCheck aria-hidden className="mt-0.5 size-4 shrink-0" />
          <span className="text-pretty">{t("folders.accessDialog.narrowing")}</span>
        </p>
        {inherited === null ? null : (
          <p className="flex items-start gap-2 text-ui text-text-secondary">
            <Lock aria-hidden className="mt-0.5 size-4 shrink-0" />
            <span className="text-pretty">{t("folders.accessDialog.inherited", { folders: inherited })}</span>
          </p>
        )}
        {access === null && failure === null ? <Loading /> : null}
        {access === null ? null : (
          <>
            {question("view", view, setView)}
            {question("change", change, setChange)}
          </>
        )}
        {failure === null ? null : <ErrorMessage error={failure} />}
      </div>
    </Dialog>
  );
}
