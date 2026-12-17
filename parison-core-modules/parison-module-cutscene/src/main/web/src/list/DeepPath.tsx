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
 * The path above a block opened on its own: the blocks and ways it lies in, and the way back out.
 *
 * @packageDocumentation
 */

import { Button } from "@parison/ui";
import { ArrowLeft, ChevronRight } from "lucide-react";
import type { ReactElement } from "react";

import type { SceneStepJson } from "../api.ts";
import type { messages } from "../messages.ts";
import type { PathStop } from "./deep.ts";

/** The properties of {@link DeepPath}. */
export interface DeepPathProps {
  /** The blocks and ways from the top of the scene down to the block, which comes last. */
  readonly path: readonly PathStop[];
  /** Says in words what a step does. */
  readonly say: (step: SceneStepJson) => string;
  /** Says things in the person's language. */
  readonly t: ReturnType<typeof messages.useT>;
  /** Goes back out to the steps around the block. */
  readonly onBack: () => void;
}

/**
 * Names a stop on the path: the number and sentence of the block, and the way through it.
 *
 * @param stop - the stop
 * @param say - says what a step does
 * @param t - says things in the person's language
 * @returns the words
 */
export function stopName(stop: PathStop, say: DeepPathProps["say"], t: DeepPathProps["t"]): string {
  const block = `${String(stop.step.number)} ${say(stop.step.step)}`;
  const { way } = stop;
  if (way === undefined) return block;
  const named = way.answer === undefined ? (way.outcome === "then" || way.outcome === "else" || way.outcome === "inside" ? t(`way.${way.outcome}`) : t("way.other")) : t("way.answer", { number: way.answer });
  return `${block} · ${named}`;
}

/**
 * Draws the way back and the path to the block.
 *
 * @param props - the path and what to do
 * @returns the navigation
 */
export function DeepPath({ path, say, t, onBack }: DeepPathProps): ReactElement {
  return (
    <nav aria-label={t("list.where")} className="flex flex-wrap items-center gap-x-2 gap-y-1 px-2 pt-2 pb-1">
      <Button variant="tertiary" size="sm" className="-ms-1" onClick={onBack}>
        <ArrowLeft aria-hidden />
        {t("list.deepBack")}
      </Button>
      <ol className="text-caption flex min-w-0 flex-wrap items-center gap-x-1 gap-y-0.5 text-text-secondary">
        {path.map((stop, index) => (
          <li key={stop.step.step.id} className="flex min-w-0 items-center gap-1" {...(index === path.length - 1 ? { "aria-current": "location" as const } : {})}>
            {index === 0 ? null : <ChevronRight aria-hidden className="size-3.5 shrink-0" />}
            <span className={index === path.length - 1 ? "font-medium text-foreground" : undefined}>{stopName(stop, say, t)}</span>
          </li>
        ))}
      </ol>
    </nav>
  );
}
