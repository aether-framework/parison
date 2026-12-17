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
 * What lies over an embedded stage that a shot leads: the edge of the game's picture, the way back to the scene and the
 * switch that plays camera moves for a person who asked for less motion.
 *
 * @packageDocumentation
 */

import { Button, Checkbox } from "@parison/ui";
import { LocateFixed } from "lucide-react";
import { useId, useSyncExternalStore } from "react";
import type { ReactElement } from "react";

import { messages } from "../../messages.ts";
import type { CameraLead } from "./cameraLead.ts";

/** The properties of {@link CameraPlate}. */
export interface CameraPlateProps {
  /** Who leads the camera. */
  readonly lead: CameraLead;
}

/**
 * Dims what lies around the game's picture.
 *
 * @param props - who leads the camera
 * @returns the plate, or `null` while no picture is shown
 */
export function CameraPlate(props: CameraPlateProps): ReactElement | null {
  const { picture } = useSyncExternalStore(props.lead.subscribe, props.lead.state);
  if (picture === null) {
    return null;
  }
  return (
    <div aria-hidden className="pointer-events-none absolute inset-0 overflow-hidden" data-stage-plate>
      <div
        className="absolute top-1/2 left-1/2 -translate-x-1/2 -translate-y-1/2 shadow-[0_0_0_200vmax_rgb(0_0_0/0.6)] outline outline-transparent"
        style={{ width: picture.width, height: picture.height }}
      />
    </div>
  );
}

/** The properties of {@link CameraControls}. */
export interface CameraControlsProps {
  /** Who leads the camera. */
  readonly lead: CameraLead;
  /** The words of the way back, or `undefined` for the stage's own. */
  readonly label: string | undefined;
  /** Whether the person asked for less motion. */
  readonly less: boolean;
  /** Whether camera moves are played all the same. */
  readonly plays: boolean;
  /**
   * Hears whether camera moves are to be played.
   *
   * @param plays - whether they are
   */
  readonly onPlays: (plays: boolean) => void;
  /** Called after the person gave the camera back with the button, which is then gone and needs no focus. */
  readonly onReturned: () => void;
}

/**
 * The way back to the scene and the switch of camera moves, beside the stage and not inside it, so that pressing them
 * never counts as moving the map.
 *
 * @param props - the lead, the words and the switch
 * @returns the controls
 */
export function CameraControls(props: CameraControlsProps): ReactElement {
  const { lead, label, less, plays, onPlays, onReturned } = props;
  const t = messages.useT();
  const id = useId();
  const away = useSyncExternalStore(lead.subscribe, lead.state).by === "person";
  return (
    <div className="pointer-events-none absolute inset-x-2 bottom-2 flex flex-wrap-reverse items-end justify-between gap-2">
      <div role="status" className="sr-only">
        {away ? t("extend.stage.yours") : null}
      </div>
      {less ? (
        <div className="pointer-events-auto flex min-h-8 items-center gap-2 rounded-md border border-border bg-card px-2 text-ui text-foreground">
          <Checkbox id={id} checked={plays} onCheckedChange={onPlays} />
          <label htmlFor={id}>{t("extend.stage.playMoves")}</label>
        </div>
      ) : null}
      {away ? (
        <div className="pointer-events-auto ml-auto max-w-full rounded-md bg-card">
          <Button
            variant="secondary"
            size="sm"
            className="max-w-full"
            onClick={() => {
              lead.returnToShot();
              onReturned();
            }}
          >
            <LocateFixed aria-hidden className="size-4 shrink-0" />
            <span className="truncate">{label ?? t("extend.stage.backToShot")}</span>
          </Button>
        </div>
      ) : null}
    </div>
  );
}
