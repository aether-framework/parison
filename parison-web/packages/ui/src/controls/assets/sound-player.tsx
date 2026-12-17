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
 * A small player for one sound of the project: play, pause, jump and the length, and words for a sound that cannot be
 * heard.
 *
 * @packageDocumentation
 */

import { useRef, useState, type ReactElement, type ReactNode } from "react";
import { CircleAlert, Pause, Play } from "lucide-react";
import type { AssetSound, Loadable } from "@parison/module-sdk";

import { Button } from "../button.tsx";
import { IconButton } from "../icon-button.tsx";
import { FOCUS_RING } from "../../lib/classes.ts";
import { cn } from "../../lib/cn.ts";
import { useAssetStrings } from "./strings.ts";

/**
 * Writes a length of a sound as people read it: minutes and seconds, with hours only when there are any.
 *
 * @example
 * ```ts
 * soundLength(92_000); // "1:32"
 * soundLength(300); // "0:01"
 * ```
 *
 * @param ms - the length in milliseconds; a sound shorter than a second counts as one
 * @returns the text
 * @category Controls
 */
export function soundLength(ms: number): string {
  return clock(ms > 0 ? Math.max(1, Math.round(ms / 1000)) : 0);
}

/**
 * Writes whole seconds as `m:ss` or `h:mm:ss`.
 *
 * @param seconds - the seconds
 * @returns the text
 */
function clock(seconds: number): string {
  const hours = Math.floor(seconds / 3600);
  const minutes = Math.floor((seconds % 3600) / 60);
  const rest = String(seconds % 60).padStart(2, "0");
  return hours > 0 ? `${String(hours)}:${String(minutes).padStart(2, "0")}:${rest}` : `${String(minutes)}:${rest}`;
}

/**
 * The properties of {@link SoundPlayer}.
 *
 * @category Controls
 */
export interface SoundPlayerProps {
  /** The sound, as `useAssetSound` or a service's `context.assets.sound` gives it. */
  readonly sound: Loadable<AssetSound>;
  /**
   * What the sound is called, for the names of the buttons.
   *
   * @defaultValue the file's name
   */
  readonly name?: string;
  /** Further classes. */
  readonly className?: string;
}

/**
 * Plays one sound of the project where it stands.
 *
 * @remarks
 * Nothing is read before the person presses play. A replaced file starts over with its new content; a sound that is
 * missing, no sound, or out of reach says so in words, with a way to try again where that can help. It plays the whole
 * file once, without a channel or a fade.
 *
 * @example
 * ```tsx
 * <SoundPlayer sound={useAssetSound(step.file)} />
 * ```
 *
 * @param props - the sound and its name
 * @returns the player
 * @category Controls
 */
export function SoundPlayer({ sound, name, className }: SoundPlayerProps): ReactElement {
  const t = useAssetStrings();
  switch (sound.state) {
    case "ready":
      // A new address is another sound: the player starts over with it, and nothing of the former one goes on.
      return <Player key={sound.value.url} sound={sound.value} name={name ?? sound.value.asset.name} className={className} />;
    case "loading":
      return <p className={cn("text-ui text-text-secondary", className)}>{t("loading")}</p>;
    case "failed":
      return <AssetNote text={t("listFailed")} onRetry={sound.retry} className={className} />;
    default:
      return <AssetNote text={t(sound.state)} className={className} />;
  }
}

/**
 * Words for a file that is not there as expected.
 *
 * @param props - the sentence, what trying again does, and further classes
 * @returns the note
 */
export function AssetNote({ text, onRetry, className }: { readonly text: ReactNode; readonly onRetry?: () => void; readonly className?: string }): ReactElement {
  const t = useAssetStrings();
  return (
    <div role="status" className={cn("flex min-w-0 flex-wrap items-center gap-x-2 gap-y-1 text-ui text-text-secondary", className)}>
      <CircleAlert aria-hidden className="size-4 shrink-0" />
      <span className="min-w-0 flex-1 basis-40 text-pretty">{text}</span>
      {onRetry === undefined ? null : (
        <Button type="button" variant="tertiary" size="sm" onClick={onRetry}>
          {t("retry")}
        </Button>
      )}
    </div>
  );
}

