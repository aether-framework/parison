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
 * The hooks that tell a view what the user may do in the project: the role, and the access per module and scope.
 *
 * @packageDocumentation
 */

import { useCallback, useSyncExternalStore } from "react";

import type { Permissions } from "../contracts/context.ts";
import type { JsonPath } from "../contracts/document.ts";
import type { EffectiveAccessView, MayChangeTarget } from "../contracts/permissions.ts";
import { useBridgeValue, useHostBridge, useViewScope } from "../host/bridge-helpers.ts";
import { parseHistoryPath, historyPath } from "../history/paths.ts";
import { useScopeProject } from "../contributions/extensions.ts";

/**
 * Returns the signed-in user's permissions in the view's project; the component re-renders when they change.
 *
 * @remarks
 * The host refreshes the permissions when the window regains focus and after the server refused a request with 403,
 * so a lowered role shows without a reload. For editing, prefer the document handle's `canEdit`, which also accounts
 * for the save state.
 *
 * @returns the permissions
 * @throws Error if called outside a module view
 * @category Context
 */
export function usePermissions(): Permissions {
  const { scope, bridge } = useViewScope("usePermissions");
  const projectId = scope.context.project.id;
  const subscribe = useCallback(
    (listener: () => void) => bridge.subscribePermissions(projectId, listener),
    [bridge, projectId],
  );
  const read = useCallback(() => bridge.permissions(projectId), [bridge, projectId]);
  return useBridgeValue(subscribe, read, samePermissions);
}

/**
 * Tells whether two permissions are the same, field by field.
 *
 * @param left - one value
 * @param right - the other value
 * @returns `true` when the role, `canEdit` and `canComment` are equal
 */
function samePermissions(left: Permissions, right: Permissions): boolean {
  return left.role === right.role && left.canEdit === right.canEdit && left.canComment === right.canComment;
}

/**
 * Returns a function that reads the signed-in user's permissions in the view's project as they are at the moment it
 * is called, for code that runs outside rendering: an effect's cleanup, a timer, an event handler that outlived its
 * render.
 *
 * @remarks
 * A component that goes away because the permissions changed never renders with the new ones, so a value read during
 * its last render is stale in its cleanup. The function reads the host's current answer instead. It keeps its identity
 * for the life of the view.
 *
 * The answer is the project role's. Whether a document can be written now also depends on the document: it is
 * read-only while it waits for review, after its data version moved, when another tab owns it or the user signed out.
 * A change the document refuses is ignored by its `change`, so code that must not lose what the person typed checks
 * both: the permissions now, and the document handle's `canEdit` as of its last render.
 *
 * @example
 * ```ts
 * const permissionsNow = usePermissionsNow();
 * const document = useDocument(NOTE);
 * const latest = useRef(document);
 * useEffect(() => {
 *   latest.current = document;
 * });
 * useEffect(() => () => {
 *   if (!permissionsNow().canEdit || !latest.current.canEdit) {
 *     toast({ kind: "error", message: t("draftNotStored", { text: draft.current }) });
 *     return;
 *   }
 *   latest.current.change((note) => ({ ...note, title: draft.current }));
 * }, [permissionsNow]);
 * ```
 *
 * @returns the reading function
 * @throws Error if called outside a module view
 * @category Context
 */
export function usePermissionsNow(): () => Permissions {
  const { scope, bridge } = useViewScope("usePermissionsNow");
  const projectId = scope.context.project.id;
  return useCallback(() => bridge.permissions(projectId), [bridge, projectId]);
}

/** No module narrowed: the access of a role alone. */
const NO_MODULES: EffectiveAccessView["modules"] = Object.freeze({});

/**
 * Returns the signed-in user's effective access in the component's project: the role, narrowed per module and per
 * module scope; the component re-renders when it changes.
 *
 * @remarks
 * The host reads it again whenever it refreshes the permissions (the window regains focus, the server refused a
 * request with 403, or the live channel says the rules changed), so a narrowed rule shows without a reload. Where the
 * host does not know it, the answer is the role alone, with no module narrowed: it never forbids more than the server.
 * To ask about one place of the view's document, use {@link useMayChange}.
 *
 * @example
 * ```tsx
 * const access = useEffectiveAccess();
 * const languages = access.modules["parison.translation"]?.scopes["language"];
 * return languages === undefined ? null : <p>{t("onlyLanguages", { languages: languages.join(", ") })}</p>;
 * ```
 *
 * @returns the effective access
 * @throws Error if the component works in no project
 * @category Context
 */
export function useEffectiveAccess(): EffectiveAccessView {
  const bridge = useHostBridge("useEffectiveAccess");
  const projectId = useScopeProject("useEffectiveAccess");
  const subscribe = useCallback((listener: () => void) => bridge.subscribePermissions(projectId, listener), [bridge, projectId]);
  const read = useCallback(() => effectiveAccessOf(bridge.effectiveAccess?.(projectId) ?? null, bridge.permissions(projectId)), [bridge, projectId]);
  return useBridgeValue(subscribe, read, sameAccess);
}

/**
 * Returns the effective access, or the role's alone where the host does not know it.
 *
 * @param access - the host's answer, or `null`
 * @param permissions - the role's permissions
 * @returns the access
 */
function effectiveAccessOf(access: EffectiveAccessView | null, permissions: Permissions): EffectiveAccessView {
  return access ?? { role: permissions.role, modules: NO_MODULES };
}

/**
 * Tells whether two effective accesses say the same, by value.
 *
 * @param left - one value
 * @param right - the other value
 * @returns `true` when they are equal
 */
