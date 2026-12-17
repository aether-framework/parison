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
 * What the hint on a folder's lock may say, worked out without React: who sees and who changes the folder for the
 * project's owners and administrators, and only what concerns the person themselves for everyone else.
 *
 * @remarks
 * Only owners and administrators may read a folder's access rules. Everyone else learns nothing the folder tree did
 * not already tell them: that access is limited, which of the folders above them limit it too (they see those folders
 * and their locks), that they are among those who see it (they see it), and whether they may change it (the tree says
 * so per folder). The names of the teams and people a rule admits are never shown to them.
 *
 * @packageDocumentation
 */

import type { Folder, FolderAccess, FolderRestriction } from "../../api/folders.ts";

/**
 * What the hint tells someone who may not read the access rules.
 */
export interface OwnAccess {
  /** Whether the folder itself limits who sees it; the person is then among them, since they see it. */
  readonly viewLimited: boolean;
  /** Whether the folder itself limits who changes it. */
  readonly changeLimited: boolean;
  /**
   * Whether the person may change what is in the folder; `null` when nothing on the way limits changes and the hint
   * has nothing to say about changing.
   */
  readonly canChange: boolean | null;
  /** The folders above that limit seeing or changing too, nearest first, as the person sees them in the tree. */
  readonly above: readonly Folder[];
}

/**
 * Works out what the hint on a folder's lock tells someone who may not read the access rules, from the folder tree
 * the person sees.
 *
 * @example
 * ```ts
 * ownAccess(review, folders); // { viewLimited: true, changeLimited: false, canChange: null, above: [] }
 * ```
 *
 * @param folder - the folder whose lock it is
 * @param folders - the folders the person sees
 * @returns what may be said
 */
export function ownAccess(folder: Folder, folders: readonly Folder[]): OwnAccess {
  const byId = new Map(folders.map((entry) => [entry.id, entry]));
  const above: Folder[] = [];
  let current = folder.parent === null ? undefined : byId.get(folder.parent);
  while (current !== undefined && above.length < folders.length) {
    if (current.viewRestricted || current.changeRestricted) {
      above.push(current);
    }
    current = current.parent === null ? undefined : byId.get(current.parent);
  }
  const changeOnTheWay = folder.changeRestricted || above.some((entry) => entry.changeRestricted);
  return {
    viewLimited: folder.viewRestricted,
    changeLimited: folder.changeRestricted,
    canChange: changeOnTheWay || !folder.canChange ? folder.canChange : null,
    above,
  };
}

/**
 * One side of a folder's access as the hint lists it for owners and administrators.
 */
export interface AdmittedSide {
  /** Whether only the named teams and people, and owners and administrators, are admitted. */
  readonly restricted: boolean;
  /** The team names, in the order the server sent them. */
  readonly teams: readonly string[];
  /** The people's display names, in the order the server sent them. */
  readonly people: readonly string[];
}

/**
 * What the hint tells an owner or administrator: who sees and who changes the folder, and the same for each folder
 * above that limits it too.
 */
export interface FullAccess {
  /** Who sees the folder. */
  readonly view: AdmittedSide;
  /** Who changes what is in it. */
  readonly change: AdmittedSide;
  /** The folders above that limit it too, nearest first, each with its rules once they are read. */
  readonly above: readonly { readonly folder: Folder; readonly view: AdmittedSide | null; readonly change: AdmittedSide | null }[];
}

/**
 * Reads one side of a folder's access into the names the hint lists.
 *
 * @param restriction - the side as the server sent it
 * @returns the names
 */
export function admitted(restriction: FolderRestriction): AdmittedSide {
  return { restricted: restriction.restricted, teams: restriction.teams.map((team) => team.name), people: restriction.people.map((person) => person.displayName) };
}

/**
 * Works out what the hint tells an owner or administrator, from the folder's access and, as far as they are read, the
 * access of the folders above it.
 *
 * @param access - the folder's access
 * @param aboveAccess - the access of folders above, by folder id; a folder not read yet is listed without its rules
 * @returns what the hint lists
 */
export function fullAccess(access: FolderAccess, aboveAccess: ReadonlyMap<string, FolderAccess>): FullAccess {
  return {
    view: admitted(access.view),
    change: admitted(access.change),
    above: access.inherited.map((folder) => {
      const read = aboveAccess.get(folder.id);
      return { folder, view: read === undefined ? null : admitted(read.view), change: read === undefined ? null : admitted(read.change) };
    }),
  };
}
