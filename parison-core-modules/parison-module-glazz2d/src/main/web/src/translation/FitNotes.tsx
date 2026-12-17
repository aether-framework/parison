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
 * Says in the person's language what the dialog box check found on a text.
 *
 * @packageDocumentation
 */

import { useLanguage } from "@parison/module-sdk";
import { MessageSquareWarning } from "lucide-react";
import type { ReactElement } from "react";

import { messages } from "../messages.ts";
import { languageName } from "./boxFit.ts";
import type { FitProblem } from "./boxFit.ts";

/** The properties of {@link FitNotes}. */
export interface FitNotesProps {
  /** The problems, the one to read first first. */
  readonly problems: readonly FitProblem[];
  /** Whether each sentence names the text it is about; off where only one text is shown. */
  readonly nameText: boolean;
  /** Whether the check has not seen the latest change yet. */
  readonly checking: boolean;
}

/**
 * Lists the dialog box problems of one or more texts, one sentence each, with an icon and the words "too long" or
 * "no glyph" so the state never rests on color.
 *
 * @param props - the notes' properties
 * @returns the list, or nothing when there are no problems
 */
export function FitNotes({ problems, nameText, checking }: FitNotesProps): ReactElement | null {
  const t = messages.useT();
  const language = useLanguage();
  if (problems.length === 0) {
    return null;
  }
  const sentence = (problem: FitProblem): string => {
    // Only texts this module has a word for are named; any other is described without naming it.
    const known = problem.text === "name" || problem.text === "description" ? problem.text : null;
    const values = {
      language: languageName(problem.language, language),
      text: known === null ? "" : t(`boxFit.text.${known}`),
    };
    const here = !nameText || known === null;
    if (problem.kind === "overflow") {
      return t(here ? "boxFit.tooLongHere" : "boxFit.tooLong", { ...values, needed: problem.needed, holds: problem.holds });
    }
    return t(here ? "boxFit.noGlyphHere" : "boxFit.noGlyph", { ...values, glyphs: problem.glyphs });
  };
  return (
    <div className="flex flex-col gap-1">
      <ul className="flex flex-col gap-1">
        {problems.map((problem, index) => (
          <li key={index} className="flex items-start gap-1.5 text-ui text-foreground">
            <MessageSquareWarning aria-hidden className="mt-0.5 size-4 shrink-0 text-warning" />
            <span className="text-pretty break-words">{sentence(problem)}</span>
          </li>
        ))}
      </ul>
      {checking ? <p className="text-caption text-text-secondary">{t("boxFit.checking")}</p> : null}
    </div>
  );
}
