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
 * A module's illustration in the page: its checked picture drawn in the theme's colors, and its scene played with
 * the shell's presets while it is the one that should move.
 *
 * @packageDocumentation
 */

import { cn } from "@parison/ui";
import { useId, useLayoutEffect, useRef, type CSSProperties, type ReactElement } from "react";

import { findIllustration, getIllustration } from "@/api/illustrations";
import type { Illustration as IllustrationData, ModuleInfo } from "@/api/types";
import { useResource } from "@/data/resource";
import { useMotion } from "@/components/illustration/motion";
import { buildPicture, viewBoxOf } from "@/components/illustration/picture";
import { sceneFrames, type SceneFrames, type ScenePoint } from "@/components/illustration/scene";

/** The SVG namespace. */
const SVG = "http://www.w3.org/2000/svg";

/** How a fade eases: quickly out, settling. */
const SETTLE = "cubic-bezier(0.22, 1, 0.36, 1)";

/** How the pointer moves: like a hand, slow at both ends. */
const HAND = "cubic-bezier(0.65, 0, 0.35, 1)";

/** The pointer's outline, its tip at the origin, drawn for a picture 160 units wide. */
const POINTER_PATH = "M0 0 L0 15.5 L4.1 11.8 L6.9 18.2 L9.6 17 L6.8 10.7 L12.2 10.6 Z";

/**
 * The properties of {@link Illustration}.
 */
export interface IllustrationProps {
  /** The module the illustration belongs to, as the server lists it. */
  readonly module: Pick<ModuleInfo, "illustrations"> | undefined;
  /** The illustration's name. */
  readonly name: string;
  /** The module's identity color, as a CSS value that follows the theme; the picture's accent layer. */
  readonly color: string;
  /**
   * Whether its scene plays now; on a step with several pictures, only one should, as `playingScene` decides. A still
   * picture ignores it, and nothing plays while the page's motion is paused or the person asked for less motion.
   *
   * @defaultValue `false`
   */
  readonly playing?: boolean;
  /**
   * The picture's accessible name, for a picture that stands alone; without one the picture is decoration and hidden
   * from assistive technology, as on a card whose words already name it.
   *
   * @defaultValue decoration
   */
  readonly label?: string;
  /** Extra classes for the box the picture fills. */
  readonly className?: string;
}

/**
 * Shows one of a module's illustrations.
 *
 * @remarks
 * The picture is read from the server once per page and built element by element from the checked tree, never from
 * markup. Its layers take the theme's colors: `ink` the text color, `accent` and `wash` the module's identity color,
 * shaded by the picture's own opacity, so it works by day and by night. Each copy prefixes the picture's ids, so one picture can be shown
 * more than once on a page.
 *
 * A scene plays in a loop through the Web Animations API while `playing` is set, nothing paused it and the person did
 * not ask for less motion; otherwise its still frame shows. While the picture loads, or when it cannot be read, the
 * box stays empty at its size, so the card around it does not jump.
 *
 * @example
 * ```tsx
 * <Illustration module={info} name="place-objects" color={look.color} playing={key === playing} />
 * ```
 *
 * @param props - the module, the name, the color, whether it plays, an accessible name and classes
 * @returns the picture's box
 */
