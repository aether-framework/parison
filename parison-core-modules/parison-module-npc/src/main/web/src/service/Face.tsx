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
 * A character's face: its portrait, drawn pixel for pixel, or its initials while it has none.
 *
 * @packageDocumentation
 */

import { useAssetBitmap } from "@parison/module-sdk";
import { cn, initials } from "@parison/ui";
import { useEffect, useRef } from "react";
import type { ReactElement } from "react";

import type { AssetRefJson } from "../appearance/compose/compose.ts";

/** The properties of {@link Face}. */
export interface FaceProps {
  /** The portrait, or `null` for none. */
  readonly portrait: AssetRefJson | null;
  /** The character's name, for the initials. */
  readonly name: string;
  /** How large: a card's face or the editor's. */
  readonly size?: "card" | "header";
}

/** The box of each size. */
const BOX = { card: "size-16 rounded-lg", header: "size-20 rounded-xl" } as const;

/**
 * Shows a character's face. It is decoration: the name next to it says who it is.
 *
 * @param props - the properties
 * @returns the face
 */
export function Face({ portrait, name, size = "card" }: FaceProps): ReactElement {
  const state = useAssetBitmap(portrait, { preview: size === "header" ? 256 : 64 });
  return (
    <div aria-hidden className={cn("flex shrink-0 items-center justify-center overflow-hidden border border-border bg-muted", BOX[size])}>
      {state.status === "available" ? (
        <Portrait bitmap={state.bitmap} />
      ) : (
        <span className={cn("font-semibold text-text-secondary", size === "header" ? "text-title" : "text-heading")}>
          {initials({ displayName: name, username: name })}
        </span>
      )}
    </div>
  );
}

/** The properties of {@link Portrait}. */
interface PortraitProps {
  /** The image. */
  readonly bitmap: ImageBitmap;
}

/**
 * Draws a portrait with hard pixel edges, scaled to its box.
 *
 * @param props - the properties
 * @returns the canvas
 */
function Portrait({ bitmap }: PortraitProps): ReactElement {
  const ref = useRef<HTMLCanvasElement | null>(null);
  useEffect(() => {
    const context = ref.current?.getContext("2d") ?? null;
    if (context === null) return;
    context.clearRect(0, 0, bitmap.width, bitmap.height);
    context.drawImage(bitmap, 0, 0);
  }, [bitmap]);
  return <canvas ref={ref} width={bitmap.width} height={bitmap.height} className="size-full object-contain [image-rendering:pixelated]" />;
}
