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
 * The block next to a translation that says whether the text fits Glazz2D's dialog box in the language being
 * written, and in which other languages it does not.
 *
 * @packageDocumentation
 */

import { useLanguage, useProblems } from "@parison/module-sdk";
import type { ReactElement } from "react";

import { messages } from "../messages.ts";
import "../module.css";
import { fitProblemsFor, languageName } from "./boxFit.ts";
import { FitNotes } from "./FitNotes.tsx";
import type { EntryContextLike } from "./slot.ts";

/**
 * Shows the dialog box check's findings on the string in focus. A string without an owning document, such as a
 * translator's own string, has no findings, and the block shows nothing; it never guesses the text from the key.
 *
 * @param props - the block's properties from the Translation module
 * @returns the block, or nothing when the text fits or nothing is known
 */
export function BoxFitBlock({ entry, language }: EntryContextLike): ReactElement | null {
  const t = messages.useT();
  const uiLanguage = useLanguage();
  const owner = entry.owner ?? null;
  const listing = useProblems(owner === null ? null : owner.document);
  if (owner === null || listing.status !== "ready") {
    return null;
  }
  const found = fitProblemsFor(listing.problems, owner.slot, language);
  const here = found.filter((problem) => problem.language === language);
  const others = found.filter((problem) => problem.language !== language && problem.kind === "overflow");
  if (here.length === 0 && others.length === 0) {
    return null;
  }
  const list = new Intl.ListFormat([uiLanguage], { type: "conjunction" }).format(
    others.map((problem) =>
      problem.kind === "overflow"
        ? t("boxFit.other", { language: languageName(problem.language, uiLanguage), needed: problem.needed, holds: problem.holds })
        : "",
    ),
  );
  return (
    <div className="flex flex-col gap-1.5">
      <FitNotes problems={here} nameText={false} checking={listing.checking} />
      {others.length === 0 ? null : <p className="text-caption text-text-secondary text-pretty">{t("boxFit.others", { list })}</p>}
      {here.length === 0 && listing.checking ? <p className="text-caption text-text-secondary">{t("boxFit.checking")}</p> : null}
    </div>
  );
}