export function Illustration({ module, name, color, playing = false, label, className }: IllustrationProps): ReactElement {
  const info = findIllustration(module, name);
  const data = useResource<IllustrationData>(info === null ? null : info.url, () => (info === null ? Promise.reject(new Error("no illustration")) : getIllustration(info)));
  const host = useRef<HTMLSpanElement>(null);
  const prefix = `illustration${useId().replace(/[^A-Za-z0-9_-]/g, "")}`;
  const { paused, reducedMotion } = useMotion();
  const picture = data.data;
  const scene = useRef<{ frames: SceneFrames; layers: Map<string, SVGElement>; pointer: SVGGElement | null; presses: SVGCircleElement[] } | null>(null);
  const animations = useRef<Animation[]>([]);

  useLayoutEffect(() => {
    const element = host.current;
    if (element === null || picture === undefined) {
      return undefined;
    }
    const svg = buildPicture(document, picture.picture, prefix);
    if (svg === null) {
      return undefined;
    }
    svg.setAttribute("aria-hidden", "true");
    svg.setAttribute("focusable", "false");
    svg.setAttribute("width", "100%");
    svg.setAttribute("height", "100%");
    svg.style.display = "block";
    element.replaceChildren(svg);
    scene.current = null;
    if (picture.scene !== undefined) {
      const box = viewBoxOf(picture.picture);
      const layers = new Map<string, SVGElement>();
      for (const layer of svg.querySelectorAll<SVGElement>("[data-scene]")) {
        const key = layer.getAttribute("data-scene");
        if (key !== null && !layers.has(key) && layer.parentNode !== null) {
          // The scene moves a wrapper, so an opacity the picture gives the layer itself stays.
          const wrapper = document.createElementNS(SVG, "g");
          layer.parentNode.insertBefore(wrapper, layer);
          wrapper.appendChild(layer);
          layers.set(key, wrapper);
        }
      }
      const centers = new Map<string, ScenePoint>();
      for (const [key, layer] of layers) {
        const center = centerOf(layer);
        if (center !== null) {
          centers.set(key, center);
        }
      }
      const frames = sceneFrames(picture.scene, centers, { x: box.x + box.width / 2, y: box.y + box.height / 2 }, box.width);
      const unit = box.width / 160;
      const stage = stageOf(svg, box, unit, `${prefix}-stage`);
      const presses = frames.presses.map((press) => {
        const ring = document.createElementNS(SVG, "circle");
        ring.setAttribute("cx", String(press.at.x));
        ring.setAttribute("cy", String(press.at.y));
        ring.setAttribute("r", String(10 * unit));
        ring.setAttribute("fill", "none");
        ring.style.setProperty("stroke", "var(--illustration-accent)");
        ring.setAttribute("stroke-width", String(1.6 * unit));
        ring.style.opacity = "0";
        ring.style.transformBox = "fill-box";
        ring.style.transformOrigin = "center";
        stage.appendChild(ring);
        return ring;
      });
      let pointer: SVGGElement | null = null;
      if (frames.pointer !== null) {
        pointer = document.createElementNS(SVG, "g");
        const shape = document.createElementNS(SVG, "path");
        shape.setAttribute("d", POINTER_PATH);
        shape.setAttribute("transform", `scale(${unit})`);
        shape.style.setProperty("fill", "var(--illustration-ink)");
        shape.style.setProperty("stroke", "var(--illustration-paper)");
        shape.setAttribute("stroke-width", "1.4");
        shape.setAttribute("stroke-linejoin", "round");
        pointer.appendChild(shape);
        pointer.style.transformOrigin = "0 0";
        stage.appendChild(pointer);
      }
      scene.current = { frames, layers, pointer, presses };
      showStill(scene.current);
    }
    return () => {
      for (const animation of animations.current) {
        animation.cancel();
      }
      animations.current = [];
    };
  }, [picture, prefix]);

  const moving = playing && !paused && !reducedMotion && picture?.scene !== undefined;
  useLayoutEffect(() => {
    const current = scene.current;
    if (current === null || !moving || typeof Element.prototype.animate !== "function") {
      return undefined;
    }
    const running: Animation[] = [];
    const timing: KeyframeAnimationOptions = { duration: current.frames.millis, iterations: Infinity, fill: "both" };
    for (const [key, frames] of current.frames.layers) {
      const layer = current.layers.get(key);
      if (layer !== undefined) {
        running.push(layer.animate(frames.map((frame) => ({ offset: frame.offset, opacity: frame.opacity, easing: SETTLE })), timing));
      }
    }
    if (current.pointer !== null && current.frames.pointer !== null) {
      running.push(
        current.pointer.animate(
          current.frames.pointer.map((frame) => ({
            offset: frame.offset,
            opacity: frame.opacity,
            transform: `translate(${frame.x}px, ${frame.y}px) scale(${frame.scale})`,
            easing: HAND,
          })),
          timing,
        ),
      );
    }
    current.frames.presses.forEach((press, index) => {
      const ring = current.presses[index];
      if (ring !== undefined) {
        running.push(
          ring.animate(
            [
              { offset: 0, opacity: 0, transform: "scale(0.2)" },
              { offset: press.start, opacity: 0, transform: "scale(0.2)" },
              { offset: Math.min(1, press.start + 0.0001), opacity: 0.7, transform: "scale(0.2)", easing: SETTLE },
              { offset: press.end, opacity: 0, transform: "scale(1)" },
              { offset: 1, opacity: 0, transform: "scale(1)" },
            ],
            timing,
          ),
        );
      }
    });
    for (const animation of running) {
      // Cancelling rejects the finished promise; nothing waits for it.
      animation.finished.catch(() => undefined);
    }
    animations.current = running;
    return () => {
      for (const animation of running) {
        animation.cancel();
      }
      animations.current = [];
      showStill(current);
    };
  }, [moving, picture]);

  const style = {
    "--illustration-accent": color,
    "--illustration-ink": "var(--foreground)",
    // The picture shades its ground with its own opacity, so the wash takes the module color as it is.
    "--illustration-wash": color,
    "--illustration-paper": "var(--background)",
  } as CSSProperties;
  const box = picture === undefined ? null : viewBoxOf(picture.picture);
  return (
    <span
      ref={host}
      {...(label === undefined ? { "aria-hidden": true } : { role: "img", "aria-label": label })}
      data-illustration={name}
      data-playing={moving ? "true" : "false"}
      className={cn("block", className)}
      style={{ ...style, aspectRatio: box === null ? "8 / 5" : `${box.width} / ${box.height}` }}
    />
  );
}

