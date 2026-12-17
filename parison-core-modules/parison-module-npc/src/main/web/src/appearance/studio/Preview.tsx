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
 * The studio's preview: the look drawn as the game draws it, frame by frame with each frame's duration, in every
 * direction of the rig.
 *
 * @packageDocumentation
 */

import { openDocument, useAssetBitmaps, useContributionT, useSlot } from "@parison/module-sdk";
import type { AssetBitmaps } from "@parison/module-sdk";
import { Button, Checkbox, cn, Select, StateLabel } from "@parison/ui";
import { Pause, Play } from "lucide-react";
import { useEffect, useId, useMemo, useRef, useState } from "react";
import type { ReactElement } from "react";

import type { Layer, LookJson, RigJson } from "../compose/compose.ts";

import { studioMessages } from "./messages.ts";
import type { AppearanceJson, LookTarget } from "./model/appearance.ts";
import { argbOf, bytesOf, composeFrame, cut, framesOf, layersOf, previewLook } from "./model/preview.ts";
import type { PreviewFrame } from "./model/preview.ts";
import { PREVIEW_LAYERS_SLOT } from "./slots.ts";
import type { PreviewLayerContribution } from "./slots.ts";

/** The properties of {@link Preview}. */
export interface PreviewProps {
  /** The appearance. */
  readonly appearance: AppearanceJson;
  /** The look shown: `null` for the usual look, otherwise a variant's id. */
  readonly target: LookTarget;
  /** The look's rig, or `undefined` while it is missing. */
  readonly rig: RigJson | undefined;
  /**
   * Who the look belongs to and where its rig is, for the guidance shown while there is nothing to draw or the rig
   * cannot move yet; absent where the rig itself is open, which then only says what is missing.
   */
  readonly guide?: PreviewGuide;
  /** The character's aspects by payload type, handed to other modules' layers; absent without a character. */
  readonly aspects?: Readonly<Record<string, unknown>>;
}

/** What {@link Preview} needs to lead the person to the rig when it lacks pictures or motion. */
export interface PreviewGuide {
  /** The rig document's id, which the guidance opens at the right section. */
  readonly rigId: string;
  /** The rig's name as people know it. */
  readonly rigName: string;
  /** The name of the character the look belongs to. */
  readonly characterName: string;
}

/** The largest size, in screen pixels, a frame is scaled up to. */
const LARGEST = 224;

/**
 * Tells whether the person asked for less motion.
 *
 * @returns whether they did
 */
function prefersLessMotion(): boolean {
  return typeof window !== "undefined" && typeof window.matchMedia === "function" && window.matchMedia("(prefers-reduced-motion: reduce)").matches;
}

/**
 * Shows a look as the game draws it.
 *
 * @param props - the properties
 * @returns the preview
 */
