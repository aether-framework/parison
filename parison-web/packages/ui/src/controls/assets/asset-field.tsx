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
 * A field that holds a file of the project: its name, the shell's picker, the way to empty it, and a player when the
 * file is a sound.
 *
 * @packageDocumentation
 */

import type { ReactElement } from "react";
import { FileSearch, X } from "lucide-react";
import { useAsset, useAssetActions, useAssetSound, type AssetRef, type PickAssetOptions } from "@parison/module-sdk";

import { Button } from "../button.tsx";
import { IconButton } from "../icon-button.tsx";
import { cn } from "../../lib/cn.ts";
import { AssetNote, SoundPlayer } from "./sound-player.tsx";
import { useAssetStrings } from "./strings.ts";

/**
 * The properties of {@link AssetField}.
 *
 * @category Controls
 */
export interface AssetFieldProps {
  /** The file, or `null` when none is chosen. */
  readonly value: AssetRef | null;
  /**
   * Called with the file the person chose, or `null` when they removed it.
   *
   * @param value - the new file
   */
  readonly onChange: (value: AssetRef | null) => void;
  /** What the field is called, already translated; it names the buttons and the picker. */
  readonly label: string;
  /**
   * Which files may be chosen.
   *
   * @defaultValue `"any"`
   */
  readonly kind?: PickAssetOptions["kind"];
  /** The id of the choose button, which a visible label points at. */
  readonly id?: string;
  /** The ids of the texts describing the field. */
  readonly describedBy?: string;
  /**
   * Whether the value has a problem.
   *
   * @defaultValue `false`
   */
  readonly invalid?: boolean;
  /**
   * Whether the file cannot be changed here; a sound can still be heard.
   *
   * @defaultValue `false`
   */
  readonly readOnly?: boolean;
}

/**
 * Lets a person choose a file of the project and, for a sound, hear it in place.
 *
 * @remarks
 * The picker is the shell's, with its folders, search and upload. A file that was deleted or hidden keeps its
 * reference and says so; only the person empties or changes the field. It works where the file hooks work, in a module
 * view or a contribution.
 *
 * @example
 * ```tsx
 * <AssetField kind="sound" label={t("music")} value={step.file} onChange={(file) => change({ ...step, file })} />
 * ```
 *
 * @param props - the file and what changing it does
 * @returns the field
 * @category Controls
 */
export function AssetField({ value, onChange, label, kind = "any", id, describedBy, invalid = false, readOnly = false }: AssetFieldProps): ReactElement {
  const t = useAssetStrings();
  const { pickAsset } = useAssetActions();
  const file = useAsset(value);
  const sound = useAssetSound(value);
  const choose = async (): Promise<void> => {
    const picked = await pickAsset({ kind, title: t("choose", { field: label }), current: value });
    if (picked !== null) {
      onChange(picked);
    }
  };
  const name = value === null ? t("none") : file.status === "available" ? file.asset.name : file.status === "loading" ? t("loading") : null;
  const wrongKind = file.status === "available" && ((kind === "sound" && !file.asset.sound) || (kind === "image" && !file.asset.image));
  const plays = sound.state === "ready" && file.status === "available" && file.asset.sound;
  return (
    <div className="flex min-w-0 flex-col gap-1.5">
      <div className="flex min-w-0 items-center gap-1">
        <Button
          type="button"
          variant="secondary"
          id={id}
          aria-label={name === null ? t("choose", { field: label }) : `${t("choose", { field: label })}: ${name}`}
          aria-describedby={describedBy}
          aria-invalid={invalid || undefined}
          disabled={readOnly}
          onClick={() => void choose()}
          className="min-w-0 flex-1 justify-start"
        >
          <FileSearch aria-hidden />
          <span className={cn("truncate", value === null && "font-normal text-muted-foreground")} title={file.status === "available" ? file.asset.name : undefined}>
            {name ?? t("choose", { field: label })}
          </span>
        </Button>
        {value !== null && !readOnly ? <IconButton size="default" label={t("clear", { field: label })} icon={<X />} tooltip onClick={() => onChange(null)} /> : null}
      </div>
      {value !== null && file.status === "not-available" ? <AssetNote text={t("missing")} /> : null}
      {sound.state === "failed" ? <AssetNote text={t("listFailed")} onRetry={sound.retry} /> : null}
      {wrongKind ? <AssetNote text={t(kind === "sound" ? "unreadable" : "notAnImage")} /> : null}
      {plays ? <SoundPlayer sound={sound} /> : null}
    </div>
  );
}
