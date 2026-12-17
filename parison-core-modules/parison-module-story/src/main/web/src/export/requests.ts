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
 * The action of the module's server part that writes the story into a file.
 *
 * @packageDocumentation
 */

import { actionRef } from "@parison/module-sdk";

/** The files a story can be written into, in the order they are offered. */
export const STORY_FILES = ["pitch", "bible", "status"] as const;

/** A file of a story: what it is about for strangers, everything for the team, or where it stands. */
export type StoryFileKind = (typeof STORY_FILES)[number];

/** The languages the fixed words of a file come in. */
export const FILE_LANGUAGES = ["en", "de", "ja"] as const;

/** A language of the fixed words of a file. */
export type FileLanguage = (typeof FILE_LANGUAGES)[number];

/** How many days one request of {@link EXPORT_STORY} names at most. */
export const DAYS_LIMIT = 10_000;

/** The day a moment was last changed. */
export interface ChangedDay {
  /** The id of the moment's document. */
  readonly id: string;
  /** The day on the person's calendar, such as `2026-01-31`. */
  readonly day: string;
}

/** What {@link EXPORT_STORY} is asked for. */
export interface ExportRequest {
  /** The file. */
  readonly file: StoryFileKind;
  /** The language of everything nobody typed. */
  readonly language: FileLanguage;
  /** When each moment was last changed; only the overview shows it. */
  readonly changed: readonly ChangedDay[];
}

/** A written file. */
export interface WrittenFile {
  /** Its name, such as `pitch.md`. */
  readonly name: string;
  /** Its text, in Markdown. */
  readonly text: string;
  /** Whether nothing is missing in it; what is missing is said at its beginning. */
  readonly complete: boolean;
}

/** Writes the story into a file, from what the person may see. It changes nothing. */
export const EXPORT_STORY = actionRef<ExportRequest, WrittenFile>("core.story.story_export", 1);
