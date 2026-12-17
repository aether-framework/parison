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
 * What the server reports in typed form, said in the reader's language: the places a refusal beyond the limits on
 * exported paths lists, and what an import changed or left out.
 *
 * @packageDocumentation
 */

import { OctagonX } from "lucide-react";
import type { TFunction } from "i18next";
import type { ReactElement } from "react";
import { useTranslation } from "react-i18next";

import type { PathLimitPlace, PathLimitRefusal, PathProblemKind } from "@/api/folders";
import type { ImportNote } from "@/api/types";

/**
 * Says how far a place breaks its limit, such as "13 folders deep; at most 12".
 *
 * @param t - the translation function
 * @param problem - the limit broken, the measured value and the limit
 * @returns the words
 */
export function pathMeasure(t: TFunction, problem: { readonly kind: PathProblemKind; readonly value: number; readonly limit: number }): string {
  return t(problem.kind === "too-deep" ? "problems.path.tooDeep" : "problems.path.tooLong", { value: problem.value, limit: problem.limit });
}

/**
 * A refusal beyond the limits on exported paths: what is wrong, each place with how far it breaks its limit, and,
 * where given, what to do.
 *
 * @example
 * ```tsx
 * const refusal = pathLimitRefusal(failure);
 * return refusal === null ? <ErrorMessage error={failure} /> : <PathLimitProblem refusal={refusal} advice={t("problems.path.exportAdvice")} />;
 * ```
 *
 * @param props - the places and how many more there are, and the advice, if any
 * @returns the message, as an alert
 */
export function PathLimitProblem({ refusal, advice }: { readonly refusal: PathLimitRefusal; readonly advice?: string }): ReactElement {
  const { t } = useTranslation();
  return (
    <div role="alert" className="flex gap-2 text-sm leading-6">
      <OctagonX aria-hidden className="mt-1 size-4 shrink-0 text-state-problem-text" />
      <div className="flex min-w-0 flex-col gap-1.5">
        <p className="font-semibold text-state-problem-text">{t("problems.path.title")}</p>
        <p className="text-pretty text-text-secondary">{t("problems.path.intro")}</p>
        <PathPlaces places={refusal.places} more={refusal.more} />
        {advice === undefined ? null : <p className="text-pretty text-text-secondary">{advice}</p>}
      </div>
    </div>
  );
}

/**
 * The places beyond the limits, each its exported path and how far it breaks its limit, and how many more there are.
 *
 * @param props - the places and how many the list leaves out
 * @returns the list
 */
export function PathPlaces({ places, more }: { readonly places: readonly PathLimitPlace[]; readonly more: number }): ReactElement {
  const { t } = useTranslation();
  return (
    <ul className="flex flex-col gap-1">
      {places.map((place) => (
        <li key={`${place.path}\u0000${place.kind}`} className="flex min-w-0 flex-col">
          <span className="font-mono text-caption break-all text-foreground">{place.path}</span>
          <span className="text-caption text-text-secondary">{pathMeasure(t, place)}</span>
        </li>
      ))}
      {more > 0 ? <li className="text-caption text-text-secondary">{t("problems.path.more", { count: more })}</li> : null}
    </ul>
  );
}

/**
 * Says an import note in the reader's language.
 *
 * @example
 * ```ts
 * importNoteText(t, { kind: "numbered", path: "", entry: "document", name: "ui", renamed: "ui (2)", … }, "en");
 * // "Two documents were named “ui” at the top of the project; the one that came later is now called “ui (2)”."
 * ```
 *
 * @param t - the translation function
 * @param note - the note
 * @param language - the interface language, for lists of names
 * @returns the sentence; the server's English text for a kind this version does not know
 */
export function importNoteText(t: TFunction, note: ImportNote, language: string): string {
  switch (note.kind) {
    case "numbered": {
      const place = note.path === "" ? t("problems.notes.top") : t("problems.notes.inFolder", { path: note.path });
      const entry = note.entry ?? "document";
      return t(`problems.notes.numbered.${entry}`, { name: note.name ?? "", renamed: note.renamed ?? "", place });
    }
    case "restriction-dropped":
      return t("problems.notes.restrictionDropped", { folder: note.path });
    case "pin-dropped":
      return t("problems.notes.pinDropped", { name: note.name ?? "" });
    case "paths-unresolved":
    case "references-left": {
      const paths = note.paths ?? [];
      const count = note.count ?? paths.length;
      const listed = new Intl.ListFormat(language, { style: "long", type: "unit" }).format(paths);
      return t(note.kind === "references-left" ? "problems.notes.referencesLeft" : "problems.notes.pathsUnresolved", {
        name: note.name ?? "",
        count,
        paths: count > paths.length ? `${listed} …` : new Intl.ListFormat(language, { style: "long", type: "conjunction" }).format(paths),
      });
    }
    case "access-left-out": {
      const who = [
        ...note.teams.map((name) => t("problems.notes.team", { name })),
        ...note.people.map((name) => t("problems.notes.person", { name })),
      ];
      return t("problems.notes.accessLeftOut", {
        folder: note.path,
        count: who.length,
        who: new Intl.ListFormat(language, { style: "long", type: "conjunction" }).format(who),
      });
    }
    default:
      return (note as { readonly text: string }).text;
  }
}

/**
 * What an import changed or left out, one sentence each, in the reader's language.
 *
 * @param props - the notes
 * @returns the list, or nothing without notes
 */
export function ImportNotes({ notes }: { readonly notes: readonly ImportNote[] }): ReactElement | null {
  const { t, i18n } = useTranslation();
  if (notes.length === 0) {
    return null;
  }
  return (
    <ul className="flex list-disc flex-col gap-2 ps-5 text-sm leading-6 text-pretty">
      {notes.map((note, index) => (
        // Two notes can say the same, as when one name clashed twice in a folder; the order is the server's.
        <li key={`${index}:${note.kind}:${note.path}`}>{importNoteText(t, note, i18n.language)}</li>
      ))}
    </ul>
  );
}