function sameAccess(left: EffectiveAccessView, right: EffectiveAccessView): boolean {
  return left === right || (left.role === right.role && JSON.stringify(left.modules) === JSON.stringify(right.modules));
}

/**
 * Tells whether an access lets a person change a place of a module's documents.
 *
 * @remarks
 * The rule the server applies, for a view that decides without the hook: the role must allow editing; a module rule
 * must not narrow the module to reading or nothing; and every value of a scope the change touches must be among the
 * values a scope rule allows, where one narrows that scope. A scope no rule narrows allows every value. Scopes narrow
 * changes only, never reads.
 *
 * @example
 * ```ts
 * mayChange(access, true, "parison.translation", { language: ["ja"] }); // false for a translator limited to German
 * ```
 *
 * @param access - the effective access
 * @param canEdit - whether the role allows editing at all, `usePermissions().canEdit`
 * @param moduleId - the module whose document it is
 * @param touched - the values per scope the change touches, or `null` when they are not known
 * @returns `true` when the server would accept the change
 * @category Context
 */
export function mayChange(
  access: EffectiveAccessView,
  canEdit: boolean,
  moduleId: string,
  touched: Readonly<Record<string, readonly string[]>> | null,
): boolean {
  if (!canEdit) {
    return false;
  }
  const module = access.modules[moduleId];
  if (module === undefined) {
    return true;
  }
  if (module.access !== "CHANGE") {
    return false;
  }
  for (const [scope, values] of Object.entries(touched ?? {})) {
    const allowed = module.scopes[scope];
    if (allowed !== undefined && values.some((value) => !allowed.includes(value))) {
      return false;
    }
  }
  return true;
}

/**
 * Tells whether the signed-in person may change one place of the view's document now; the component re-renders when
 * the answer changes.
 *
 * @remarks
 * It accounts for everything the server checks that the browser can know: the document handle's `canEdit` (role, save
 * state, another tab, a module rule that lets the person only read), the scope values the place touches by the
 * document type's `scopes` option, and the places the server already refused in this session, whose values are held
 * as refused conflicts. A view shows a place it answers `false` for read-only and offers no change there. A type
 * without `scopes` is answered by the module rule alone; the server's refusal then keeps the person's value, so
 * nothing is lost.
 *
 * A place is a path into the content (segments or a history path such as `/entries/{019a}/texts/ja/text`), or an
 * object or layer of a document stored in parts, which module scopes do not narrow.
 *
 * @example
 * ```tsx
 * function Cell(props: { readonly entry: string; readonly language: string }): ReactElement {
 *   const editable = useMayChange(["entries", { id: props.entry }, "texts", props.language, "text"]);
 *   return <TextCell readOnly={!editable} />;
 * }
 * ```
 *
 * @param target - the place
 * @returns `true` when the server would accept a change there
 * @throws Error if called outside a module view
 * @category Context
 */
export function useMayChange(target: MayChangeTarget | JsonPath): boolean {
  const { scope, bridge } = useViewScope("useMayChange");
  const projectId = scope.context.project.id;
  const store = scope.store;
  const access = useEffectiveAccess();
  const key = typeof target === "string" ? target : Array.isArray(target) ? historyKey(target as JsonPath) : JSON.stringify(target);
  const subscribe = useCallback((listener: () => void) => store.subscribe(listener), [store]);
  const read = useCallback((): boolean => {
    const snapshot = store.getSnapshot();
    if (!snapshot.handle.canEdit) {
      return false;
    }
    const module = snapshot.summary.module;
    if (typeof target === "object" && !Array.isArray(target)) {
      return mayChange(access, bridge.permissions(projectId).canEdit, module, null);
    }
    const path = pathOf(target as string | JsonPath);
    if (path === null) {
      return mayChange(access, bridge.permissions(projectId).canEdit, module, null);
    }
    // A place the server refused in this session stays refused until the rules change and the person keeps it again.
    if (snapshot.handle.conflicts.some((conflict) => conflict.refused === true && isWithin(path, conflict.path))) {
      return false;
    }
    return mayChange(access, bridge.permissions(projectId).canEdit, module, store.scopesAt?.(path) ?? null);
    // The key stands for the target, which callers usually build anew on every render.
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [store, access, bridge, projectId, key]);
  return useSyncExternalStore(subscribe, read, read);
}

/**
 * Writes a path as a key for comparing targets between renders.
 *
 * @param path - the path
 * @returns the key
 */
function historyKey(path: JsonPath): string {
  try {
    return historyPath(path);
  } catch {
    return JSON.stringify(path);
  }
}

/**
 * Reads a place as segments.
 *
 * @param target - segments or a history path
 * @returns the segments, or `null` for a history path that cannot be read
 */
function pathOf(target: string | JsonPath): JsonPath | null {
  if (typeof target !== "string") {
    return target;
  }
  try {
    return parseHistoryPath(target);
  } catch {
    return null;
  }
}

/**
 * Tells whether a place lies at or inside another, comparing element segments by their id.
 *
 * @param path - the place
 * @param outer - the place it may be in
 * @returns `true` when it does
 */
function isWithin(path: JsonPath, outer: JsonPath): boolean {
  if (path.length < outer.length) {
    return false;
  }
  return outer.every((segment, index) => {
    const other = path[index];
    if (typeof segment === "object" && typeof other === "object") {
      return segment.id === other.id && (segment.key ?? "id") === (other.key ?? "id");
    }
    return segment === other;
  });
}