/**
 * Shows a scene's still frame: each moved layer as it stands there, and no pointer, since the still frame is the result.
 *
 * @param scene - the built scene
 */
function showStill(scene: { frames: SceneFrames; layers: Map<string, SVGElement>; pointer: SVGGElement | null; presses: SVGCircleElement[] }): void {
  for (const [key, layer] of scene.layers) {
    const opacity = scene.frames.still.layers.get(key);
    layer.style.opacity = opacity === undefined ? "" : String(opacity);
  }
  const at = scene.frames.still.pointer;
  if (scene.pointer !== null) {
    scene.pointer.style.opacity = at === null ? "0" : "1";
    scene.pointer.style.transform = at === null ? "" : `translate(${at.x}px, ${at.y}px)`;
  }
  for (const ring of scene.presses) {
    ring.style.opacity = "0";
  }
}

/**
 * Adds the stage the pointer and its presses play on: a group clipped to the picture's ground, so a pointer resting
 * on a target near the edge, or stepping aside after a press, never shows outside the picture.
 *
 * @remarks
 * The ground is the box of the picture's first wash layer, with the corners the drawing rules give it, as the person
 * sees the picture end there; a picture without a wash, or a browser that cannot measure it, clips to the `viewBox`.
 *
 * @param svg - the built picture
 * @param box - its `viewBox`
 * @param unit - one unit of a picture 160 wide, in the picture's coordinates
 * @param id - the clip path's id, unique on the page
 * @returns the stage, appended to the picture
 */
function stageOf(svg: SVGSVGElement, box: { readonly x: number; readonly y: number; readonly width: number; readonly height: number }, unit: number, id: string): SVGGElement {
  let ground = { x: box.x, y: box.y, width: box.width, height: box.height, radius: 0 };
  const wash = svg.querySelector<SVGGraphicsElement>('[data-layer="wash"]');
  if (wash !== null && typeof wash.getBBox === "function") {
    try {
      const measured = wash.getBBox();
      if (measured.width > 0 && measured.height > 0) {
        ground = { x: measured.x, y: measured.y, width: measured.width, height: measured.height, radius: 8 * unit };
      }
    } catch {
      // A picture that cannot be measured keeps its viewBox as the stage.
    }
  }
  const clip = document.createElementNS(SVG, "clipPath");
  clip.setAttribute("id", id);
  const shape = document.createElementNS(SVG, "rect");
  shape.setAttribute("x", String(ground.x));
  shape.setAttribute("y", String(ground.y));
  shape.setAttribute("width", String(ground.width));
  shape.setAttribute("height", String(ground.height));
  shape.setAttribute("rx", String(ground.radius));
  clip.appendChild(shape);
  const stage = document.createElementNS(SVG, "g");
  stage.setAttribute("clip-path", `url(#${id})`);
  stage.setAttribute("data-stage", "");
  svg.append(clip, stage);
  return stage;
}

/**
 * Returns the middle of a layer in the picture's coordinates.
 *
 * @param layer - the layer
 * @returns the middle, or `null` when the browser cannot measure it
 */
function centerOf(layer: SVGElement): ScenePoint | null {
  const graphic = layer as SVGGraphicsElement;
  if (typeof graphic.getBBox !== "function") {
    return null;
  }
  try {
    const box = graphic.getBBox();
    if (box.width === 0 && box.height === 0) {
      return null;
    }
    return { x: box.x + box.width / 2, y: box.y + box.height / 2 };
  } catch {
    return null;
  }
}
