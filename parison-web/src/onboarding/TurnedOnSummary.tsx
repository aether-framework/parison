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
 * The line a project's onboarding opens with after a turn-on brought it there: which modules went on and which
 * documents they created.
 *
 * @packageDocumentation
 */

import { Check } from "lucide-react";
import type { ReactElement } from "react";
import { useTranslation } from "react-i18next";

import type { ModuleInfo } from "@/api/types";
import type { TurnedOn } from "@/lib/turnedOn";
import { documentTitle } from "@/lib/moduleNames";
import { moduleName } from "@/routes/project/places/parts";

/** The properties of {@link TurnedOnSummary}. */
export interface TurnedOnSummaryProps {
  /** What turning modules on did, in the order they were turned on; never empty. */
  readonly turnedOn: readonly TurnedOn[];
  /** Every installed module, for the names of those that went on. */
  readonly installed: readonly ModuleInfo[];
}

/**
 * Tells what turning modules on did, above the onboarding's question.
 *
 * @remarks
 * Turning on the first module of a new project opens its onboarding, so the person never sees the Modules page's own
 * notice. The documents are named but not linked: a document opens only after the onboarding, and the Modules page,
 * where the person lands when it is done, links to every one of them.
 *
 * @param props - the results and the installed modules
 * @returns the summary
 */
export function TurnedOnSummary({ turnedOn, installed }: TurnedOnSummaryProps): ReactElement {
  const { t, i18n } = useTranslation();
  const language = i18n.language;
  const list = (names: readonly string[]): string => new Intl.ListFormat(language, { type: "conjunction" }).format(names);
  const nameOf = (module: string): string => {
    const found = installed.find((candidate) => candidate.id === module);
    return found === undefined ? module : moduleName(found, language);
  };
  return (
    <div role="status" className="flex flex-col gap-2 rounded-[8px] bg-foreground/[0.05] px-3 py-2.5 text-sm leading-6 text-pretty">
      {turnedOn.map(({ result }) => {
        const name = nameOf(result.module);
        const along = result.modules.filter((step) => step.module !== result.module).map((step) => nameOf(step.module));
        return (
          <p key={result.module} className="flex items-start gap-2">
            <Check aria-hidden className="mt-1 size-4 shrink-0 text-muted-foreground" />
            <span>
              {along.length > 0 ? t("onboarding.turnedOnWith", { name, modules: list(along) }) : t("onboarding.turnedOn", { name })}
              {result.documents.length > 0 ? (
                <>
                  {" "}
                  <span className="text-muted-foreground">{t("onboarding.turnedOnCreated", { documents: list(result.documents.map((document) => documentTitle(document, installed, language))) })}</span>
                </>
              ) : null}
            </span>
          </p>
        );
      })}
    </div>
  );
}
