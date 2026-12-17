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
 * Follows the character aspects other parts of the editor hand to modules, such as the look's preview layers.
 *
 * @packageDocumentation
 */

import { useDescribedContributions } from "@parison/module-sdk";
import { useMemo } from "react";

import type { StoredAspect } from "../inherit/model/inheritance.ts";

import { readDescription, spokenAspects } from "./model/aspects.ts";
import type { AspectDescription } from "./model/aspects.ts";

/**
 * The data of a character's aspects by payload type, for the switched-on modules that read their stored version.
 *
 * @param aspects - the character's effective aspects
 * @returns the data by payload type; empty while the modules' descriptions load
 */
export function useSpokenAspects(aspects: readonly StoredAspect[]): Readonly<Record<string, unknown>> {
  const contributions = useDescribedContributions("core.npc/aspects@1");
  const described = useMemo(
    () => (contributions.status === "ready" ? contributions.items.map((item) => readDescription(item.data)).filter((entry): entry is AspectDescription => entry !== null) : []),
    [contributions],
  );
  return useMemo(() => spokenAspects(aspects, described), [aspects, described]);
}
