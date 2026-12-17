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
 * The map stage other modules embed (`core.map/stage@1`): a map drawn read only by the map's own renderer, in another
 * module's view, with that module's live drawing on top.
 *
 * @remarks
 * The stage reads the map's head, then only the chunks and object buckets of the area in view, and reads again when
 * the map's version rises, behind the picture it shows; it never opens the map for editing. It stops drawing while it
 * is scrolled out of view. Its camera follows `camera`; with `interactive` it can be moved (`pan`) or a cell picked
 * (`pick`), by pointer and by keyboard. The embedder's `drawLive` runs every frame while the stage shows and `playing`
 * is not `false`; the SDK reports a throw there against the embedder.
 *
 * @packageDocumentation
 */

import { Loading } from "@parison/ui";
import type { ReactElement } from "react";

import type { MapStageProps } from "../api.ts";
import { messages } from "../messages.ts";
import { StageCanvas } from "./stage/StageCanvas.tsx";
import { useStageHead } from "./stage/useStageHead.ts";

/** The stage's height when the embedder gives none, in CSS pixels. */
const DEFAULT_HEIGHT = 320;

/**
 * The map stage other modules embed.
 *
 * @param props - the map, its camera and layers, the overlays to show, what the person may do, and the embedder's
 *   drawing
 * @returns the stage
 */
export function MapStageEmbed(props: MapStageProps): ReactElement {
  const t = messages.useT();
  const head = useStageHead(props.map);
  const height = typeof props.height === "number" && props.height > 0 ? props.height : DEFAULT_HEIGHT;
  return (
    <div className="relative w-full overflow-hidden rounded-[10px] border border-border bg-muted" style={{ height }} data-map-stage={props.map}>
      {head === "loading" ? (
        <div className="flex size-full items-center justify-center" aria-busy="true" aria-label={t("extend.stage.loading")}>
          <Loading />
        </div>
      ) : head === "missing" || head === "failed" ? (
        <p className="flex size-full items-center justify-center px-4 text-center text-ui text-text-secondary">{head === "missing" ? t("extend.stage.missing") : t("extend.stage.failed")}</p>
      ) : (
        <StageCanvas key={props.map} revision={head} props={props} />
      )}
    </div>
  );
}
