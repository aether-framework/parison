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
 * The frame's persistent notices about modules: the server was updated, or modules are served in development mode.
 * Also where each module's UI is loaded from, and the remount of rebuilt development UIs.
 *
 * @packageDocumentation
 */

import { FlaskConical, RefreshCw } from "lucide-react";
import { useEffect, useRef, type ReactElement } from "react";
import { useTranslation } from "react-i18next";

import { getModules, keys } from "@/api/parison";
import type { ModuleInfo } from "@/api/types";
import { invalidate, useResource } from "@/data/resource";
import { useDirtyDocuments, useServerUpdated } from "@/modules/bridge/host";
import type { ModuleSource } from "@/modules/runtime/loader";
import { NoticeStrip, StripButton } from "@/modules/bridge/parts";
import { openDocumentIds, reloadForUpdate, serverUpdate } from "@/modules/runtime/runtime";
import { parseDevEvent, readDevSources, sourceOf, stampOf, type DevSource } from "@/modules/runtime/sources";

/** The resource key of the development overrides of the shell's development server. */
const DEV_SOURCES_KEY = "@parison-dev/modules";

/** The development event stream of the server. */
const DEV_EVENTS_URL = "/dev/modules/events";

/** How long the frame waits before it opens the event stream again after the server refused or dropped it. */
const DEV_EVENTS_RETRY_MS = [2_000, 5_000, 15_000, 30_000] as const;

/** No documents to watch for unsaved changes, while there is no update to tell about. */
const NO_DOCUMENTS: readonly string[] = [];

/** No overrides, outside the shell's development server. */
const NO_DEV_SOURCES: ReadonlyMap<string, DevSource> = new Map();

/**
 * Reads the development overrides, in the shell's development server only.
 *
 * @returns the overrides by module id
 */
function useDevSources(): ReadonlyMap<string, DevSource> {
  const sources = useResource(import.meta.env.DEV ? DEV_SOURCES_KEY : null, () => readDevSources((url) => window.fetch(url)));
  return sources.data ?? NO_DEV_SOURCES;
}

/**
 * Returns where a module's UI is loaded from.
 *
 * @param moduleId - the module id
 * @returns the source, `null` when the module has no UI, or `undefined` while the modules are loading
 */
export function useModuleSource(moduleId: string): { source: ModuleSource | null | undefined; info: ModuleInfo | undefined } {
  const modules = useResource(keys.modules, getModules);
  const dev = useDevSources();
  if (modules.data === undefined) {
    return { source: modules.status === "loading" ? undefined : null, info: undefined };
  }
  const info = modules.data.find((module) => module.id === moduleId);
  return { source: info === undefined ? null : sourceOf(info, dev.get(moduleId)), info };
}

/**
 * The persistent notices of the frame: the update notice and the development banner.
 *
 * @remarks
 * The update notice appears only when Parison or a module was really updated, never after a plain restart of the
 * same version with the same modules. It is an attention strip, not a blocker: it names the new version when Parison
 * itself changed, offers a reload as a secondary action, and says the unsaved changes are kept only when there are
 * any in an open document.
 *
 * While any module's UI is served from a local folder, every user sees the banner, and the frame listens to the
 * server's development events: a rebuilt UI has a new stamp in its URLs, so the module list is read again and the
 * module's views mount afresh from the new files.
 *
 * One stream stays open while the banner shows, whatever the module list does meanwhile. The browser reconnects a
 * stream the server ended, as it does after 30 minutes; one the server refused, after logout or beyond its limit of
 * streams, is opened again after a growing pause. Every reconnect reads the module list again, for the rebuilds the
 * frame missed meanwhile.
 *
 * @returns the notices, or nothing
 */
export function FrameNotices(): ReactElement | null {
  const { t, i18n } = useTranslation();
  // Subscribes to the runtime, so the notice appears when the watcher sees an update.
  const update = useServerUpdated() ? serverUpdate() : null;
  const unsaved = useDirtyDocuments(update === null ? NO_DOCUMENTS : openDocumentIds());
  const modules = useResource(keys.modules, getModules);
  const dev = useDevSources();
  const developed = (modules.data ?? []).filter((module) => module.ui?.development === true || (module.id !== null && dev.has(module.id)));
  const fromFolders = (modules.data ?? []).some((module) => module.ui?.development === true);

  const latest = useRef(modules.data);
  useEffect(() => {
    latest.current = modules.data;
  }, [modules.data]);

  useEffect(() => {
    if (!fromFolders || typeof EventSource !== "function") {
      return undefined;
    }
    let events: EventSource | null = null;
    let retry: ReturnType<typeof setTimeout> | null = null;
    let failures = 0;
    let opened = false;
    const open = (): void => {
      retry = null;
      const stream = new EventSource(DEV_EVENTS_URL);
      events = stream;
      stream.addEventListener("open", () => {
        failures = 0;
        if (opened) {
          invalidate(keys.modules);
        }
        opened = true;
      });
      stream.addEventListener("message", (event: MessageEvent) => {
        const change = parseDevEvent(event.data);
        if (change === null) {
          return;
        }
        const current = (latest.current ?? []).find((module) => module.id === change.id);
        if (current?.ui !== null && current?.ui !== undefined && stampOf(change.id, current.ui.entry) !== change.stamp) {
          invalidate(keys.modules);
        }
      });
      stream.addEventListener("error", () => {
        if (stream.readyState !== EventSource.CLOSED) {
          return;
        }
        stream.close();
        const delay = DEV_EVENTS_RETRY_MS[Math.min(failures, DEV_EVENTS_RETRY_MS.length - 1)];
        failures += 1;
        retry = setTimeout(open, delay);
      });
    };
    open();
    return () => {
      if (retry !== null) {
        clearTimeout(retry);
      }
      events?.close();
    };
  }, [fromFolders]);

  const names = new Intl.ListFormat(i18n.language, { type: "conjunction" }).format(
    developed.map((module) => module.displayName ?? module.id ?? module.file),
  );
  return (
    <>
      {update === null ? null : (
        <NoticeStrip
          icon={RefreshCw}
          tone="attention"
          live
          actions={<StripButton onClick={reloadForUpdate}>{t("moduleView.reload")}</StripButton>}
        >
          {update.versionChanged ? t("moduleView.updatedVersion", { version: update.version }) : t("moduleView.updatedModules")}
          {unsaved.size > 0 ? <> {t("moduleView.updatedKept")}</> : null}
        </NoticeStrip>
      )}
      {developed.length > 0 ? (
        <NoticeStrip icon={FlaskConical}>{t("moduleView.development", { count: developed.length, names })}</NoticeStrip>
      ) : null}
    </>
  );
}