/**
 * The controls of one playable sound.
 *
 * @param props - the sound, its name and further classes
 * @returns the controls
 */
function Player({ sound, name, className }: { readonly sound: AssetSound; readonly name: string; readonly className?: string }): ReactElement {
  const t = useAssetStrings();
  const audio = useRef<HTMLAudioElement>(null);
  const [playing, setPlaying] = useState(false);
  const [failed, setFailed] = useState(false);
  const [at, setAt] = useState(0);
  const [measured, setMeasured] = useState<number | null>(null);
  const seconds = sound.durationMs === null ? measured : sound.durationMs / 1000;

  const play = (): void => {
    const element = audio.current;
    if (element === null) {
      return;
    }
    if (failed) {
      // A failed element keeps its error until it loads anew.
      element.load();
      setFailed(false);
    }
    element.play().catch((reason: unknown) => {
      // Pausing before the first byte came ends the promise too; that is no failure.
      if (!(reason instanceof DOMException && reason.name === "AbortError")) {
        setFailed(true);
      }
    });
  };

  const length = seconds === null ? null : soundLength(seconds * 1000);
  const now = clock(Math.min(Math.floor(at), seconds === null ? Infinity : Math.max(1, Math.round(seconds))));
  return (
    <div className={cn("flex min-w-0 flex-col gap-1", className)}>
      <div className="flex min-w-0 items-center gap-2">
        <IconButton
          label={t(playing ? "pause" : "play", { name })}
          icon={playing ? <Pause aria-hidden /> : <Play aria-hidden />}
          variant="secondary"
          tooltip
          onClick={() => (playing ? audio.current?.pause() : play())}
        />
        <input
          type="range"
          min={0}
          max={seconds ?? 0}
          step="any"
          value={Math.min(at, seconds ?? 0)}
          disabled={seconds === null}
          aria-label={t("position", { name })}
          aria-valuetext={length === null ? now : t("positionValue", { at: now, length })}
          onChange={(event) => {
            const next = Number(event.currentTarget.value);
            setAt(next);
            if (audio.current !== null) {
              audio.current.currentTime = next;
            }
          }}
          onKeyDown={(event) => {
            // A step of "any" leaves the arrow keys to the browser, which may jump a tenth of the sound at once.
            const step = { ArrowLeft: -1, ArrowDown: -1, ArrowRight: 1, ArrowUp: 1, PageDown: -10, PageUp: 10 }[event.key];
            if (step === undefined || seconds === null) {
              return;
            }
            event.preventDefault();
            const next = Math.min(seconds, Math.max(0, at + step));
            setAt(next);
            if (audio.current !== null) {
              audio.current.currentTime = next;
            }
          }}
          className={cn("h-6 min-w-0 flex-1 rounded-sm accent-foreground", FOCUS_RING)}
        />
        <span className="figures shrink-0 text-caption text-text-secondary">{length === null ? now : `${now} / ${length}`}</span>
      </div>
      {failed ? <AssetNote text={t("playFailed")} onRetry={play} /> : null}
      {/* The sound has no captions of its own: whoever uses it in a scene writes them there. */}
      <audio
        ref={audio}
        src={sound.url}
        preload="none"
        onPlay={() => setPlaying(true)}
        onPause={() => setPlaying(false)}
        onEnded={() => {
          setPlaying(false);
          setAt(0);
        }}
        onTimeUpdate={(event) => setAt(event.currentTarget.currentTime)}
        onLoadedMetadata={(event) => {
          const found = event.currentTarget.duration;
          setMeasured(Number.isFinite(found) && found > 0 ? found : null);
          // Where the person moved the slider before the first play counts.
          if (at > 0) {
            event.currentTarget.currentTime = at;
          }
        }}
        onError={() => {
          setPlaying(false);
          setFailed(true);
        }}
      />
    </div>
  );
}
