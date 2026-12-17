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
 * Reads what every scene of the project shares, for the editor, the preview and the stage.
 *
 * @packageDocumentation
 */

import { useDescribedContributions, useModuleDocuments } from "@parison/module-sdk";
import { useMemo } from "react";

import { offersFrom, pictureFor, playerIn, PROJECT_SETTINGS } from "./project.ts";
import type { EngineOffer, PictureFound, ProjectSettingsJson } from "./project.ts";

/** How far the settings document is read. */
export type SettingsRead =
  | { readonly status: "loading" }
  | { readonly status: "failed"; readonly retry: () => void }
  | { readonly status: "none" }
  | { readonly status: "ready"; readonly id: string; readonly settings: ProjectSettingsJson };

/** What every scene of the project shares, with what holds while nothing is chosen. */
export interface ProjectSettings {
  /** How far the document is read; while it is not ready, nothing counts as chosen. */
  readonly read: SettingsRead;
  /** The size scenes are framed with and where it comes from. */
  readonly picture: PictureFound;
  /** The character who stands in for the player, or `undefined` for a gray figure. */
  readonly player: string | undefined;
  /** The engines add-ons export to. */
  readonly offers: readonly EngineOffer[];
}

/** No settings: what scenes assume. */
const NOTHING: ProjectSettingsJson = {};

/**
 * Returns what every scene of the project shares, as last saved; it follows changes of other people.
 *
 * @returns the settings, never blocking: until they are read, the assumed size and no stand-in hold
 */
export function useProjectSettings(): ProjectSettings {
  const documents = useModuleDocuments(PROJECT_SETTINGS);
  const formats = useDescribedContributions("core.cutscene/formats@1");
  const offers = useMemo(() => (formats.status === "ready" ? offersFrom(formats.items) : []), [formats]);
  const first = documents.documents[0];
  const read: SettingsRead = useMemo(() => {
    if (first !== undefined) return { status: "ready", id: first.id, settings: first.content };
    if (documents.status === "loading") return { status: "loading" };
    return documents.failed.length > 0 ? { status: "failed", retry: documents.retry } : { status: "none" };
  }, [documents.failed.length, documents.retry, documents.status, first]);
  const settings = read.status === "ready" ? read.settings : NOTHING;
  return useMemo(() => ({ read, picture: pictureFor(settings, offers), player: playerIn(settings), offers }), [offers, read, settings]);
}
