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
 * The lock on a folder whose access is limited, with a hint that says who has access, as far as the person may know.
 *
 * @packageDocumentation
 */

import { Tooltip } from "@parison/ui";
import { Lock } from "lucide-react";
import { useRef, type ReactElement } from "react";
import type { TFunction } from "i18next";
import { useTranslation } from "react-i18next";

import { folderKeys, getFolderAccess, type Folder } from "@/api/folders";
import { useResource } from "@/data/resource";
import { admitted, ownAccess, type AdmittedSide } from "@/editor/explorer/folderAccessTip";

/**
 * The properties of {@link FolderLock}.
 */
export interface FolderLockProps {
  /** The project. */
  readonly projectId: string;
  /** The folder whose access is limited. */
  readonly folder: Folder;
  /** The folders the person sees, for the folders above that limit it too. */
  readonly folders: readonly Folder[];
  /** Whether the person is an owner or administrator of the project, who may read who has access. */
  readonly exempt: boolean;
  /** Whether the hint shows. */
  readonly open: boolean;
  /** Called when the hint asks to open or close: hover, a tap on the lock, Escape, the pointer leaving. */
  readonly onOpenChange: (open: boolean) => void;
}

/**
 * The lock on a folder whose access is limited, and its hint: who may see the folder and who may change it.
 *
 * @remarks
 * The hint opens when the pointer rests on the lock, when the person taps it (touch screens have no hover), and when
 * the folder's row takes the keyboard focus; the explorer decides the last one and passes `open`. It stays while the
 * pointer moves onto it, closes on Escape without moving the focus, and stays until the pointer or the focus leaves
 * (WCAG 2.2, 1.4.13).
 *
 * An owner or administrator reads the folder's teams and people for each side and, for each folder above that limits
 * it too, that folder's, named as coming from above. Everyone else may not read the rules, so their hint says only
 * what the tree already tells them: access is limited, they are among those who see it, whether they may change it,
 * and which folders above limit it too. It never names a team or person to them.
 *
 * The lock is a pointer target of 24 px inside the row, not a control of its own: a tree row cannot hold a control
 * that assistive technology reaches, so the row's description says the same in words.
 *
 * @param props - the folder, the tree, whether the person may read the rules, and the hint's state
 * @returns the lock with its hint
 */
export function FolderLock({ projectId, folder, folders, exempt, open, onOpenChange }: FolderLockProps): ReactElement {
  const { t } = useTranslation();
  /** Whether the hint showed when the press on the lock began, so a second tap closes it. */
  const wasOpen = useRef(false);
  return (
    <Tooltip
      // Below the lock the hint can slide sideways into a narrow screen; beside it there is no room on a phone.
      side="bottom"
      delayDuration={300}
      open={open}
      onOpenChange={onOpenChange}
      className="max-w-72"
      content={exempt ? <FullAccessHint projectId={projectId} folder={folder} /> : <OwnAccessHint folder={folder} folders={folders} />}
    >
      <span
        aria-hidden
        data-access-lock=""
        onPointerDown={() => {
          wasOpen.current = open;
        }}
        onClick={(event) => {
          // A tap opens the hint instead of the folder; the hint's own handler would close it on a click.
          event.preventDefault();
          event.stopPropagation();
          onOpenChange(!wasOpen.current);
          wasOpen.current = false;
        }}
        title={undefined}
        className="-my-0.5 inline-flex size-6 shrink-0 cursor-help items-center justify-center rounded-[6px] text-muted-foreground hover:bg-glass-hover hover:text-foreground"
      >
        <Lock className="size-3.5" />
        <span className="sr-only">{t("folders.tip.heading")}</span>
      </span>
    </Tooltip>
  );
}

/**
 * Names who one side of a folder's access admits: everyone, or the teams and people named, owners and administrators
 * always.
 *
 * @param side - the side
 * @param everyone - the words for an open side
 * @param t - translates
 * @param language - the interface language, for the list
 * @returns the words
 */
function whoOf(side: AdmittedSide, everyone: string, t: TFunction, language: string): string {
  if (!side.restricted) {
    return everyone;
  }
  const names = [...side.teams.map((name) => t("folders.tip.team", { name })), ...side.people];
  return names.length === 0 ? t("folders.tip.onlyAdmins") : new Intl.ListFormat(language, { style: "long", type: "conjunction" }).format(names);
}

/**
 * The hint for an owner or administrator: the folder's teams and people for seeing and changing, and the folders above
 * that limit it too, each with its own.
 *
 * @param props - the project and the folder
 * @returns the hint's content
 */
