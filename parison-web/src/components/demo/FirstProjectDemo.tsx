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
 * The live demo of a new project: the real cards of what the game holds, on demo modules.
 *
 * @packageDocumentation
 */

import { useMemo, useState, type ReactElement } from "react";
import { useTranslation } from "react-i18next";

import type { ModuleInfo } from "@/api/types";
import { ModuleCards } from "@/onboarding/FirstProject";

/** The demo project's name, a name in every language. */
const PROJECT = "Lighthouse";

/** The demo modules: their ids, which name no installed module, and their keys in Parison's demo texts. */
const MODULES = [
  { id: "demo.dialogue", key: "dialogue" },
  { id: "demo.maps", key: "maps" },
  { id: "demo.texts", key: "texts" },
] as const;

/**
 * Describes a demo module as the server describes an installed one, without a picture, so nothing is fetched.
 *
 * @param id - the demo module's id
 * @param name - its name in the person's language
 * @param hint - what it holds
 * @param language - the person's language
 * @returns the module
 */
function demoModule(id: string, name: string, hint: string, language: string): ModuleInfo {
  return {
    file: `${id}.jar`,
    state: "ACTIVE",
    id,
    version: "1.0.0",
    displayName: name,
    displayNames: { [language]: name },
    problems: [],
    icon: null,
    description: { text: hint, translations: {} },
    documents: [],
    warnings: [],
    ui: null,
    sha256: null,
    installedAt: null,
  };
}

/**
 * Renders the real module cards of a new project, none chosen at first.
 *
 * @returns the cards under the step's question
 */
export function FirstProjectDemo(): ReactElement {
  const { t, i18n } = useTranslation();
  const language = i18n.language;
  const modules = useMemo(() => MODULES.map((module) => demoModule(module.id, t(`demo.${module.key}`), t(`demo.${module.key}Hint`), language)), [t, language]);
  const [chosen, setChosen] = useState<readonly string[]>([]);
  return (
    <div className="p-6">
      <h2 className="mb-5 text-title text-foreground">{t("firstProject.modulesTitle", { project: PROJECT })}</h2>
      <ModuleCards modules={modules} installed={modules} chosen={chosen} onChange={setChosen} />
    </div>
  );
}
