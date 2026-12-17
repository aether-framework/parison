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
 * The host of module editors in the shell's frame: the SDK's provider, the slot registry of the open project, the
 * toaster, the confirm dialog, and the hooks through which the shell's own screens follow the document stores.
 *
 * @packageDocumentation
 */

import { HostProvider, SlotsProvider, type DocumentStore, type DocumentStoreSnapshot } from "@parison/module-sdk/host";
import { ConfirmDialog } from "@parison/ui";
import { Toaster, toastStore } from "@parison/ui/shell";
import { useCallback, useEffect, useLayoutEffect, useSyncExternalStore, type ReactElement, type ReactNode } from "react";
import { useTranslation } from "react-i18next";
import { useInRouterContext, useMatch, useNavigate } from "react-router";

import { getModules, getProject, keys } from "@/api/parison";
import { FileTasksHost } from "@/files/FileTasksHost";
import { useWindowDropGuard } from "@/files/PaneDrop";
import { useStepShown } from "@/components/step/stepGate";
import type { ModuleInfo, Project, User } from "@/api/types";
import { peekResource, useResource } from "@/data/resource";
import { holdsUnsavedChanges } from "@/editor/tabs/unsavedWork";
import { moduleName } from "@/lib/moduleNames";
import { BackgroundHost } from "@/modules/bridge/BackgroundHost";
import { createProjectContributions, enabledModules, type ProjectContributions } from "@/modules/runtime/registry";
import { findDocument, moduleRuntime, runtimeGeneration, serverUpdated, subscribeRuntime } from "@/modules/runtime/runtime";
import { readDevSources, type DevSource } from "@/modules/runtime/sources";

/**
 * The properties of {@link ModuleHost}.
 */
export interface ModuleHostProps {
  /** The signed-in user. */
  readonly user: User;
  /** The frame, which mounts module views somewhere below. */
  readonly children?: ReactNode;
}

/**
 * Hosts module editors below it: the SDK's provider with the shell's bridge, the slot registry of the project in the
 * address, one toaster and one confirm dialog for the shell and every module.
 *
 * @remarks
 * Render it once around the signed-in frame. The bridge and the stores belong to the page, not to this component, so
 * they survive the frame unmounting while the user signs in again. When another user signs in, the runtime makes a
 * new bridge, and the frame below mounts afresh with it.
 *
 * @param props - the user and the frame
 * @returns the host
 */
export function ModuleHost({ user, children }: ModuleHostProps): ReactElement {
  useRuntimeVersion();
  useWindowDropGuard();
  // A step that covers the app covers the notices too; they wait for it, so none runs out unseen.
  const covered = useStepShown();
  const { bridge } = moduleRuntime();
  // The project comes from the address; outside a router, as in a component test, no project is open.
  const routed = useInRouterContext();
  // Set during render, before any view below reads it: the bridge holds no React state, and the value only changes
  // with a new sign-in.
  bridge.setUser({ username: user.username, displayName: user.displayName, administrator: user.administrator });
  return (
    <HostProvider key={runtimeGeneration()} bridge={bridge}>
      <SlotsProvider registry={shellContributions().slots}>
        {routed ? <ProjectContributionsHost /> : null}
        <BackgroundHost registry={shellContributions().slots} />
        {children}
        <ConfirmHost />
        {routed ? <FileTasksHost /> : null}
        <Toaster held={covered} />
      </SlotsProvider>
    </HostProvider>
  );
}

/** The contributions of the open project, made on first use. */
let contributions: ProjectContributions | null = null;

/**
 * Returns the shell's contribution registry, which outlives the frame like the module runtime.
 *
 * @returns the registry
 */
export function shellContributions(): ProjectContributions {
  contributions ??= createProjectContributions({
    load: (source) => moduleRuntime().loader.load(source),
    onFailure: (failure) =>
      console.error(`[module ${failure.module}] The contribution ${failure.key} to ${failure.slot} failed.`, failure.error),
  });
  return contributions;
}

/** The key under which the development overrides are read, shared with the frame's notices. */
const DEV_SOURCES_KEY = "@parison-dev/modules";

/** No development overrides. */
const NO_DEV_SOURCES: ReadonlyMap<string, DevSource> = new Map();

/**
 * Opens the contributions of the project in the address, and says so when a contribution is switched off.
 *
 * @remarks
 * When the address names a project, the entries of every module enabled in it start loading at once, without waiting
 * for a document to open, so slots everywhere in the frame see their contributions. Turning a module off in the
 * project updates the project, which removes its contributions at once. Leaving every project closes them.
 *
 * @returns nothing visible
 */
