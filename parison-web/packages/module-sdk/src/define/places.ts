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
 * Places: pages a module adds to a project that are not documents, such as a cast overview or the settings of a shared
 * tile palette, contributed to the shell's slot `shell/places@1`.
 *
 * @packageDocumentation
 */

import { createContext, createElement, useContext, type ReactElement, type ReactNode } from "react";

import type { Permissions, ProjectRole } from "../contracts/context.ts";
import type { ViewComponent } from "../contracts/module.ts";

/**
 * A place's icon: the name of an icon the shell knows (a Lucide name in kebab case, such as `users`), or a component
 * from the module's bundle that draws one.
 *
 * @remarks
 * A component is rendered in the module's CSS scope at the size of the shell's icons; draw with `currentColor` so it
 * takes the shell's color. A name the shell does not know shows the module's own icon instead.
 *
 * @category Define
 */
export type IconRef = string | (() => ReactElement);

/**
 * What a module contributes to `shell/places@1`: one page of the project.
 *
 * @remarks
 * The shell lists the place, renders its header (icon, title and purpose) and mounts the component below it, at
 * `/projects/:projectId/places/:module/:place`, where `:place` is the contribution's id. The component renders inside
 * the module's CSS scope and its own error boundary, like a document view, and reads the project and the person's
 * permissions with {@link usePlaceContext}. It has no document: it works with the module's own documents and
 * preferences.
 *
 * `minimumRole` only hides the place from people below it; the server still checks every request the place makes.
 *
 * @example
 * ```ts
 * // acme.npc: src/index.ts
 * contribute("shell/places@1", "cast", {
 *   title: "places.cast",
 *   purpose: "places.castPurpose",
 *   icon: "users",
 *   section: "project",
 *   load: async () => (await import("./Cast.tsx")).Cast,
 * });
 *
 * // acme.tilemap: palettes only for those who manage the project
 * contribute("shell/places@1", "palettes", {
 *   title: "places.palettes",
 *   section: "settings",
 *   minimumRole: "ADMIN",
 *   load: async () => (await import("./Palettes.tsx")).Palettes,
 * });
 * ```
 *
 * @category Define
 */
export interface PlaceContribution {
  /** A key in the module's messages: the place's name in the project's places and its page title. */
  readonly title: string;
  /**
   * A key in the module's messages: one line under the title that says what the place is for.
   *
   * @defaultValue no line
   */
  readonly purpose?: string;
  /**
   * The place's icon.
   *
   * @defaultValue the module's own icon
   */
  readonly icon?: IconRef;
  /** Where the place is listed: among the project's places, or with the project's settings. */
  readonly section: "project" | "settings";
  /**
   * The lowest role that sees the place.
   *
   * @defaultValue `"VIEWER"`, so every member sees it
   */
  readonly minimumRole?: ProjectRole;
  /**
   * Loads the place's component.
   *
   * @returns the component, which takes no properties
   */
  readonly load: () => Promise<ViewComponent>;
}

// The index, not the contracts file: a module that publishes slot types augments "@parison/module-sdk", and both
// augmentations must name the same module for TypeScript to merge them.
declare module "../index.ts" {
  interface SlotTypes {
    /** The shell's places: pages a module adds to a project. */
    "shell/places@1": PlaceContribution;
  }
}

/**
 * What a place, or a module's background work, knows about where it is.
 *
 * @category Define
 */
export interface PlaceContextValue {
  /** The project the place is shown for, or the background work belongs to. */
  readonly project: {
    /** The project id. */
    readonly id: string;
    /** The name users see. */
    readonly name: string;
  };
  /** What the signed-in person may do in the project, as last known. */
  readonly permissions: Permissions;
}

/**
 * The place being rendered, or `null` outside one.
 */
const PlaceContext = createContext<PlaceContextValue | null>(null);
PlaceContext.displayName = "ParisonPlace";

/**
 * Returns the project a place is shown for and what the person may do in it; the component re-renders when either
 * changes. Background work a module adds to `shell/background@1` reads its project the same way.
 *
 * @example
 * ```tsx
 * export function Cast(): ReactElement {
 *   const { project, permissions } = usePlaceContext();
 *   return <CastList projectId={project.id} editable={permissions.canEdit} />;
 * }
 * ```
 *
 * @returns the project and the permissions
 * @throws Error if called outside a place and outside background work
 * @category Define
 */
export function usePlaceContext(): PlaceContextValue {
  const value = useContext(PlaceContext);
  if (value === null) {
    throw new Error(
      "usePlaceContext only works inside a place: call it in the component a shell/places@1 or shell/background@1 contribution loads, or in a component rendered below it.",
    );
  }
  return value;
}

/**
 * Returns the id of the project of the surrounding place, or `null` outside a place.
 *
 * @remarks
 * Internal to the SDK: the hooks that read a module's own documents find their project here when they run in a
 * place.
 *
 * @returns the project id, or `null`
 */
export function usePlaceProjectId(): string | null {
  return useContext(PlaceContext)?.project.id ?? null;
}

/**
 * The properties of {@link PlaceScope}.
 */
export interface PlaceScopeProps {
  /** What the place below may know. */
  readonly value: PlaceContextValue;
  /** The place. */
  readonly children?: ReactNode;
}

/**
 * Provides {@link usePlaceContext} to a place; the shell renders it around every contributed place and every background work.
 *
 * @param props - the project and permissions, and the place
 * @returns the scope
 */
export function PlaceScope(props: PlaceScopeProps): ReactElement {
  return createElement(PlaceContext.Provider, { value: props.value }, props.children);
}
