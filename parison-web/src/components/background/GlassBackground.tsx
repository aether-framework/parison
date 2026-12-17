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
 * The background of the account screens: glass with a cold light shining through it, ink by night and frosted by day.
 *
 * @packageDocumentation
 */

import { PRISM_PANE, PRISM_TILE } from "@parison/ui";
import { useEffect, useRef, useState, useSyncExternalStore, type ReactElement } from "react";

import stillPortrait from "@/assets/account-background-portrait.webp";
import stillBackground from "@/assets/account-background.webp";
import { ladderFor, type QualityLadder } from "@/components/background/glassQuality";
import {
  createGlassRenderer,
  type GlassFrost,
  type GlassPane,
  type GlassRenderer,
} from "@/components/background/glassRenderer";
import { useReducedMotion } from "@/components/illustration/motion";
import { rendering } from "@/lib/rendering";
import { isDark, subscribeTheme } from "@/lib/theme";

/**
 * Decides whether the animated background cannot run at all.
 *
 * @remarks
 * Only a browser without WebGL 2 qualifies. Everywhere else the shader runs, and the quality ladder decides how finely:
 * a browser that draws in software, a small touch screen or a device with very few cores starts on the economical
 * ladder, and the renderer measures its own frames and steps up or down from there, which is a better judge of a
 * device than any guess made up front. Reduced motion is not a reason for the still image either: the shader then
 * draws one still frame of itself, in either theme.
 *
 * @returns `true` if the still image should be shown instead of the shader
 */
export function prefersStillImage(): boolean {
  return typeof window === "undefined" || typeof WebGL2RenderingContext === "undefined";
}

/**
 * Picks the quality ladder for this browser and device.
 *
 * @returns the ladder the renderer walks
 */
function ladder(): QualityLadder {
  const smallTouchDevice =
    window.matchMedia("(pointer: coarse)").matches && Math.min(window.innerWidth, window.innerHeight) < 768;
  const veryFewCores = (navigator.hardwareConcurrency ?? 8) <= 2;
  return ladderFor(rendering(), smallTouchDevice || veryFewCores);
}

/**
 * The frost of the prism panes over the background, as their backdrop filter in the kit's components has it: the
 * background paints it under them where it does so itself.
 */
const PRISM_FROST: GlassFrost = { blur: 14, saturation: 1.5 };

/**
 * Reads a CSS color written in hex (`#5865c74d`) or as `rgb(r g b / a)` or `rgba(r, g, b, a)`.
 *
 * @example
 * ```ts
 * parseColor("rgb(88 101 199 / 0.3)"); // [0.345…, 0.396…, 0.780…, 0.3]
 * parseColor("transparent"); // null
 * ```
 *
 * @param value - the color
 * @returns red, green, blue and opacity from zero to one, or `null` if it is not written that way
 */
export function parseColor(value: string): readonly [number, number, number, number] | null {
  const hex = /^\s*#([\da-f]{3,8})\s*$/i.exec(value)?.[1];
  if (hex !== undefined && [3, 4, 6, 8].includes(hex.length)) {
    const digits = hex.length <= 4 ? [...hex].map((digit) => digit + digit) : (hex.match(/../g) ?? []);
    const [red = 0, green = 0, blue = 0, opacity = 255] = digits.map((pair) => Number.parseInt(pair, 16));
    return [red / 255, green / 255, blue / 255, opacity / 255];
  }
  const match = /rgba?\(\s*([\d.]+)[\s,]+([\d.]+)[\s,]+([\d.]+)(?:\s*[,/]\s*([\d.]+)(%?))?\s*\)/.exec(value);
  if (match === null) {
    return null;
  }
  const opacity = match[4] === undefined ? 1 : Number(match[4]) / (match[5] === "%" ? 100 : 1);
  return [Number(match[1]) / 255, Number(match[2]) / 255, Number(match[3]) / 255, opacity];
}

/**
 * Measures the prism panes on the screen around the background, relative to its canvas.
 *
 * @param canvas - the background's canvas
 * @param scope - the screen the panes are on
 * @returns the panes with a size, in CSS pixels from the canvas's top left corner
 */
function measurePanes(canvas: HTMLCanvasElement, scope: Element): GlassPane[] {
  const origin = canvas.getBoundingClientRect();
  const panes: GlassPane[] = [];
  for (const element of scope.querySelectorAll(`.${PRISM_PANE}, .${PRISM_TILE}`)) {
    const box = element.getBoundingClientRect();
    if (box.width > 0 && box.height > 0) {
      panes.push({
        x: box.left - origin.left,
        y: box.top - origin.top,
        width: box.width,
        height: box.height,
        radius: Number.parseFloat(getComputedStyle(element).borderTopLeftRadius) || 0,
        // A tile's tint is painted with its frost; where the background paints the frost, the tile itself only keeps
        // its edge beside the pane.
        tint: element.classList.contains(PRISM_TILE) ? parseColor(getComputedStyle(element).getPropertyValue("--pane-tile")) : null,
      });
    }
  }
  return panes;
}

/**
 * Keeps a renderer told where the prism panes on the screen around it lie: once now, and again in the next frame after
 * a pane or the canvas changed size, the screen's content changed, or anything scrolled, since the canvas stays with
 * the window while the panes go with the page.
 *
 * @param canvas - the background's canvas
 * @param renderer - the renderer to tell
 * @returns a function that measures again at once, after a change the watch cannot see (the theme), and one that
 *   stops watching
 */