function ProjectContributionsHost(): null {
  const { t, i18n } = useTranslation();
  const navigate = useNavigate();
  const projectId = useMatch("/projects/:projectId/*")?.params.projectId;
  const project = useResource<Project>(projectId === undefined ? null : keys.project(projectId), () => getProject(projectId ?? ""));
  const installed = useResource(keys.modules, getModules);
  const dev = useResource(import.meta.env.DEV ? DEV_SOURCES_KEY : null, () => readDevSources((url) => window.fetch(url)));
  const development = dev.data ?? NO_DEV_SOURCES;
  useEffect(() => {
    const registry = shellContributions();
    if (projectId === undefined) {
      registry.close();
      return;
    }
    if (project.data === undefined || project.data.id !== projectId || installed.data === undefined) {
      return;
    }
    registry.open(projectId, enabledModules(project.data, installed.data, development));
  }, [projectId, project.data, installed.data, development]);
  useEffect(
    () =>
      shellContributions().subscribeSwitchedOff((failure) => {
        const snapshot = shellContributions().slots.snapshot();
        const name = moduleName(peekResource<ModuleInfo[]>(keys.modules).data, failure.module, i18n.language);
        const openProject = snapshot.projectId;
        toastStore.show({
          kind: "error",
          message: t("moduleView.contributionOff", { name }),
          ...(openProject === null
            ? {}
            : { action: { label: t("moduleView.contributionDetails"), run: () => void navigate(`/projects/${openProject}/modules`) } }),
        });
      }),
    [t, i18n, navigate],
  );
  return null;
}

/**
 * The single confirm dialog of the shell, showing the bridge's questions one at a time.
 *
 * @remarks
 * {@link ModuleHost} renders it.
 *
 * When the frame unmounts, as when the session ends, every question still shown or waiting is answered with `false`,
 * so nobody waits for a dialog that is gone.
 *
 * @returns the dialog
 */
export function ConfirmHost(): ReactElement {
  const { bridge } = moduleRuntime();
  const pending = useSyncExternalStore(bridge.subscribeConfirm, bridge.pendingConfirm);
  useEffect(() => () => bridge.cancelConfirms(), [bridge]);
  return <ConfirmDialog request={pending?.request ?? null} onResolve={(confirmed) => pending?.resolve(confirmed)} />;
}

/**
 * Follows the set of open documents and the update state, so a component re-renders when either changes.
 *
 * @returns a counter that changes with every change
 */
function useRuntimeVersion(): number {
  const subscribe = useCallback((listener: () => void) => subscribeRuntime(listener), []);
  return useSyncExternalStore(subscribe, runtimeVersion);
}

/** Counts the changes of the runtime, as the snapshot of {@link useRuntimeVersion}. */
let version = 0;
subscribeRuntime(() => {
  version += 1;
});

/**
 * Returns the current change count of the runtime.
 *
 * @returns the count
 */
function runtimeVersion(): number {
  return version;
}

/**
 * Tells whether Parison or a module was updated since the page loaded; a plain restart does not count.
 *
 * @returns `true` once the server's version or module fingerprint changed
 */
export function useServerUpdated(): boolean {
  useRuntimeVersion();
  return serverUpdated();
}

/**
 * Returns the open store of a document, following it as it opens and closes.
 *
 * @param documentId - the document, or `undefined`
 * @returns the store, or `null` while the document is not open
 */
export function useOpenStore(documentId: string | undefined): DocumentStore | null {
  useRuntimeVersion();
  return documentId === undefined ? null : findDocument(documentId);
}

/**
 * Follows a store's snapshot.
 *
 * @param store - the store, or `null`
 * @returns the snapshot, or `null` without a store
 */
export function useStoreSnapshot(store: DocumentStore | null): DocumentStoreSnapshot | null {
  const subscribe = useCallback((listener: () => void) => store?.subscribe(listener) ?? (() => undefined), [store]);
  const snapshot = useCallback(() => store?.getSnapshot() ?? null, [store]);
  return useSyncExternalStore(subscribe, snapshot);
}

/**
 * Returns the documents among the given ones whose stores hold anything that is not on the server: unsaved changes
 * of the content or of its parts, a save under way or failed, or conflicts waiting for a decision.
 *
 * @param documentIds - the documents to watch, such as the open tabs
 * @returns the ids with unsaved work
 */
export function useDirtyDocuments(documentIds: readonly string[]): ReadonlySet<string> {
  useRuntimeVersion();
  const stores = documentIds.map((id) => findDocument(id)).filter((store): store is DocumentStore => store !== null);
  const key = stores.map((store) => store.documentId).join("\n");
  const subscribe = useCallback(
    (listener: () => void) => {
      const stops = stores.map((store) => store.subscribe(listener));
      return () => stops.forEach((stop) => stop());
    },
    // The stores are found anew on every render; the key names the same set.
    // eslint-disable-next-line react-hooks/exhaustive-deps
    [key],
  );
  const dirty = useSyncExternalStore(subscribe, () =>
    stores.filter((store) => holdsUnsavedChanges(store.getSnapshot()) || store.getSnapshot().handle.conflicts.length > 0).map((store) => store.documentId).join("\n"));
  return new Set(dirty === "" ? [] : dirty.split("\n"));
}

/**
 * Runs a callback in a layout effect whenever it changes; for registering the shell's keyboard bindings.
 *
 * @param target - the element to listen on, or `null`
 * @param listener - the key listener
 */
export function useKeyBinding(target: HTMLElement | null, listener: (event: KeyboardEvent) => void): void {
  useLayoutEffect(() => {
    if (target === null) {
      return undefined;
    }
    target.addEventListener("keydown", listener);
    return () => target.removeEventListener("keydown", listener);
  }, [target, listener]);
}
