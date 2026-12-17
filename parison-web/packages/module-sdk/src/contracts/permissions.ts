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
 * The shapes of a person's or an agent's effective access in a project: per module and per module-defined scope, on
 * top of the project role.
 *
 * @packageDocumentation
 */

import type { ProjectRole } from "./context.ts";
import type { JsonPath } from "./document.ts";

/**
 * How far a person may work with one module's documents in a project.
 *
 * @remarks
 * - `NONE`: the module's documents are not shown at all.
 * - `READ`: they are shown, but not changed.
 * - `CHANGE`: they are shown and may be changed, within the scopes of {@link ModuleAccessView.scopes}.
 *
 * A module rule only narrows what the project role gives: it never widens it. Owners and admins of the project are
 * exempt from module rules.
 *
 * @category Context
 */
export type ModuleAccess = "NONE" | "READ" | "CHANGE";

/**
 * One kind of thing a person or an agent does to a document.
 *
 * @remarks
 * Deleting is an action of its own: an agent may add and change without being allowed to delete.
 *
 * @category Context
 */
export type AgentAction = "READ" | "ADD" | "CHANGE" | "DELETE" | "COMMENT";

/**
 * What a person may do with one module's documents.
 *
 * @category Context
 */
export interface ModuleAccessView {
  /** How far the person may work with the module's documents. */
  readonly access: ModuleAccess;
  /**
   * The values the person may change, by scope id, for each scope the module declares and a rule narrows; a scope
   * that is absent is not narrowed.
   *
   * @remarks
   * Scopes narrow only changes, never reads: a translator limited to the scope `language` with the value `ja` reads
   * every language and changes only Japanese.
   */
  readonly scopes: Readonly<Record<string, readonly string[]>>;
}

/**
 * The effective access of the signed-in person in a project: the role, narrowed per module and per scope.
 *
 * @remarks
 * The server computes it from every way the person reaches the project (directly, through a team, through the
 * organization): for each module the highest of those ways, each narrowed by its own rules, then folder rules on top.
 * Owners and admins of the project are exempt from module and scope rules. The server checks every write against the
 * same answer, so a view that offers only what this allows never has a change refused.
 *
 * @example
 * ```ts
 * function mayTranslate(access: EffectiveAccessView, language: string): boolean {
 *   const translation = access.modules["parison.translation"];
 *   if (translation === undefined || translation.access !== "CHANGE") {
 *     return false;
 *   }
 *   const languages = translation.scopes["language"];
 *   return languages === undefined || languages.includes(language);
 * }
 * ```
 *
 * @category Context
 */
export interface EffectiveAccessView {
  /** The person's role in the project, or `null` when they reach it through no way. */
  readonly role: ProjectRole | null;
  /** The access per module id; a module that is absent is reached with the role alone. */
  readonly modules: Readonly<Record<string, ModuleAccessView>>;
}

/**
 * The place a view asks about before offering a change: a document path in the content history's form, such as
 * `/entries/{019a}/texts/ja/text`, or an object or a layer of a document stored in parts. `useMayChange` also takes
 * the path as segments.
 *
 * @category Context
 */
export type MayChangeTarget =
  | string
  | {
      /** The part kind's name, such as an object kind or a grid kind. */
      readonly part: string;
      /** The layer. */
      readonly layer: string;
      /** The object's id; absent for the layer as a whole. */
      readonly id?: string;
    };

/**
 * The signature of the hook that returns the signed-in person's effective access in the view's project.
 *
 * @remarks
 * The hook arrives with the SDK's context hooks; until then a view reads the role-level answer of `usePermissions`.
 *
 * @returns the effective access, re-rendering the component when it changes
 * @category Context
 */
export type UseEffectiveAccess = () => EffectiveAccessView;

/**
 * The signature of the hook that tells whether the signed-in person may change one place of the view's document.
 *
 * @remarks
 * It accounts for the role, module rules, scope rules and folder rules, so a field it answers `false` for is shown
 * read-only. The hook arrives with the SDK's document hooks.
 *
 * @param target - the place
 * @returns `true` when the server would accept a change there
 * @category Context
 */
export type UseMayChange = (target: MayChangeTarget | JsonPath) => boolean;
