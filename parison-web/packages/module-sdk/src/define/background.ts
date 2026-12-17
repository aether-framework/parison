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
 * Background work: what a module does in a project whatever page the person is on, such as finishing a change of
 * another document, contributed to the shell's slot `shell/background@1`.
 *
 * @packageDocumentation
 */

import type { ViewComponent } from "../contracts/module.ts";

/**
 * What a module contributes to `shell/background@1`: a component that shows nothing and works while the person is in
 * the app.
 *
 * @remarks
 * A view works only while its tab is open. Work that has to be finished wherever the person goes next belongs here:
 * the shell mounts the component as soon as the project is open, on every page, and keeps it after the person left
 * the project until they close the app, sign out or the module is turned off in the project. It is mounted once for
 * each project the person opened. The component reads its project and the person's permissions with `usePlaceContext`
 * and opens the module's own documents with `useModuleDocument`.
 *
 * Every tab of the browser runs the component. Keep what is waiting where all tabs and the next page find it, and let
 * only the tab that may edit a document change it: `canEdit` is `false` in the others. Open a document only while
 * there is work for it, since the tab that has it open is the one that edits it.
 *
 * Return `null`, or components that do. Tell the person with `useToast` about what they have to know, never about
 * work that went well.
 *
 * @example
 * ```ts
 * // acme.npc: src/index.ts
 * contribute("shell/background@1", "relation-writes", {
 *   load: async () => (await import("./RelationWrites.tsx")).RelationWrites,
 * });
 * ```
 *
 * @category Define
 */
export interface BackgroundContribution {
  /**
   * Loads the component.
   *
   * @returns the component, which takes no properties and shows nothing
   */
  readonly load: () => Promise<ViewComponent>;
}

// The index, not the contracts file: a module that publishes slot types augments "@parison/module-sdk", and both
// augmentations must name the same module for TypeScript to merge them.
declare module "../index.ts" {
  interface SlotTypes {
    /** The shell's background: what a module does in a project whatever page the person is on. */
    "shell/background@1": BackgroundContribution;
  }
}
