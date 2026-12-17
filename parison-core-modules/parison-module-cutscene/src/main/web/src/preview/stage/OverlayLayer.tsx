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
 * The layer over the stage's picture that draws the fade, the flash and the black bars.
 *
 * @packageDocumentation
 */

import type { ReactElement } from "react";

import { BAR_SHARE } from "./stageOverlay.ts";
import type { StageOverlay } from "./stageOverlay.ts";

/**
 * Draws what lies over the picture; it takes no click and no focus, so the map below stays in the person's hands.
 *
 * @param props - the props: `overlay` is what lies over the picture now
 * @returns the layer, or `null` when nothing lies over the picture
 */
export function OverlayLayer({ overlay }: { readonly overlay: StageOverlay }): ReactElement | null {
  const { cover, flash, bars } = overlay;
  if (cover === null && flash === null && bars === 0) return null;
  const bar = `${String(bars * BAR_SHARE * 100)}%`;
  return (
    <div aria-hidden data-testid="stage-overlay" className="pointer-events-none absolute inset-0 overflow-hidden">
      {cover === null ? null : <div data-part="cover" className="absolute inset-0" style={{ backgroundColor: cover.color, opacity: cover.alpha }} />}
      {flash === null ? null : <div data-part="flash" className="absolute inset-0" style={{ backgroundColor: flash.color, opacity: flash.alpha }} />}
      {bars === 0 ? null : (
        <>
          <div data-part="bar" className="absolute inset-x-0 top-0 bg-black" style={{ height: bar }} />
          <div data-part="bar" className="absolute inset-x-0 bottom-0 bg-black" style={{ height: bar }} />
        </>
      )}
    </div>
  );
}
