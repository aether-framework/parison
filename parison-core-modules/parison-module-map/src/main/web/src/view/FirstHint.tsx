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
 * The first hint on a map: the first time a person opens a map editor, a short note beside the tool rail says where
 * the tools are, that the bar below explains each one, and where all the keys are. It never blocks the map and goes
 * away for good once the person puts it away: with its button, or by Escape, or by pressing anywhere else or another key.
 *
 * @packageDocumentation
 */

import { useHostClock, usePreference } from "@parison/module-sdk";
import { Kbd } from "@parison/ui";
import { Keyboard } from "lucide-react";
import { useEffect, useRef, useState } from "react";
import type { ReactElement } from "react";

import { messages } from "../messages.ts";
import { preferences } from "../preferences.ts";
import { useEscapeLayer } from "./keyRouting.ts";

/** How long the map shows before the hint joins it, in milliseconds, so it never arrives before the map does. */
const SHOW_AFTER = 700;

/** The event the editor's shortcut sheet opens on, the same one the account menu sends. */
const OPEN_SHORTCUTS = "parison:open-shortcut-sheet";

/**
 * The first hint, beside the tool rail.
 *
 * @returns the hint, or nothing once the person put it away
 */
export function FirstHint(): ReactElement | null {
  const t = messages.useT();
  const [done, setDone] = usePreference(preferences.firstHintDone);
  const clock = useHostClock();
  const [due, setDue] = useState(false);
  useEffect(() => clock.schedule(() => setDue(true), SHOW_AFTER), [clock]);
  const own = useRef<HTMLElement | null>(null);
  // Once shown, the hint counts as seen when the person puts it away by any means: a press anywhere else, such as on
  // the map or a tool, or a key. It never returns for them after that.
  const visible = !done && due;
  // Escape puts the hint away before it does anything else on the map.
  useEscapeLayer(visible, () => setDone(true));
  useEffect(() => {
    if (!visible) {
      return undefined;
    }
    const away = (event: Event): void => {
      if (event.target instanceof Node && own.current?.contains(event.target) === true) {
        return;
      }
      if (event instanceof KeyboardEvent && ["Shift", "Alt", "Control", "Meta", "Escape"].includes(event.key)) {
        return;
      }
      setDone(true);
    };
    const options = { capture: true, passive: true } as const;
    globalThis.addEventListener("pointerdown", away, options);
    globalThis.addEventListener("keydown", away, options);
    return () => {
      globalThis.removeEventListener("pointerdown", away, options);
      globalThis.removeEventListener("keydown", away, options);
    };
  }, [visible, setDone]);
  if (!visible) {
    return null;
  }
  return (
    <section
      ref={own}
      aria-label={t("help.first.label")}
      data-first-hint=""
      className="pointer-events-none absolute start-2 top-2 z-10 flex w-72 select-none max-w-[calc(100%-1rem)] flex-col gap-2 rounded-[12px] border border-border bg-card p-3 text-ui text-foreground shadow-[0_18px_40px_-24px_rgb(0_0_0/0.55)]"
    >
      {/* A small notch on the side of the rail, so the note reads as being about it. */}
      <span aria-hidden className="absolute -start-[5px] top-4 size-2.5 rotate-45 border-b border-s border-border bg-card" />
      <h2 className="font-medium">{t("help.first.label")}</h2>
      <p className="text-text-secondary">{t("help.first.body")}</p>
      {/* Only the buttons take the pointer: a drag that starts over the note still reaches the map below. */}
      <div className="pointer-events-auto flex items-center justify-end gap-1 self-end">
        <button
          type="button"
          onClick={() => globalThis.dispatchEvent(new Event(OPEN_SHORTCUTS))}
          className="inline-flex h-7 items-center gap-1.5 rounded-[7px] px-2 text-caption text-text-secondary outline-none hover:bg-glass-hover hover:text-foreground focus-visible:ring-2 focus-visible:ring-ring"
        >
          <Keyboard aria-hidden className="size-3.5" />
          {t("help.first.keys")}
          <Kbd className="py-0 leading-4">?</Kbd>
        </button>
        <button
          type="button"
          onClick={() => setDone(true)}
          className="inline-flex h-7 items-center rounded-[7px] border border-border px-2.5 text-caption font-medium text-foreground outline-none hover:bg-glass-hover focus-visible:ring-2 focus-visible:ring-ring"
        >
          {t("help.first.dismiss")}
        </button>
      </div>
    </section>
  );
}
