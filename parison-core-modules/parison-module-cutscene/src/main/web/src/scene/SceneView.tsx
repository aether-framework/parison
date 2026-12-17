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
 * The view of a scene.
 *
 * @packageDocumentation
 */

import { useDescribedContributions, useDocument, useLanguage } from "@parison/module-sdk";
import { useCallback, useMemo } from "react";
import type { ReactElement } from "react";

import type { SceneStepJson, StepKindJson } from "../api.ts";
import { SceneFrame } from "../frame/SceneFrame.tsx";
import { messages } from "../messages.ts";
import { CORE_KINDS } from "./coreKinds.ts";
import { SCENE_DOCUMENT } from "./document.ts";
import { sentenceOf } from "./sentence.ts";
import { useSpeakers } from "./useSpeakers.ts";
import "../module.css";

/**
 * Shows a scene, to change it or only to read it.
 *
 * @returns the view
 */
export function SceneView(): ReactElement {
  const t = messages.useT();
  const language = useLanguage();
  const document = useDocument(SCENE_DOCUMENT);
  const speaker = useSpeakers(document.content.cast);
  const added = useDescribedContributions<StepKindJson>("core.cutscene/steps@1");
  const kinds = useMemo(() => {
    const others = added.status === "ready" ? added.items.map((item) => item.data) : [];
    return new Map([...others, ...CORE_KINDS].map((kind) => [kind.type, kind] as const));
  }, [added]);
  const { status } = added;
  const say = useCallback(
    (step: SceneStepJson): string => {
      const kind = kinds.get(step.step?.$payload ?? "");
      if (kind !== undefined) {
        // Only a line without a name belongs to the narrator; elsewhere the name is still to be chosen.
        const open = kind.type === "core.cutscene:line" ? null : t("step.somebody");
        return sentenceOf(step, kind, language, (member) => (member === undefined || member === null ? (open ?? speaker(member).text) : speaker(member).text));
      }
      return status === "ready" ? t("step.unknown") : t("step.loading");
    },
    [kinds, language, speaker, status, t],
  );
  return <SceneFrame document={document} kinds={kinds} say={say} nameOf={speaker} />;
}
