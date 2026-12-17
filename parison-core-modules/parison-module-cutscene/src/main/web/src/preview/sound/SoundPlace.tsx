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
 * The sounds of the preview: heard as the clock plays, and always written out as captions.
 *
 * @packageDocumentation
 */

import { useAssetsAvailable, useAssetSound, usePreference } from "@parison/module-sdk";
import type { AssetSound, Loadable } from "@parison/module-sdk";
import { Button } from "@parison/ui";
import { AudioLines, FileWarning, LoaderCircle, Music, Volume2, VolumeX } from "lucide-react";
import { useEffect, useMemo, useRef, useState } from "react";
import type { ReactElement } from "react";

import type { PlaceProps } from "../../frame/places.ts";
import { useHere } from "../../here/here.ts";
import { messages } from "../../messages.ts";
import { isObject } from "../../scene/document.ts";
import { positionOf, trackOf } from "../clock/clock.ts";
import { useClock } from "../clock/previewClock.ts";
import { SOUND_PREFERENCES } from "./preferences.ts";
import { audioOut } from "./audioOut.ts";
import { Mixer } from "./mixer.ts";
import { SOUND_START, soundStepsOf, voicesAt } from "./voices.ts";
import type { SoundSteps, Voice } from "./voices.ts";

/** How far a playing clock may run ahead of the time that passed before it counts as a jump, in milliseconds. */
const SLACK = 250;

/**
 * Reads one file and hands what it read on.
 *
 * @param props - the file and where to hand it
 * @returns nothing to see
 */
function FileReader({ file, onRead }: { readonly file: string; readonly onRead: (file: string, read: Loadable<AssetSound>) => void }): null {
  const read = useAssetSound({ asset: file });
  useEffect(() => onRead(file, read), [file, read, onRead]);
  return null;
}

/**
 * Plays the scene's sounds with the clock and writes out what is heard.
 *
 * @param props - the scene
 * @returns the strip, or nothing while the scene is silent
 */
export function SoundPlace(props: PlaceProps): ReactElement | null {
  const sounds = useMemo(() => soundStepsOf(props.scene.steps), [props.scene.steps]);
  return sounds.steps.size === 0 ? null : <SoundStrip {...props} sounds={sounds} />;
}

/**
 * The strip of a scene that has sound steps.
 *
 * @param props - the scene and its sound steps
 * @returns the strip
 */
function SoundStrip({ clock, here, sounds }: PlaceProps & { readonly sounds: SoundSteps }): ReactElement {
  const t = messages.useT();
  const timeline = useClock(clock, (state) => state.timeline);
  const playhead = useHere(here, (state) => state.playhead);
  const playing = useHere(here, (state) => state.playing);
  const [kept, keep] = usePreference(SOUND_PREFERENCES.sound);
  const on = kept === true;
  useEffect(() => {
    if (playing && kept === null) keep(true);
  }, [playing, kept, keep]);

  const available = useAssetsAvailable();
  const files = useMemo(() => {
    const found = new Set<string>();
    for (const step of sounds.steps.values()) {
      const data = step.step?.$payload === SOUND_START && isObject(step.step.data) ? step.step.data : null;
      if (data !== null && isObject(data.file) && typeof data.file.asset === "string") found.add(data.file.asset);
    }
    for (const timed of Object.values(timeline?.steps ?? {})) if (timed.sound !== undefined) found.add(timed.sound.file);
    return [...found];
  }, [sounds, timeline]);
  const [reads, setReads] = useState<ReadonlyMap<string, Loadable<AssetSound>>>(new Map());
  const onRead = useMemo(() => (file: string, read: Loadable<AssetSound>) => setReads((before) => (before.get(file) === read ? before : new Map(before).set(file, read))), []);
  const ready = (file: string): AssetSound | null => {
    const read = reads.get(file);
    return read?.state === "ready" ? read.value : null;
  };

  const position = timeline === null ? null : (positionOf(timeline, playhead) ?? { leg: 0, millis: 0 });
  const voices: readonly Voice[] = timeline === null || position === null ? [] : voicesAt(timeline, sounds, position, (file) => ready(file)?.durationMs ?? null);
  const time = timeline === null || position === null ? 0 : (trackOf(timeline).legs[position.leg]?.start ?? 0) + position.millis;

  const mixer = useRef<Mixer | null>(null);
  const last = useRef<{ time: number; wall: number } | null>(null);
  useEffect(() => {
    mixer.current ??= new Mixer(audioOut());
    const wall = performance.now();
    const before = last.current;
    const moved = before === null ? 0 : time - before.time;
    const jumped = before === null || (playing ? moved < 0 || moved > wall - before.wall + SLACK : moved !== 0);
    last.current = { time, wall };
    mixer.current.sync(voices, { playing, jumped, on }, (file) => {
      const sound = ready(file);
      return sound === null ? null : { url: sound.url, length: sound.durationMs };
    });
  });
  useEffect(() => () => mixer.current?.close(), []);

  return (
    <section aria-label={t("sound.label")} className="text-caption flex shrink-0 flex-wrap items-center gap-x-3 gap-y-1 px-3 pb-2">
      {available ? files.map((file) => <FileReader key={file} file={file} onRead={onRead} />) : null}
      <Button type="button" variant="ghost" size="sm" aria-pressed={on} onClick={() => keep(!on)}>
        {on ? <Volume2 aria-hidden className="size-4" /> : <VolumeX aria-hidden className="size-4" />}
        {on ? t("sound.on") : t("sound.off")}
      </Button>
      {kept === null ? <span className="text-text-secondary">{t("sound.first")}</span> : null}
      <ul aria-label={t("sound.now")} aria-live="polite" className="flex min-w-0 flex-wrap items-center gap-x-3 gap-y-1">
        {voices.map((voice) => (
          <Caption key={`${voice.channel}:${voice.step}`} voice={voice} read={available ? reads.get(voice.file) : null} />
        ))}
      </ul>
    </section>
  );
}

/**
 * Writes out one sound: what it is, on which channel, and whether it plays on.
 *
 * @param props - the sound and what was read of its file: `undefined` before the first read, `null` where no files can
 *   be read, which names the file by its id
 * @returns the caption
 */
function Caption({ voice, read }: { readonly voice: Voice; readonly read: Loadable<AssetSound> | null | undefined }): ReactElement {
  const t = messages.useT();
  const lost = read !== undefined && read !== null && read.state !== "ready" && read.state !== "loading";
  const loading = read === undefined || read?.state === "loading";
  const name = read === null ? voice.file : read?.state === "ready" ? read.value.asset.name.replace(/\.[^.]+$/, "") : null;
  const icon = lost ? <FileWarning aria-hidden className="size-4 shrink-0" /> : name === null && loading ? <LoaderCircle aria-hidden className="size-4 shrink-0 animate-spin motion-reduce:animate-none" /> : voice.loops ? <Music aria-hidden className="size-4 shrink-0" /> : <AudioLines aria-hidden className="size-4 shrink-0" />;
  return (
    <li className={lost ? "flex min-w-0 items-center gap-1.5 text-state-missing-text" : "flex min-w-0 items-center gap-1.5 text-foreground"}>
      {icon}
      <span className="truncate">{lost ? t("sound.missing") : (name ?? t("sound.loading"))}</span>
      <span className="shrink-0 text-text-secondary">
        {t("sound.channel", { channel: voice.channel })}
        {voice.loops ? `, ${t("sound.loops")}` : ""}
      </span>
    </li>
  );
}
