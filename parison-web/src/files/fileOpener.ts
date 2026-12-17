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
 * How a toast about a file opens it: the project editor registers its navigation while it is mounted.
 *
 * @packageDocumentation
 */

/** Opens a file of the project on screen, as the editor registered it; `null` while no project is open. */
let opener: ((projectId: string, fileId: string) => void) | null = null;

/**
 * Registers how a file is opened on screen.
 *
 * @param open - opens a file of a project by its id
 * @returns a function that unregisters it, if it is still the registered one
 */
export function registerFileOpener(open: (projectId: string, fileId: string) => void): () => void {
  opener = open;
  return () => {
    if (opener === open) {
      opener = null;
    }
  };
}

/**
 * Returns how to open a file of a project on screen, for a toast's action.
 *
 * @param projectId - the project
 * @param fileId - the file
 * @returns a function that opens the file, or `null` while no project editor is mounted
 */
export function fileOpening(projectId: string, fileId: string): (() => void) | null {
  const open = opener;
  return open === null ? null : () => open(projectId, fileId);
}
