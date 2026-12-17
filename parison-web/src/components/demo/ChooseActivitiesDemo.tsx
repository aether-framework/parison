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
 * The live demo of saying what you do: the real activity cards of the onboarding, on demo activities.
 *
 * @packageDocumentation
 */

import { useState, type ReactElement } from "react";
import { useTranslation } from "react-i18next";

import { ChoiceCard, ChoiceGroup } from "@/components/welcome";

/** The demo project's name, a name in every language. */
const PROJECT = "Lighthouse";

/** The demo activities: their keys in Parison's demo texts. */
const ACTIVITIES = ["writeLines", "translate", "review"] as const;

/**
 * Renders the real activity cards, none chosen at first.
 *
 * @returns the cards
 */
export function ChooseActivitiesDemo(): ReactElement {
  const { t } = useTranslation();
  const [chosen, setChosen] = useState<readonly string[]>([]);
  return (
    <div className="p-6">
      <h2 className="mb-5 text-title text-foreground">{t("onboarding.activitiesTitle", { project: PROJECT })}</h2>
      <ChoiceGroup>
        {ACTIVITIES.map((key) => (
          <ChoiceCard
            key={key}
            multiple
            checked={chosen.includes(key)}
            onChange={(on) => setChosen((current) => (on ? [...current.filter((other) => other !== key), key] : current.filter((other) => other !== key)))}
            label={t(`demo.${key}`)}
            description={t(`demo.${key}Hint`)}
          />
        ))}
      </ChoiceGroup>
    </div>
  );
}
