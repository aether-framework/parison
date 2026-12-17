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
 * The component `core.npc/figure@1`: a character's moving figure, or its portrait for an expression, in a square box
 * for lists, lines and previews of other modules.
 *
 * @packageDocumentation
 */

import { useAssetBitmap, useTheme } from "@parison/module-sdk";
import { initials } from "@parison/ui";
import { CloudOff, TriangleAlert, UserX } from "lucide-react";
import { useEffect, useRef } from "react";
import type { ReactElement } from "react";

import { messages } from "../messages.ts";

import type { CharacterFigureProps, Facing, Figure, FigureDrawing } from "./types.ts";
import { useCharacter, useCharacters } from "./useCharacters.ts";

/** The icon of each answer without a character. */
const ICONS = { missing: UserX, unreadable: TriangleAlert, failed: CloudOff } as const;

/**
 * Shows a character. What the box shows is also its accessible name, so a character that is gone, damaged or out of
 * reach is told apart without seeing it.
 *
 * @param props - the character, its look and what it does
 * @returns the figure
 */
export function CharacterFigure({ character, outfit = null, expression = null, animation = null, facing = "SOUTH", size = 64 }: CharacterFigureProps): ReactElement {
  const t = messages.useT();
  const info = useCharacter(character);
  const figure = useCharacters((characters) => characters.figure(character, { outfit }));
  const known = info.state === "ready" ? info.value : null;
  const portrait = useAssetBitmap(known?.expressions.find((each) => each.id === expression)?.portrait ?? null, { preview: 256 });
  const name = known === null ? "" : known.name || t("cast.unnamed");
  // A figure that cannot be shown says so even where the character itself is fine, as with a damaged sheet.
  const state = info.state === "ready" ? figure.state : info.state;

  let label = name;
  let shown: ReactElement | null = null;
  if (portrait.status === "available") {
    shown = <Still image={portrait.bitmap} width={portrait.bitmap.width} height={portrait.bitmap.height} />;
  } else if (state === "ready" && figure.state === "ready" && figure.value.gap === null) {
    shown = <Moving figure={figure.value} animation={animation} facing={facing} />;
  } else if (state === "ready") {
    shown = <span className="text-ui font-semibold text-text-secondary">{initials({ displayName: name, username: name })}</span>;
  } else if (state === "loading") {
    label = name === "" ? t("figure.loading") : t("figure.of", { name, state: t("figure.loading") });
  } else {
    const Icon = ICONS[state];
    label = name === "" ? t(`figure.${state}`) : t("figure.of", { name, state: t(`figure.${state}`) });
    shown = <Icon className="size-4 text-text-secondary" />;
  }
  return (
    <span role="img" aria-label={label} title={label} className="inline-flex shrink-0 items-center justify-center overflow-hidden" style={{ width: size, height: size }}>
      {shown}
    </span>
  );
}

/** How every canvas fills its box: whole, on the ground, with hard pixel edges. */
const CANVAS_CLASS = "size-full object-contain object-bottom [image-rendering:pixelated]";

/** The properties of {@link Still}. */
interface StillProps {
  /** The image. */
  readonly image: CanvasImageSource;
  /** Its width in pixels. */
  readonly width: number;
  /** Its height in pixels. */
  readonly height: number;
}

/**
 * Draws an image that does not move.
 *
 * @param props - the image and its size
 * @returns the canvas
 */
function Still({ image, width, height }: StillProps): ReactElement {
  const ref = useRef<HTMLCanvasElement | null>(null);
  useEffect(() => {
    draw(ref.current, { image, frame: { x: 0, y: 0, width, height }, animation: null });
  }, [image, width, height]);
  return <canvas ref={ref} width={width} height={height} className={CANVAS_CLASS} />;
}

/** The properties of {@link Moving}. */
interface MovingProps {
  /** The figure, which has a picture. */
  readonly figure: Figure;
  /** The animation it plays, or `null`. */
  readonly animation: string | null;
  /** The way it faces. */
  readonly facing: Facing;
}

/**
 * Draws a figure and lets it move, unless the person wants less motion.
 *
 * @param props - the figure and its pose
 * @returns the canvas
 */
function Moving({ figure, animation, facing }: MovingProps): ReactElement {
  const ref = useRef<HTMLCanvasElement | null>(null);
  const { reducedMotion } = useTheme();
  const first = figure.at({ animation, facing }, 0);
  const moves = first.animation !== null && !reducedMotion;
  useEffect(() => {
    let last = figure.at({ animation, facing }, 0);
    draw(ref.current, last);
    if (!moves) return undefined;
    let began: number | null = null;
    const step = (now: number): void => {
      began ??= now;
      const next = figure.at({ animation, facing }, now - began);
      if (next.frame?.x !== last.frame?.x || next.frame?.y !== last.frame?.y) draw(ref.current, next);
      last = next;
      request = requestAnimationFrame(step);
    };
    let request = requestAnimationFrame(step);
    return () => cancelAnimationFrame(request);
  }, [figure, animation, facing, moves]);
  return <canvas ref={ref} width={first.frame?.width ?? 1} height={first.frame?.height ?? 1} className={CANVAS_CLASS} />;
}

/**
 * Draws one moment over the one before.
 *
 * @param canvas - the canvas, as large as the frame
 * @param drawing - the moment
 */
function draw(canvas: HTMLCanvasElement | null, { image, frame }: FigureDrawing): void {
  const context = canvas?.getContext("2d") ?? null;
  if (context === null || image === null || frame === undefined) return;
  context.imageSmoothingEnabled = false;
  context.clearRect(0, 0, frame.width, frame.height);
  context.drawImage(image, frame.x, frame.y, frame.width, frame.height, 0, 0, frame.width, frame.height);
}
