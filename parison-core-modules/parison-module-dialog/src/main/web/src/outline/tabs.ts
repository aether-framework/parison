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
 * The ways of looking at a conversation beside its outline, such as playing it.
 *
 * @packageDocumentation
 */

import { Play, Workflow } from "lucide-react";
import type { LucideIcon } from "lucide-react";
import type { ComponentType } from "react";

import { GraphTab } from "../graph/GraphTab.tsx";
import { PlayView } from "../play/PlayView.tsx";
import { PLAY_STRINGS } from "../play/strings.ts";
import type { DialogPlace } from "./tools.ts";

/** One way of looking at a conversation. */
export interface DialogTab {
  /** The id it is remembered by. */
  readonly id: string;
  /** Its picture. */
  readonly icon: LucideIcon;
  /** Its name by language, always with `en`. */
  readonly title: Readonly<Record<string, string>>;
  /** What it shows. */
  readonly View: ComponentType<DialogPlace>;
}

/** The ways of looking at a conversation, after the outline; while there are none, no tabs are shown. */
export const DIALOG_TABS: readonly DialogTab[] = [
  { id: "graph", icon: Workflow, title: { en: "Graph", de: "Graph", ja: "グラフ" }, View: GraphTab },
  { id: "play", icon: Play, title: { en: PLAY_STRINGS.en.play.tab, de: PLAY_STRINGS.de.play.tab, ja: PLAY_STRINGS.ja.play.tab }, View: PlayView },
];