export function Preview({ appearance, target, rig, guide, aspects }: PreviewProps): ReactElement {
  const t = studioMessages.useT();
  const look = useMemo(() => previewLook(appearance, target), [appearance, target]);
  const layers = useMemo(() => (rig === undefined ? [] : layersOf(rig, look)), [rig, look]);
  const bitmaps = useAssetBitmaps(useMemo(() => layers.map((layer) => layer.sheet), [layers]));
  const animations = rig?.animations ?? [];
  const [animationKey, setAnimation] = useState<string>("");
  const animation = animations.find((each) => each.key === animationKey) ?? animations[0];
  const [directionKey, setDirection] = useState<string>("");
  const directions = (rig?.directions ?? []).filter((each) => animation?.directions.includes(each.key) ?? false);
  const direction = directions.find((each) => each.key === directionKey) ?? directions[0];
  const frames = rig === undefined || animation === undefined || direction === undefined ? [] : framesOf(rig, animation.key, direction.key);
  const [playing, setPlaying] = useState(() => !prefersLessMotion());
  const [index, setIndex] = useState(0);
  const [feet, setFeet] = useState(false);
  const extras = useSlot(PREVIEW_LAYERS_SLOT);
  const contributionT = useContributionT();
  const [extrasOn, setExtrasOn] = useState<Readonly<Record<string, boolean>>>({});
  const sheets = useMemo(() => sheetPixels(layers, bitmaps), [layers, bitmaps]);
  const frame = frames.length === 0 ? undefined : frames[index % frames.length];
  const groupId = useId();

  useEffect(() => {
    if (!playing || frame === undefined || frames.length < 2) return;
    const timer = window.setTimeout(() => setIndex((at) => (at + 1) % frames.length), Math.max(16, frame.duration));
    return () => window.clearTimeout(timer);
  }, [playing, frame, frames.length]);

  if (rig === undefined) return <div className="rounded-xl border border-border p-4" />;
  const scale = Math.max(1, Math.floor(LARGEST / Math.max(rig.frameWidth, rig.frameHeight)));
  const names = layers.map((layer) => rig.parts.find((part) => part.id === layer.part)?.name ?? t("variant.sheet"));
  const missing = layers.filter((layer) => {
    const state = bitmaps.get(layer.sheet);
    return state.status !== "loading" && state.status !== "available";
  }).length;
  const shownExtras = extras.filter((each) => extrasOn[each.key] ?? each.value.on ?? false).map((each) => each.value);
  const named = { rig: guide?.rigName ?? "", name: guide?.characterName ?? "" };

  if (layers.length === 0 && guide !== undefined) {
    // Nothing to draw: an empty canvas and empty direction rows would only show what is missing without saying so.
    // Say what is missing and lead to where it is added instead.
    const noPictures = rig.parts.length === 0;
    return (
      <section aria-labelledby={`${groupId}-title`} className="flex min-w-0 flex-col gap-3 rounded-xl border border-border p-4 lg:sticky lg:top-4 lg:self-start">
        <h3 id={`${groupId}-title`} className="text-ui font-medium text-foreground">
          {noPictures ? t("guide.noPictures", named) : t("guide.nothingChosen", named)}
        </h3>
        <p className="text-ui text-text-secondary">{noPictures ? t("guide.noPicturesBody", named) : t("guide.nothingChosenBody", named)}</p>
        {noPictures ? (
          <Button className="self-start" onClick={() => openDocument(guide.rigId, { intent: { section: "look" } })}>
            {t("guide.addPictures", named)}
          </Button>
        ) : null}
      </section>
    );
  }

  return (
    <section aria-labelledby={`${groupId}-title`} className="flex min-w-0 flex-col gap-3 lg:sticky lg:top-4 lg:self-start">
      <h3 id={`${groupId}-title`} className="sr-only">
        {t("preview.label")}
      </h3>
      <div className="flex justify-center rounded-xl border border-border p-4">
        <FrameCanvas rig={rig} look={look} layers={layers} sheets={sheets} frame={frame} scale={scale} feet={feet} extras={shownExtras} aspects={aspects} animation={animation?.key ?? ""} direction={direction?.key ?? ""} label={names.join(", ")} />
      </div>
      {missing > 0 ? <StateLabel state="problem" label={t("preview.missing", { count: missing })} /> : null}
      <p className="text-caption text-text-secondary">{layers.length === 0 ? t("preview.noLayers") : t("preview.layers", { list: names.join(", ") })}</p>
      {(animation === undefined || directions.length === 0) && guide === undefined ? (
        <p className="text-ui text-text-secondary">{t("preview.noFrames")}</p>
      ) : animation === undefined || directions.length === 0 ? (
        <div className="flex flex-col gap-2">
          <p className="text-ui font-medium text-foreground">{t("guide.noMotion", named)}</p>
          <p className="text-ui text-text-secondary">{t("guide.noMotionBody", named)}</p>
          <Button variant="secondary" className="self-start" onClick={() => {
              if (guide !== undefined) openDocument(guide.rigId, { intent: { section: "motion" } });
            }}>
            {t("guide.addMotion", named)}
          </Button>
        </div>
      ) : (
        <>
          <div className="flex items-end gap-2">
            <div className="flex min-w-0 flex-1 flex-col gap-1.5">
              <span className="text-sm font-medium">{t("preview.animation")}</span>
              <Select
                aria-label={t("preview.animation")}
                value={animation.key}
                onValueChange={(next) => {
                  setAnimation(next);
                  setIndex(0);
                }}
                options={animations.map((each) => ({ value: each.key, label: each.name }))}
              />
            </div>
            <Button variant="secondary" size="icon" aria-label={playing ? t("preview.pause") : t("preview.play")} aria-pressed={playing} onClick={() => setPlaying(!playing)}>
              {playing ? <Pause aria-hidden className="size-4" /> : <Play aria-hidden className="size-4" />}
            </Button>
          </div>
          <div role="radiogroup" aria-label={t("preview.directions")} className="grid grid-cols-[repeat(auto-fill,minmax(4rem,1fr))] gap-2">
            {directions.map((each) => {
              const on = each.key === direction?.key;
              const shown = framesOf(rig, animation.key, each.key)[frames.length === 0 ? 0 : index % frames.length];
              return (
                <button
                  key={each.key}
                  type="button"
                  role="radio"
                  aria-checked={on}
                  onClick={() => setDirection(each.key)}
                  className={cn(
                    "text-caption flex flex-col items-center gap-1 rounded-lg border p-1.5 focus-visible:ring-2 focus-visible:ring-ring focus-visible:outline-none",
                    on ? "border-accent text-foreground" : "border-border text-text-secondary hover:bg-glass-hover",
                  )}
                >
                  <FrameCanvas rig={rig} look={look} layers={layers} sheets={sheets} frame={shown} scale={Math.max(1, Math.floor(scale / 3))} feet={false} extras={[]} animation={animation.key} direction={each.key} label="" />
                  {each.name}
                </button>
              );
            })}
          </div>
          <FrameStrip frames={frames} index={frames.length === 0 ? 0 : index % frames.length} onPick={(at) => {
            setPlaying(false);
            setIndex(at);
          }} />
        </>
      )}
      <div className="flex flex-wrap gap-x-4 gap-y-2">
        <label className="text-ui flex items-center gap-2">
          <Checkbox checked={feet} onCheckedChange={setFeet} />
          {t("preview.feet")}
        </label>
        {extras.map((each) => (
          <label key={each.key} className="text-ui flex items-center gap-2">
            <Checkbox checked={extrasOn[each.key] ?? each.value.on ?? false} onCheckedChange={(on) => setExtrasOn({ ...extrasOn, [each.key]: on })} />
            {contributionT(each, each.value.title)}
          </label>
        ))}
      </div>
    </section>
  );
}

