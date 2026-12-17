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
 * A character's portraits: one picture per expression of the project.
 *
 * @packageDocumentation
 */

import { useAssetActions, useAssetBitmaps } from "@parison/module-sdk";
import { Button, IconButton, StateLabel } from "@parison/ui";
import { X } from "lucide-react";
import { useEffect, useMemo, useRef } from "react";
import type { ReactElement } from "react";

import type { AssetRefJson } from "../compose/compose.ts";

import { useExpressions } from "./data.ts";
import { studioMessages } from "./messages.ts";

/** The properties of {@link Portraits}. */
export interface PortraitsProps {
  /** The character's name. */
  readonly characterName: string;
  /** The stored portrait per expression id. */
  readonly portraits: Readonly<Record<string, AssetRefJson>>;
  /**
   * Called with the one portrait the person chose or removed.
   *
   * @param expression - the expression's id
   * @param portrait - the chosen picture, or `null` when the portrait goes
   */
  readonly onChange: ((expression: string, portrait: AssetRefJson | null) => void) | undefined;
  /** Whether nothing can be changed. */
  readonly readOnly: boolean;
}

/**
 * Lists the project's expressions with the character's picture for each.
 *
 * @param props - the properties
 * @returns the section
 */
export function Portraits({ characterName, portraits, onChange, readOnly }: PortraitsProps): ReactElement {
  const t = studioMessages.useT();
  const expressions = useExpressions();
  const { pickAsset } = useAssetActions();
  const refs = useMemo(() => expressions.map((expression) => (Object.hasOwn(portraits, expression.id) ? (portraits[expression.id] ?? null) : null)), [expressions, portraits]);
  const bitmaps = useAssetBitmaps(refs, { preview: 64 });
  const choose = async (id: string, name: string): Promise<void> => {
    const picked = await pickAsset({ kind: "image", title: t("portraits.pickTitle", { name: characterName, expression: name }) });
    if (picked !== null) onChange?.(id, picked);
  };
  return (
    <section className="flex flex-col gap-3">
      <h3 className="text-heading text-foreground">{t("portraits.title")}</h3>
      {expressions.length === 0 ? (
        <p className="text-ui text-text-secondary">{t("portraits.none")}</p>
      ) : (
        <ul className="grid gap-3 sm:grid-cols-2 xl:grid-cols-3">
          {expressions.map((expression, at) => {
            const ref = refs[at] ?? null;
            const state = ref === null ? undefined : bitmaps.get(ref);
            return (
              <li key={expression.id} className="flex items-center gap-3">
                <div className="flex size-16 shrink-0 items-center justify-center overflow-hidden rounded-lg border border-border">
                  {state?.status === "available" ? <Thumbnail bitmap={state.bitmap} /> : null}
                </div>
                <div className="flex min-w-0 flex-1 flex-col gap-1">
                  <span className="text-ui truncate text-foreground">{expression.name}</span>
                  {ref === null || (state !== undefined && state.status !== "loading" && state.status !== "available") ? (
                    <StateLabel state="missing" label={t("portraits.missing")} />
                  ) : null}
                  {readOnly ? null : (
                    <div className="flex items-center gap-1">
                      <Button variant="tertiary" size="sm" onClick={() => void choose(expression.id, expression.name)}>
                        {ref === null ? t("portraits.choose") : t("portraits.replace")}
                      </Button>
                      {ref === null ? null : <IconButton label={t("portraits.remove", { expression: expression.name })} icon={<X />} onClick={() => onChange?.(expression.id, null)} />}
                    </div>
                  )}
                </div>
              </li>
            );
          })}
        </ul>
      )}
    </section>
  );
}

/** The properties of {@link Thumbnail}. */
interface ThumbnailProps {
  /** The decoded preview. */
  readonly bitmap: ImageBitmap;
}

/**
 * Draws a decoded preview, keeping hard pixel edges.
 *
 * @param props - the properties
 * @returns the canvas
 */
function Thumbnail({ bitmap }: ThumbnailProps): ReactElement {
  const ref = useRef<HTMLCanvasElement | null>(null);
  useEffect(() => {
    const context = ref.current?.getContext("2d") ?? null;
    if (context === null) return;
    context.clearRect(0, 0, bitmap.width, bitmap.height);
    context.drawImage(bitmap, 0, 0);
  }, [bitmap]);
  return <canvas ref={ref} width={bitmap.width} height={bitmap.height} aria-hidden className="max-h-full max-w-full [image-rendering:pixelated]" />;
}
