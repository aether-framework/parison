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
 * The texts of the open conversation as its fields show them, for the views that show words without a field.
 *
 * @packageDocumentation
 */

import type { OwnedTexts } from "@parison-api/core.translation";
import { createContext, use } from "react";

/**
 * The texts of the open conversation from Translation's keeper of typed texts; `null` while it is not there, such as
 * without Translation or before its keeper has loaded.
 */
export const ShownTextsContext = createContext<OwnedTexts | null>(null);

/**
 * Returns the texts of the open conversation as its fields show them, typed ones included.
 *
 * @returns the texts, or `null` while Translation's keeper is not there
 */
export function useShownTexts(): OwnedTexts | null {
  return use(ShownTextsContext);
}