function watchPanes(canvas: HTMLCanvasElement, renderer: GlassRenderer): { readonly remeasure: () => void; readonly stop: () => void } {
  // The canvas sits in the background's layer, which sits on the screen with the panes.
  const scope = canvas.parentElement?.parentElement;
  if (scope === null || scope === undefined || !renderer.frosts) {
    return { remeasure: () => undefined, stop: () => undefined };
  }
  let frame = 0;
  const watched = new Set<Element>();
  const sizes = new ResizeObserver(() => schedule());
  const measure = () => {
    frame = 0;
    for (const element of scope.querySelectorAll(`.${PRISM_PANE}, .${PRISM_TILE}`)) {
      if (!watched.has(element)) {
        watched.add(element);
        sizes.observe(element);
      }
    }
    renderer.setPanes(measurePanes(canvas, scope));
  };
  const schedule = () => {
    if (frame === 0) {
      frame = requestAnimationFrame(measure);
    }
  };
  const content = new MutationObserver(schedule);
  content.observe(scope, { childList: true, subtree: true });
  sizes.observe(canvas);
  // Scroll events do not bubble; caught on their way down, those of every scrolling box arrive here.
  document.addEventListener("scroll", schedule, { capture: true, passive: true });
  measure();
  return {
    remeasure: schedule,
    stop: () => {
      cancelAnimationFrame(frame);
      sizes.disconnect();
      content.disconnect();
      document.removeEventListener("scroll", schedule, { capture: true });
    },
  };
}

/**
 * The background of the account screens: slowly folding ink glass wherever WebGL 2 runs, drawn as finely as the
 * device affords, and the same glass as a pre-rendered image where it does not.
 *
 * @remarks
 * The glass is as large as the window and stays with it while the page scrolls, however tall the screen around it
 * grows: stretched over a long page it would be a fraction as sharp and its light would lie far below the window. The
 * screen's frame must not be transformed or filtered, which would tie the glass to the frame instead.
 *
 * The glass follows the theme: ink in the dark theme, a frosted pale sky in the light one, and it changes in place when
 * the theme does. The pre-rendered image is ink glass only, so in the light theme the fallback is a plain pale
 * gradient. A visitor who asked for reduced motion gets the shader's still frame, also when asking while the page is open.
 * The container carries a `data-background`
 * attribute naming which of the two is on screen, so the choice can be read off the element instead of being
 * inferred from how the page looks. The background is decoration and hidden from assistive technology.
 *
 * Where the browser draws in software, the background also paints the blur of the prism panes on the screen around it
 * under them, and says so with `data-frost="painted"`: the kit's styles then leave the panes their translucent fill
 * without a backdrop filter, which the compositor would otherwise compute again on every frame.
 *
 * A page where people stay longer than a moment offers a pause control for it; `paused` holds the glass on the frame
 * it shows until it is resumed.
 *
 * @param props - whether the glass holds still
 * @returns the background layer, behind the screen it is placed first in
 */
export function GlassBackground({ paused = false }: { readonly paused?: boolean } = {}): ReactElement {
  const canvasRef = useRef<HTMLCanvasElement | null>(null);
  const [showStillImage, setShowStillImage] = useState(prefersStillImage);
  const dark = useSyncExternalStore(subscribeTheme, isDark, () => true);
  const rendererRef = useRef<GlassRenderer | null>(null);
  const remeasureRef = useRef<(() => void) | null>(null);
  const [frosts, setFrosts] = useState(false);
  const [blank, setBlank] = useState(false);
  const still = showStillImage || blank;
  // Someone who asks their system for less motion while the page is open gets it at once, and back the same way.
  const reducedMotion = useReducedMotion();
  const held = paused || reducedMotion;

  useEffect(() => {
    if (showStillImage) {
      return;
    }
    const canvas = canvasRef.current;
    if (canvas === null) {
      return;
    }
    const renderer = createGlassRenderer(canvas, {
      onUnsupported: () => setShowStillImage(true),
      onBlank: setBlank,
      day: !isDark(),
      ladder: ladder(),
      frost: PRISM_FROST,
    });
    if (renderer === null) {
      setShowStillImage(true);
      return;
    }
    rendererRef.current = renderer;
    setFrosts(renderer.frosts);
    const watch = watchPanes(canvas, renderer);
    remeasureRef.current = watch.remeasure;
    return () => {
      watch.stop();
      remeasureRef.current = null;
      setFrosts(false);
      setBlank(false);
      rendererRef.current = null;
      renderer.dispose();
    };
  }, [showStillImage]);

  useEffect(() => {
    rendererRef.current?.setDay(!dark);
    // The tiles' tint follows the theme.
    remeasureRef.current?.();
  }, [dark]);

  useEffect(() => {
    rendererRef.current?.setPaused(held);
  }, [held, showStillImage]);

  return (
    <div
      aria-hidden
      data-background={still ? "still" : "shader"}
      data-frost={frosts && !showStillImage ? "painted" : undefined}
      className={`pointer-events-none fixed inset-x-0 top-0 h-lvh overflow-hidden ${dark ? "bg-[#08090d]" : "bg-[#dfe7f5]"}`}
    >
      {still ? (
        dark ? (
          <picture>
            <source media="(orientation: portrait)" srcSet={stillPortrait} />
            <img src={stillBackground} alt="" className="absolute inset-0 size-full object-cover object-center" />
          </picture>
        ) : (
          <div className="absolute inset-0 bg-[linear-gradient(160deg,#f1f5fc_0%,#dfe7f5_55%,#cfdcf3_100%)]" />
        )
      ) : null}
      {showStillImage ? null : <canvas ref={canvasRef} className={`absolute inset-0 block size-full ${blank ? "invisible" : ""}`} />}
    </div>
  );
}
