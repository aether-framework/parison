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
 * The tool that places characters and archetype instances on a map.
 *
 * @remarks
 * A click, or Enter at the keyboard cursor, places a character marker there and selects it, so the inspector asks who
 * stands there. The tool stays chosen for the next one; with Shift held the new marker joins the ones placed before
 * in the selection. Escape leaves the tool. A press that turned into a drag places nothing. The right button never
 * reaches a tool: it always moves the map.
 *
 * @packageDocumentation
 */

import type { MapInputEvent, MapToolActions, MapToolImplementation, MapPainter, ObjectRef, WorldPoint } from "@parison-api/core.map";

import { mapMessages } from "../messages.ts";
import { PLACEMENT_KIND } from "../model/whereabouts.ts";

/** What the place tool remembers. */
export interface PlaceState {
  /** Where the pointer or the keyboard cursor is, or `null` off the map. */
  readonly hover: WorldPoint | null;
  /** The markers placed and selected since the last placement without Shift. */
  readonly placed: readonly ObjectRef[];
}

/** The state the tool starts with. */
export const PLACE_START: PlaceState = { hover: null, placed: [] };

/**
 * Places a marker and selects it.
 *
 * @param event - the click or Enter
 * @param state - the state
 * @param actions - the map's actions
 * @returns the next state
 */
function place(event: MapInputEvent, state: PlaceState, actions: MapToolActions): PlaceState {
  if (event.point === null) return state;
  const created = actions.createObject(PLACEMENT_KIND, { shape: "point", at: event.point });
  if (!created.ok) {
    actions.setStatus(created.refusal);
    return state;
  }
  const placed = event.modifiers.shift ? [...state.placed, created.value] : [created.value];
  actions.select(placed);
  actions.setStatus(mapMessages.translate(event.modifiers.shift ? "place.added" : "place.placed"));
  return { hover: event.point, placed };
}

/** The place tool. */
export const placeTool: MapToolImplementation<PlaceState> = {
  init: () => PLACE_START,
  onInput(event, state, actions) {
    switch (event.kind) {
      case "hover":
        return event.point === null ? state : { ...state, hover: event.point };
      case "leave":
        return state.hover === null ? state : { ...state, hover: null };
      case "release":
        return event.moved ? state : place(event, state, actions);
      case "apply":
        return place(event, state, actions);
      case "cancel":
        actions.setStatus(null);
        actions.finish();
        return PLACE_START;
      default:
        return state;
    }
  },
  drawPreview(painter: MapPainter, state: PlaceState) {
    if (state.hover === null) return;
    painter.circle(state.hover, 6, { stroke: "accent", fill: "paper", lineWidth: 2, description: mapMessages.translate("place.preview") });
  },
  describe: (state) => (state.hover === null ? null : mapMessages.translate("place.hover")),
};
