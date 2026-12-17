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
 * The person's choice of the color collision is drawn in: a row of strong presets and a swatch for a color of their
 * own, remembered for them across reloads and never stored in a document.
 *
 * @packageDocumentation
 */

import { usePreference } from "@parison/module-sdk";
import { Pipette } from "lucide-react";
import { useEffect, useId, useRef, useState } from "react";
import type { ReactElement } from "react";

import { messages } from "../../messages.ts";
import { preferences } from "../../preferences.ts";
import { COLLISION_PRESETS, collisionStyle, readCollisionColor } from "./collisionColor.ts";

/** The classes of a swatch's visible dot; its radio, hidden before it, carries the state and the focus. */
const DOT =
  "block size-5 rounded-full border-2 peer-checked:outline-2 peer-checked:outline-offset-2 peer-checked:outline-foreground peer-focus-visible:ring-2 peer-focus-visible:ring-ring peer-focus-visible:ring-offset-2 peer-focus-visible:ring-offset-background";

/**
 * Returns the person's collision color and the setter, for the canvases that draw collision.
 *
 * @returns the color as `#rrggbb`, and a function that stores a new one
 */
export function useCollisionColor(): readonly [string, (color: string) => void] {
  const [stored, setStored] = usePreference(preferences.collisionColor);
  return [collisionStyle(stored).line, setStored];
}

/**
 * The swatches that choose the person's collision color.
 *
 * @remarks
 * The presets are radios in one group, so the arrow keys walk them; the swatch after them opens the browser's color
 * picker and shows the person's own color while one is chosen. A color chosen there is stored once the picker closes, and drawn
 * already while the person moves through it.
 *
 * @param props - `onPreview`, told of a color while the person moves through the browser's picker, and of `null` when
 *   the picker closes
 * @returns the picker
 */
export function CollisionColorPicker(props: { readonly onPreview?: (color: string | null) => void }): ReactElement {
  const t = messages.useT();
  const [color, setColor] = useCollisionColor();
  const name = useId();
  const labelId = useId();
  const aboutId = useId();
  const customRef = useRef<HTMLInputElement | null>(null);
  const [picking, setPicking] = useState<string | null>(null);
  const { onPreview } = props;
  const preset = COLLISION_PRESETS.find((candidate) => candidate.color === color);
  const shown = picking ?? color;
  // The person's own color is the choice while they move through the browser's picker, or once it is stored.
  const own = picking !== null || preset === undefined;

  // The browser's picker fires "input" while the person moves through it and "change" once, when it closes; only the
  // second is stored, so moving through it writes nothing but the last choice.
  useEffect(() => {
    const input = customRef.current;
    if (input === null) {
      return undefined;
    }
    const done = (): void => {
      const chosen = readCollisionColor(input.value);
      setPicking(null);
      onPreview?.(null);
      if (chosen !== undefined) {
        setColor(chosen);
      }
    };
    input.addEventListener("change", done);
    return () => input.removeEventListener("change", done);
  }, [setColor, onPreview]);

  return (
    <div className="flex flex-col gap-1">
      <div className="flex flex-wrap items-center gap-x-2 gap-y-1">
        <span id={labelId} className="text-caption text-text-secondary">
          {t("tilesetEdit.collisionColor.label")}
        </span>
        <span role="radiogroup" aria-labelledby={labelId} aria-describedby={aboutId} className="flex items-center gap-0.5">
          {COLLISION_PRESETS.map((candidate) => (
            <label key={candidate.color} className="relative grid size-7 cursor-pointer place-items-center" title={t(`tilesetEdit.collisionColor.presets.${candidate.name}`)}>
              <input
                type="radio"
                name={name}
                value={candidate.color}
                checked={!own && candidate.color === color}
                onChange={() => setColor(candidate.color)}
                aria-label={t(`tilesetEdit.collisionColor.presets.${candidate.name}`)}
                className="peer sr-only"
              />
              <span aria-hidden className={DOT} style={{ backgroundColor: candidate.color, borderColor: collisionStyle(candidate.color).halo }} />
            </label>
          ))}
        </span>
        <label className="relative grid size-7 cursor-pointer place-items-center" title={own ? t("tilesetEdit.collisionColor.customNamed", { hex: shown }) : t("tilesetEdit.collisionColor.custom")}>
          <input
            ref={customRef}
            type="color"
            value={shown}
            onInput={(event) => {
              const chosen = readCollisionColor(event.currentTarget.value);
              if (chosen !== undefined) {
                setPicking(chosen);
                onPreview?.(chosen);
              }
            }}
            onChange={() => undefined}
            aria-label={own ? t("tilesetEdit.collisionColor.customNamed", { hex: shown }) : t("tilesetEdit.collisionColor.custom")}
            aria-describedby={aboutId}
            className="peer absolute inset-0 size-full cursor-pointer opacity-0"
          />
          <span
            aria-hidden
            className={`${DOT} grid place-items-center ${own ? "outline-2 outline-offset-2 outline-foreground" : "border-dashed border-field-edge bg-background text-text-secondary"}`}
            style={own ? { backgroundColor: shown, borderColor: collisionStyle(shown).halo } : undefined}
          >
            {own ? null : <Pipette className="size-3" />}
          </span>
        </label>
        <span className="figures text-caption text-text-secondary">{own || preset === undefined ? shown : t(`tilesetEdit.collisionColor.presets.${preset.name}`)}</span>
      </div>
      <p id={aboutId} className="max-w-[20rem] text-caption text-pretty text-text-secondary">
        {t("tilesetEdit.collisionColor.about")}
      </p>
    </div>
  );
}