/** The properties of {@link FrameStrip}. */
interface FrameStripProps {
  /** The frames. */
  readonly frames: readonly PreviewFrame[];
  /** The place of the frame shown. */
  readonly index: number;
  /**
   * Called with a chosen frame.
   *
   * @param index - its place in the strip
   */
  readonly onPick: (index: number) => void;
}

/**
 * The frames of the direction shown, each with its duration; choosing one holds the preview on it.
 *
 * @param props - the properties
 * @returns the strip
 */
function FrameStrip(props: FrameStripProps): ReactElement {
  const t = studioMessages.useT();
  return (
    <ol aria-label={t("preview.frames")} className="flex flex-wrap gap-1">
      {props.frames.map((frame, at) => (
        <li key={frame.index}>
          <button
            type="button"
            aria-label={t("preview.frame", { n: at + 1, ms: frame.duration })}
            aria-current={at === props.index ? "step" : undefined}
            onClick={() => props.onPick(at)}
            className={cn(
              "text-caption min-h-8 rounded-md border px-2 tabular-nums focus-visible:ring-2 focus-visible:ring-ring focus-visible:outline-none",
              at === props.index ? "border-accent text-foreground" : "border-border text-text-secondary hover:bg-glass-hover",
            )}
          >
            {at + 1} · {frame.duration} ms
          </button>
        </li>
      ))}
    </ol>
  );
}

/** A whole sheet's pixels as compositor words. */
interface SheetPixels {
  /** The words, row by row. */
  readonly words: Uint32Array;
  /** The width in pixels. */
  readonly width: number;
}

/** The pixels read so far, by bitmap; a bitmap is read once and dropped with it. */
const READ = new WeakMap<ImageBitmap, SheetPixels>();

/**
 * Collects the pixels of every sheet the look draws, reading each bitmap once.
 *
 * @param layers - the draw list
 * @param bitmaps - the decoded sheets
 * @returns the pixels by asset id and revision
 */
function sheetPixels(layers: readonly Layer[], bitmaps: AssetBitmaps): ReadonlyMap<string, SheetPixels> {
  const result = new Map<string, SheetPixels>();
  for (const layer of layers) {
    const state = bitmaps.get(layer.sheet);
    if (state.status !== "available") continue;
    let pixels = READ.get(state.bitmap);
    if (pixels === undefined) {
      pixels = readPixels(state.bitmap);
      if (pixels === undefined) continue;
      READ.set(state.bitmap, pixels);
    }
    result.set(sheetKey(layer), pixels);
  }
  return result;
}

/**
 * Names a layer's sheet.
 *
 * @param layer - the layer
 * @returns the key of its sheet
 */
