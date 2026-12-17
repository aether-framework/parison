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
 * The worked example of the map guide for module authors: a guard patrols between two points of a map on an embedded
 * stage, among the map's trees and roofs, with a camera that follows him, a pause, a winter switch and a handle that
 * moves where he turns. It is compiled and tested with the map module, and the guide shows the region between the
 * markers word for word; the guide's version imports the stage's types from `@parison-api/core.map`.
 *
 * @packageDocumentation
 */

import { defineMessages, ProvidedOutlet, useAssetBitmap } from "@parison/module-sdk";
import type { AssetRef } from "@parison/module-sdk";
import { Button } from "@parison/ui";
import { useCallback, useRef, useState } from "react";
import type { ReactElement } from "react";

import type { StageFigure, StageFrame, StageMark, StageMarkEvent, StageShot, WorldPoint } from "../../api.ts";

// #region patrol-scene
/** The example's words; a real module keeps them with its other messages. */
const patrolMessages = defineMessages(
  {
    en: { stage: "Patrol of {{name}}", turn: "{{name}} turns here", follow: "Follow {{name}}", pause: "Pause", play: "Play", winter: "Winter" },
    de: { stage: "Runde von {{name}}", turn: "{{name}} kehrt hier um", follow: "{{name}} folgen", pause: "Anhalten", play: "Abspielen", winter: "Winter" },
    ja: { stage: "{{name}}の巡回", turn: "{{name}}はここで引き返す", follow: "{{name}}を追う", pause: "一時停止", play: "再生", winter: "冬" },
  },
  { namespace: "acme.guards/patrol" },
);

/** How long the guard takes from one end of his patrol to the other, in milliseconds. */
const LEG_MS = 4000;

/** Properties of {@link PatrolScene}. */
export interface PatrolSceneProps {
  /** The map's document id. */
  readonly map: string;
  /** The guard's name, such as "Bram". */
  readonly name: string;
  /** His picture, one frame of 16 by 32 pixels, or `null` for a dot with his name. */
  readonly sheet: AssetRef | null;
  /** Where he starts, in world pixels. */
  readonly from: WorldPoint;
  /** Where he turns at first, in world pixels. */
  readonly to: WorldPoint;
}

/**
 * Shows a guard walking between two points: covered by what stands in front of him, followed by the camera until the
 * person moves the map, and turning where the person drags the handle. Nothing of it is written to the map.
 *
 * @param props - the scene's properties
 * @returns the scene
 */
export function PatrolScene(props: PatrolSceneProps): ReactElement {
  const { map, name, from } = props;
  const t = patrolMessages.useT();
  const bitmap = useAssetBitmap(props.sheet);
  const [to, setTo] = useState(props.to);
  const [playing, setPlaying] = useState(true);
  const [winter, setWinter] = useState(false);
  // The scene's own clock: it starts with the first frame and stands still while paused, so the guard stands where he was.
  const clock = useRef<{ start: number | null; stopped: number | null }>({ start: null, stopped: null });

  const togglePlaying = (): void => {
    const now = performance.now();
    const { stopped } = clock.current;
    const start = clock.current.start ?? now;
    clock.current = stopped === null ? { start, stopped: now } : { start: start + now - stopped, stopped: null };
    setPlaying(stopped !== null);
  };

  /** Where his feet are at a wall time: there and back again, one leg after the other. */
  const footAt = useCallback(
    (wall: number): WorldPoint => {
      clock.current.start ??= wall;
      const leg = ((clock.current.stopped ?? wall) - clock.current.start) / LEG_MS;
      const along = leg % 2 < 1 ? leg % 1 : 1 - (leg % 1);
      return { x: from.x + (to.x - from.x) * along, y: from.y + (to.y - from.y) * along };
    },
    [from, to],
  );
  const figures = useCallback(
    ({ time }: StageFrame): readonly StageFigure[] => [{ id: "guard", name, foot: footAt(time), image: bitmap, frame: { x: 0, y: 0, width: 16, height: 32 } }],
    [footAt, name, bitmap],
  );
  const shot = useCallback(({ time }: StageFrame): StageShot => ({ center: footAt(time), frame: { width: 320, height: 180 } }), [footAt]);
  const marks: readonly StageMark[] = [{ id: "turn", at: to, label: t("turn", { name }), movable: true, snap: "cell" }];
  const onMark = (event: StageMarkEvent): void => {
    // Only a drop is kept; a move shows on the stage by itself, and a cancel leaves the handle where it was.
    if (event.type === "drop") setTo(event.to.at);
  };

  return (
    <section className="flex flex-col gap-2">
      <div className="flex gap-2">
        <Button variant="secondary" size="sm" onClick={togglePlaying}>
          {playing ? t("pause") : t("play")}
        </Button>
        <Button variant="secondary" size="sm" aria-pressed={winter} onClick={() => setWinter(!winter)}>
          {t("winter")}
        </Button>
      </div>
      <ProvidedOutlet
        slot="core.map/stage@1"
        props={{
          map,
          label: t("stage", { name }),
          interactive: "pan",
          height: 240,
          playing,
          figures,
          shot,
          shotLabel: t("follow", { name }),
          state: { variant: { season: winter ? "winter" : "summer" } },
          marks,
          onMark,
        }}
      />
    </section>
  );
}
// #endregion patrol-scene
