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
 * The types of the character sections other modules contribute for their aspects. The file holds types only, so the
 * module's API package can carry them.
 *
 * @packageDocumentation
 */

import type { ListedProblem } from "@parison/module-sdk";
import type { ComponentType } from "react";

/**
 * What a module's section is given.
 *
 * @remarks
 * The section is shown only while the stored data is in the data version the module declares for the aspect now
 * (`version` in its description on `core.npc/aspects@1`, 1 when it declares none). Data in an older version waits for
 * the server's fixes to bring it forward, data in a newer one comes from a newer release of the module; the editor
 * shows either as kept, without the section, so a section always reads its own shape. Every write is stored under
 * that version: never a stored version older than the shape the section writes, which the server's fixes would read
 * as the old shape and break.
 *
 * `D` is the shape of the data in that version. The editor does not check it: a section that cannot trust the stored
 * data reads it as `unknown` and checks it itself.
 *
 * A section that keeps typed text which is no value yet passes it to `useDraft` at the key `aspect:<payload type>`,
 * such as `aspect:acme.quests:giver`. The editor lets text waiting there go when the person resets or removes the
 * aspect, and asks about it when someone else removed it; at any other key it would count as unsaved with nowhere left
 * to correct it. When someone else took the archetype's values meanwhile, the section stays with `inherited` set: it
 * still shows the typed text then and lets the person discard it.
 *
 * ```ts
 * interface Giver { readonly quest: string }
 *
 * export function QuestGiverSection(props: AspectSectionProps<Giver>): ReactElement {
 *   return (
 *     <input
 *       value={props.aspect.data.quest}
 *       readOnly={!props.canEdit}
 *       onChange={(event) => void props.changeData((current) => ({ ...current, quest: event.target.value }), "Quest")}
 *     />
 *   );
 * }
 * ```
 *
 * @typeParam D - the shape of the aspect's data in the module's version
 */
export interface AspectSectionProps<D = unknown> {
  /** The character or archetype the section shows. */
  readonly character: {
    /** The document's id. */
    readonly id: string;
    /** The name shown for it. */
    readonly name: string;
    /** Whether it is an archetype. */
    readonly archetype: boolean;
  };
  /** The module's data on the character: its own, or the one it inherits. */
  readonly aspect: {
    /** The data version it is stored in; always the version the module declares now. */
    readonly version: number;
    /** The data. */
    readonly data: D;
  };
  /**
   * Set when the data is inherited: the name of the archetype it comes from. Inherited data is shown, not changed;
   * the editor offers "Customize" beside the section, after which `canEdit` turns on.
   */
  readonly inherited: { readonly from: string } | null;
  /** Whether the section may change the data. */
  readonly canEdit: boolean;
  /**
   * The problems the checks found at the character's aspects: a check places a problem about
   * an aspect at `/aspects`, since a path does not enter the aspects. They are every module's problems there, so a
   * section shows the ones whose codes it knows. Empty while the host lists no problems.
   */
  readonly problems: readonly ListedProblem[];
  /**
   * Replaces the data whole and stores it under the module's version; one step of the person's undo. Refused when the
   * stored data has meanwhile become a newer version than the module knows.
   *
   * @param data - the new data, in the module's shape
   * @param label - the undo step's label, already translated
   * @returns whether the change was applied
   */
  setData(data: D, label: string): Promise<boolean>;
  /**
   * Changes the data from its stored form at the moment of the change, so an edit never undoes what someone else
   * stored meanwhile; one step of the person's undo. Refused when the stored data is meanwhile in another version
   * than the module's, since the update would read the wrong shape.
   *
   * @param update - answers the new data from the current data
   * @param label - the undo step's label, already translated
   * @returns whether the change was applied
   */
  changeData(update: (current: D) => D, label: string): Promise<boolean>;
}

/**
 * A section a module adds to the character editor for the data it keeps on characters. It is shown in place of the
 * generic form the editor builds from the aspect's field schema.
 *
 * @remarks
 * The data's payload type is the one the module describes on `core.npc/aspects@1`. The section is shown to everyone
 * who opens the character, viewers included; `canEdit` says whether it may change anything. A section that throws is
 * replaced by a note; the data stays as it is. While the module is switched off, its section is not shown and its data
 * is kept unchanged.
 * ```ts
 * contribute("core.npc/sections@1", "quests", {
 *   payload: "acme.quests:giver",
 *   load: async () => (await import("./QuestGiverSection.tsx")).QuestGiverSection,
 * });
 * ```
 */
export interface AspectSectionContribution {
  /** The payload type of the aspect the section shows, `<module id>:<name>`. */
  readonly payload: string;
  /**
   * Loads the section's component; called once, the component is kept. A section may declare the shape of its data,
   * as in `AspectSectionProps<Giver>`.
   *
   * @returns the component
   */
  readonly load: () => Promise<ComponentType<AspectSectionProps<never>>>;
}

declare module "@parison/module-sdk" {
  interface SlotTypes {
    /** Sections modules add to the character editor for the data they keep on characters. */
    "core.npc/sections@1": AspectSectionContribution;
  }
}
