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
 * Keeps a file of the story written while the person looks at it.
 *
 * @packageDocumentation
 */

import { useAction, useProjectWork } from "@parison/module-sdk";
import { useCallback, useEffect, useMemo, useRef, useState } from "react";

import { changedDays, stateOf } from "./days.ts";
import { EXPORT_STORY } from "./requests.ts";
import type { FileLanguage, StoryFileKind, WrittenFile } from "./requests.ts";

/** How long the story has to stay as it is before a file that is shown is written again, in milliseconds. */
export const SETTLE_MS = 1000;

/** A file as it was written last. */
interface Answer {
  /** The file and the language it was asked for. */
  readonly choice: string;
  /** The file. */
  readonly file: WrittenFile;
}

/** What {@link useStoryFile} returns. */
export interface StoryFileState {
  /** The file as it was written last, or `null` before the first time. */
  readonly file: WrittenFile | null;
  /** Whether it is being written. */
  readonly writing: boolean;
  /** Why it could not be written the last time, or `null`. */
  readonly error: Error | null;
  /**
   * Writes the file from the story as it is now.
   *
   * @returns the file, which is also the one shown from now on unless it was asked for again meanwhile, or `null` if
   *   it could not be written
   */
  readonly write: () => Promise<WrittenFile | null>;
}

/**
 * Writes a file of the story, and writes it again after the story changed.
 *
 * @param kind - the file
 * @param language - the language of its fixed words
 * @returns the file and how it is doing
 */
export function useStoryFile(kind: StoryFileKind, language: FileLanguage): StoryFileState {
  const work = useProjectWork();
  const { run, pending } = useAction(EXPORT_STORY);
  const choice = `${kind} ${language}`;
  const [answer, setAnswer] = useState<Answer | null>(null);
  const [failure, setFailure] = useState<{ readonly choice: string; readonly error: Error } | null>(null);
  const latest = useRef(0);
  const documents = useRef(work.documents);
  useEffect(() => {
    documents.current = work.documents;
  });
  const write = useCallback(async (): Promise<WrittenFile | null> => {
    latest.current += 1;
    const ticket = latest.current;
    try {
      const file = await run({ file: kind, language, changed: kind === "status" ? changedDays(documents.current) : [] });
      // Only the newest request is shown: an older answer may come later and tells of an older story. Who asked for
      // the older one still gets it, so that a change or another choice never swallows a download.
      if (ticket === latest.current) {
        setAnswer({ choice: `${kind} ${language}`, file });
        setFailure(null);
      }
      return file;
    } catch (thrown: unknown) {
      if (ticket === latest.current) setFailure({ choice: `${kind} ${language}`, error: thrown instanceof Error ? thrown : new Error(String(thrown)) });
      return null;
    }
  }, [run, kind, language]);
  const { refresh } = work;
  // What others changed is known only after the project was read again.
  useEffect(() => refresh(), [refresh]);
  const ready = work.status !== "loading";
  const state = useMemo(() => stateOf(work.documents), [work.documents]);
  const written = useRef<string | null>(null);
  useEffect(() => {
    if (!ready) return undefined;
    const waits = written.current === choice ? SETTLE_MS : 0;
    written.current = choice;
    const timer = setTimeout(() => void write(), waits);
    return () => clearTimeout(timer);
  }, [ready, state, choice, write]);
  return {
    file: answer?.choice === choice ? answer.file : null,
    writing: pending,
    error: failure?.choice === choice ? failure.error : null,
    write,
  };
}
