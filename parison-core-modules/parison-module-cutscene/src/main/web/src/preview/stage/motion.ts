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
 * How much the preview moves: the person's wish for less motion. Whether camera moves play even so is the stage's own
 * switch, which the map keeps for the person; the preview hands the stage both the move and its cut.
 *
 * @packageDocumentation
 */

import { useTheme } from "@parison/module-sdk";
import { useMemo } from "react";

import type { Motion } from "./scenePicture.ts";

/**
 * Reads how much the preview moves. Camera moves are always worked out; the stage shows them as cuts while the person
 * wants less motion and did not turn them on there.
 *
 * @returns the motion
 */
export function useMotion(): Motion {
  const { reducedMotion } = useTheme();
  return useMemo(() => ({ reduced: reducedMotion, cameraMoves: true }), [reducedMotion]);
}
