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
 * Parison's identity mark.
 *
 * @packageDocumentation
 */

import { cn } from "@parison/ui";
import type { ReactElement } from "react";

import parisonMark from "@/assets/brand/parison-mark.svg";

/**
 * Parison's mark: a pencil that has just painted one tile of a map, three tiles set and one still free.
 *
 * @remarks
 * The drawing lives in `src/assets/brand/parison-mark.svg`, next to its one-color variant and the app icon, so the
 * shell, the favicon and every other use share one source. It is decorative here because the name always stands
 * next to it.
 *
 * @param props - extra classes for sizing
 * @returns the mark
 */
export function BrandMark({ className }: { className?: string }): ReactElement {
  return <img src={parisonMark} alt="" aria-hidden className={cn("size-10 shrink-0", className)} />;
}
