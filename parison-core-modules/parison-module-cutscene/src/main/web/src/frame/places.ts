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
 * The places of the scene editor and what each is given.
 *
 * @remarks
 * Each place is one component in a folder of its own. The frame decides where it stands and how large it is; the place
 * fills it. Every place gets {@link PlaceProps}: the scene, the one way to change it and where the person is. A place
 * never changes the document by itself and never keeps a selection of its own.
 *
 * | Place | Folder | Component |
 * | --- | --- | --- |
 * | the steps | `list/` | `ListPlace` |
 * | one step | `details/` | `DetailsPlace` |
 * | when it starts, what is different afterward | `start/` | `StartPlace` |
 * | the strip | `time/` | `TimePlace` |
 * | the picture | `preview/stage/` | `StagePlace` |
 * | the sounds | `preview/sound/` | `SoundPlace` |
 * | about the scene | `settings/` | `SettingsPlace` |
 * | the field for a text | `texts/` | `LineText` |
 *
 * @packageDocumentation
 */

import type { ReactNode } from "react";

import type { SceneStepJson, StepKindJson } from "../api.ts";
import type { SceneClip } from "../edit/copy.ts";
import type { Refusal, SceneEdit, Spot } from "../edit/edit.ts";
import type { Colleague } from "../here/colleagues.ts";
import type { Here } from "../here/here.ts";
import type { PreviewClock } from "../preview/clock/previewClock.ts";
import type { SceneContent } from "../scene/document.ts";
import type { Outline } from "../scene/outline.ts";
import type { SpeakerName } from "../scene/useSpeakers.ts";
import type { SceneTexts } from "../texts/sceneTexts.ts";
import type { Timeline } from "../timeline/timeline.ts";
import type { FrameSize } from "./size.ts";

/** What every place is given. */
export interface PlaceProps {
  /** The id of the scene's document. */
  readonly id: string;
  /** The scene's name. */
  readonly name: string;
  /** The scene as it is now, the person's unsaved edits included. */
  readonly scene: SceneContent;
  /** Its steps in reading order, worked out once for all places. */
  readonly outline: Outline;
  /** Whether the person may change it; when not, a place shows everything and offers no edit. */
  readonly canEdit: boolean;
  /**
   * Does an edit: one change, one entry of the undo history, and marks what it made. A refusal is told to the person.
   *
   * @param edit - the edit
   * @returns why it was not done, or `null` when it was
   */
  readonly edit: (edit: SceneEdit) => Refusal | null;
  /**
   * Deletes steps with what lies in them. The person is asked first when a colleague is at one of them.
   *
   * @param ids - the steps
   * @param name - `cut` when they went to the clipboard
   */
  readonly remove: (ids: readonly string[], name?: "remove" | "cut") => void;
  /**
   * Pastes copied steps and their words.
   *
   * @param clip - the steps
   * @param spot - where
   * @returns why it was not done, or `null` when it was
   */
  readonly paste: (clip: SceneClip, spot: Spot) => Refusal | null;
  /** Takes back the last change of the scene. The shell leaves undo to a focused field, so an empty one calls this. */
  readonly undo: () => void;
  /** Brings back what was undone. */
  readonly redo: () => void;
  /** Where the person is; read it with `useHere`. */
  readonly here: Here;
  /** The colleagues who have the scene open. */
  readonly colleagues: readonly Colleague[];
  /** When everything happens, or `null` until the server worked it out. */
  readonly timeline: Timeline | null;
  /**
   * The preview's clock: what plays, and the picture at the playhead. The stage and the sound read it with `usePicture`
   * and `useClock`; the play bar moves it, and the list starts it at a step.
   */
  readonly clock: PreviewClock;
  /** The words of the scene. */
  readonly texts: SceneTexts;
  /** The kinds of steps by type. */
  readonly kinds: ReadonlyMap<string, StepKindJson>;
  /** Says in words what a step does. */
  readonly say: (step: SceneStepJson) => string;
  /** Names somebody by the id in the cast, or the narrator for `undefined`. */
  readonly nameOf: (member: unknown) => SpeakerName;
  /** How much room the editor has. */
  readonly size: FrameSize;
}

/** What the list is given. */
export interface ListPlaceProps extends PlaceProps {
  /** The details of the marked step, to show right below its row; `null` while they stand somewhere else or are closed. */
  readonly details: ReactNode;
  /** Opens the details of the marked step. */
  readonly openDetails: () => void;
  /** The steps whose ways are hidden. The person's own, kept for the scene. */
  readonly folded: readonly string[];
  /** Changes which are hidden. */
  readonly setFolded: (folded: readonly string[]) => void;
}

/** What the details are given. */
export interface DetailsPlaceProps extends PlaceProps {
  /** The step, the last one marked. */
  readonly step: SceneStepJson;
  /** Closes them; the mark stays. */
  readonly close: () => void;
}

/** What the two rows around the steps are given. */
export interface StartPlaceProps extends PlaceProps {
  /** Which one: what starts the scene, or what is different after it. */
  readonly part: "start" | "afterward";
  /** Opens the details of the marked step. */
  readonly openDetails: () => void;
}

/** What the strip is given. */
export interface TimePlaceProps extends PlaceProps {
  /** Whether it is unfolded; folded it is one line. */
  readonly open: boolean;
  /** Folds or unfolds it. */
  readonly setOpen: (open: boolean) => void;
  /** How many pixels a second takes. The person's own, kept for the scene. */
  readonly zoom: number;
  /** Changes the zoom. */
  readonly setZoom: (zoom: number) => void;
}

/** What the panel about the scene is given. */
export interface SettingsPlaceProps extends PlaceProps {
  /** Closes it. */
  readonly close: () => void;
  /** Opens the details of the marked step, for the steps an export names. */
  readonly openDetails: () => void;
  /** Saves the person's edits, so that an export reads them. */
  readonly save: () => Promise<unknown>;
}

/** What the field for the words of a line or an answer is given. It stands in the list as well as in the details. */
export interface LineTextProps {
  /** The name of the text, from `textOf` or `answerTextOf`. */
  readonly name: string;
  /** The words of the scene. */
  readonly texts: SceneTexts;
  /** What a screen reader calls the field. */
  readonly label: string;
  /** What stands in the empty field. */
  readonly placeholder?: string;
  /** Whether the words can be changed; when not, they are only shown. */
  readonly canEdit: boolean;
  /** Whether the field takes the keyboard as soon as it is there. */
  readonly autoFocus?: boolean;
  /** Called for Enter; the field hands the words over when it goes. Shift+Enter is a new line. Absent where Enter is a new line. */
  readonly onEnter?: () => void;
  /** Called for Escape; what was typed is kept and handed over as well. */
  readonly onEscape?: () => void;
}