function sheetKey(layer: Layer): string {
  return `${layer.sheet.asset}@${layer.sheet.revision ?? ""}`;
}

/**
 * Reads a bitmap's pixels through a canvas.
 *
 * @param bitmap - the bitmap
 * @returns its pixels, or `undefined` where there is no canvas
 */
function readPixels(bitmap: ImageBitmap): SheetPixels | undefined {
  if (bitmap.width === 0 || bitmap.height === 0) return undefined;
  const canvas = document.createElement("canvas");
  canvas.width = bitmap.width;
  canvas.height = bitmap.height;
  const context = canvas.getContext("2d", { willReadFrequently: true });
  if (context === null) return undefined;
  context.drawImage(bitmap, 0, 0);
  return { words: argbOf(context.getImageData(0, 0, bitmap.width, bitmap.height).data), width: bitmap.width };
}

/** The properties of {@link FrameCanvas}. */
interface FrameCanvasProps {
  /** The rig. */
  readonly rig: RigJson;
  /** The look. */
  readonly look: LookJson;
  /** The draw list. */
  readonly layers: readonly Layer[];
  /** The sheets' pixels. */
  readonly sheets: ReadonlyMap<string, SheetPixels>;
  /** The frame drawn, if any. */
  readonly frame: PreviewFrame | undefined;
  /** Screen pixels per sheet pixel. */
  readonly scale: number;
  /** Whether the foot box is drawn. */
  readonly feet: boolean;
  /** The other modules' layers that are on. */
  readonly extras: readonly PreviewLayerContribution[];
  /** The character's aspects by payload type, for the other modules' layers. */
  readonly aspects?: Readonly<Record<string, unknown>>;
  /** The animation's key. */
  readonly animation: string;
  /** The direction's key. */
  readonly direction: string;
  /** What the canvas shows, in words; empty when the words stand next to it. */
  readonly label: string;
}

/**
 * Draws one frame: other modules' layers below, the look's layers in the draw list's order, their layers above.
 *
 * @param props - the properties
 * @returns the canvas
 */
function FrameCanvas(props: FrameCanvasProps): ReactElement {
  const { rig, look, layers, sheets, frame, scale, feet, extras, aspects, animation, direction } = props;
  const ref = useRef<HTMLCanvasElement | null>(null);
  useEffect(() => {
    const canvas = ref.current;
    const context = canvas?.getContext("2d") ?? null;
    if (canvas === null || context === null) return;
    context.clearRect(0, 0, canvas.width, canvas.height);
    if (frame === undefined) return;
    const draw = (place: "below" | "above"): void => {
      for (const extra of extras) {
        if (extra.place !== place) continue;
        context.save();
        try {
          extra.draw({ context, rig, look, animation, direction, frame, aspects });
        } catch {
          // A failing contributed layer must not take the preview down with it.
        } finally {
          context.restore();
        }
      }
    };
    draw("below");
    const words = composeFrame(frame.rect, layers, (layer, rect) => {
      const sheet = sheets.get(sheetKey(layer));
      return sheet === undefined ? undefined : cut(sheet.words, sheet.width, rect);
    });
    const image = new ImageData(bytesOf(words), frame.rect.width, frame.rect.height);
    const buffer = document.createElement("canvas");
    buffer.width = frame.rect.width;
    buffer.height = frame.rect.height;
    buffer.getContext("2d")?.putImageData(image, 0, 0);
    context.drawImage(buffer, 0, 0);
    draw("above");
    if (feet) {
      context.strokeStyle = getComputedStyle(canvas).color;
      context.lineWidth = 1;
      context.strokeRect(rig.foot.x + 0.5, rig.foot.y + 0.5, Math.max(0, rig.foot.width - 1), Math.max(0, rig.foot.height - 1));
    }
  }, [rig, look, layers, sheets, frame, feet, extras, aspects, animation, direction]);
  return (
    <canvas
      ref={ref}
      width={rig.frameWidth}
      height={rig.frameHeight}
      role={props.label === "" ? undefined : "img"}
      aria-label={props.label === "" ? undefined : props.label}
      aria-hidden={props.label === "" ? true : undefined}
      className="text-accent [image-rendering:pixelated]"
      // The canvas keeps its pixel ratio and shrinks with its box, so a row of directions fits a narrow preview.
      style={{ width: rig.frameWidth * scale, maxWidth: "100%", height: "auto" }}
    />
  );
}