function FullAccessHint({ projectId, folder }: { readonly projectId: string; readonly folder: Folder }): ReactElement {
  const { t } = useTranslation();
  const access = useResource(folderKeys.access(projectId, folder.id), () => getFolderAccess(projectId, folder.id));
  return (
    <div className="flex flex-col gap-2 py-0.5" data-access-hint="">
      <HintHeading />
      {access.status === "error" ? <p>{t("folders.tip.failed")}</p> : null}
      {access.data === undefined ? (
        access.status === "error" ? null : <p className="text-muted-foreground">{t("folders.tip.loading")}</p>
      ) : (
        <>
          <Sides view={admitted(access.data.view)} change={admitted(access.data.change)} />
          {access.data.inherited.length === 0 ? null : (
            <div className="flex flex-col gap-1.5 border-t border-border pt-2">
              <p className="font-medium">{t("folders.tip.aboveHeading")}</p>
              {access.data.inherited.map((above) => (
                <AboveRules key={above.id} projectId={projectId} folder={above} />
              ))}
            </div>
          )}
          <p className="text-muted-foreground">{t("folders.tip.alwaysAdmins")}</p>
        </>
      )}
    </div>
  );
}

/**
 * One folder above whose rules limit the folder too, for an owner or administrator.
 *
 * @param props - the project and the folder above
 * @returns its name and rules
 */
function AboveRules({ projectId, folder }: { readonly projectId: string; readonly folder: Folder }): ReactElement {
  const { t } = useTranslation();
  const access = useResource(folderKeys.access(projectId, folder.id), () => getFolderAccess(projectId, folder.id));
  return (
    <div className="flex flex-col gap-1">
      <p>{t("folders.tip.aboveFolder", { folder: folder.name })}</p>
      {access.data === undefined ? null : <Sides view={admitted(access.data.view)} change={admitted(access.data.change)} onlyLimited />}
    </div>
  );
}

/**
 * Who sees and who changes, as two labeled lines.
 *
 * @param props - the two sides, and whether to leave out an open side
 * @returns the lines
 */
function Sides({ view, change, onlyLimited = false }: { readonly view: AdmittedSide; readonly change: AdmittedSide; readonly onlyLimited?: boolean }): ReactElement {
  const { t, i18n } = useTranslation();
  const line = (label: string, side: AdmittedSide, everyone: string): ReactElement | null =>
    onlyLimited && !side.restricted ? null : (
      <div className="flex flex-col">
        <dt className="text-muted-foreground">{label}</dt>
        <dd>{whoOf(side, everyone, t, i18n.language)}</dd>
      </div>
    );
  return (
    <dl className="flex flex-col gap-1">
      {line(t("folders.tip.seeWho"), view, t("folders.accessDialog.everyone"))}
      {line(t("folders.tip.changeWho"), change, t("folders.accessDialog.everyoneChange"))}
    </dl>
  );
}

/**
 * The hint for someone who may not read the rules: that access is limited, that they are among those who see it,
 * whether they may change it, and the folders above that limit it too.
 *
 * @param props - the folder and the tree
 * @returns the hint's content
 */
function OwnAccessHint({ folder, folders }: { readonly folder: Folder; readonly folders: readonly Folder[] }): ReactElement {
  return (
    <div className="flex flex-col gap-1.5 py-0.5" data-access-hint="">
      <HintHeading />
      {ownAccessLines(folder, folders, useTranslation().t).map((line) => (
        <p key={line}>{line}</p>
      ))}
    </div>
  );
}

/**
 * The sentences the hint says to someone who may not read the rules, also the row's description for assistive
 * technology.
 *
 * @param folder - the folder
 * @param folders - the folders the person sees
 * @param t - translates
 * @returns the sentences, after the heading
 */
export function ownAccessLines(folder: Folder, folders: readonly Folder[], t: TFunction): string[] {
  const own = ownAccess(folder, folders);
  return [
    own.viewLimited ? t("folders.tip.youSee") : "",
    own.canChange === true && own.changeLimited ? t("folders.tip.youChange") : "",
    own.canChange === false ? t("folders.tip.youRead") : "",
    own.canChange === null ? t("folders.tip.youChangeToo") : "",
    ...own.above.map((above) => t("folders.tip.aboveOwn", { folder: above.name })),
  ].filter((line) => line !== "");
}

/**
 * The hint's heading: a lock and "Access is limited".
 *
 * @returns the heading
 */
function HintHeading(): ReactElement {
  const { t } = useTranslation();
  return (
    <p className="flex items-center gap-1.5 font-medium">
      <Lock aria-hidden className="size-3.5 shrink-0" />
      {t("folders.tip.heading")}
    </p>
  );
}
