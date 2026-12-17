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
 * The tool that moves the stops of the characters' schedules on the map.
 *
 * @remarks
 * The overlay of characters shows where each character stops on the open map. Pressing on a stop and dragging it
 * onto an object points the stop at that object; dropping it on open ground first puts a stop spot there. The move
 * is written to the character's own document, as one step of its history. Escape during the drag puts the stop
 * back and writes nothing; Escape otherwise leaves the tool. A stop the character takes from an archetype or reuses
 * from another character is refused with the name of the document to change instead. The right button never
 * reaches a tool: it always moves the map.
 *
 * @packageDocumentation
 */

import type { MapInputEvent, MapPainter, MapToolActions, MapToolImplementation, WorldPoint } from "@parison-api/core.map";

import { mapMessages } from "../messages.ts";
import { markerAt } from "../model/stops.ts";
import type { StopMarker } from "../model/stops.ts";
import { store } from "../model/store.ts";
import type { MapCharactersStore } from "../model/store.ts";
import { SPOT_KIND } from "../model/whereabouts.ts";

/** What the stop tool remembers. */
export interface StopToolState {
  /** Where the pointer or the keyboard cursor is, or `null` off the map. */
  readonly hover: WorldPoint | null;
  /** The stop being dragged and where it is now, or `null`. */
  readonly drag: { readonly marker: StopMarker; readonly at: WorldPoint } | null;
}

/** The state the tool starts with. */
export const STOP_START: StopToolState = { hover: null, drag: null };

/**
 * Says what the person can do with the stop under a point.
 *
 * @param marker - the stop, or `null`
 * @param shared - the shared state
 * @returns the words
 */
function hint(marker: StopMarker | null, shared: MapCharactersStore): string {
  if (marker !== null) return mapMessages.translate("stops.grab", { name: marker.name });
  return mapMessages.translate(shared.get().markers.length === 0 ? "stops.none" : "stops.idle");
}

/**
 * Starts dragging the stop under the press, or says why it cannot move.
 *
 * @param point - where the press was
 * @param state - the state
 * @param actions - the map's actions
 * @param shared - the shared state
 * @returns the next state
 */
function grab(point: WorldPoint, state: StopToolState, actions: MapToolActions, shared: MapCharactersStore): StopToolState {
  const marker = markerAt(shared.get().markers, point);
  if (marker === null) {
    actions.setStatus(hint(null, shared));
    return state;
  }
  if (marker.home === null) {
    actions.setStatus(mapMessages.translate("stops.unknown"));
    return state;
  }
  if (marker.home.kind === "elsewhere") {
    actions.setStatus(mapMessages.translate("stops.elsewhere", { owner: marker.home.owner }));
    return state;
  }
  actions.setStatus(mapMessages.translate("stops.dragging", { name: marker.name }));
  return { hover: point, drag: { marker, at: point } };
}

/**
 * Drops the dragged stop: onto the topmost object under the point, or onto a new spot on open ground, and queues the
 * move for the writer.
 *
 * @param point - where the stop was dropped
 * @param drag - the drag
 * @param actions - the map's actions
 * @param shared - the shared state
 */
function drop(point: WorldPoint, drag: NonNullable<StopToolState["drag"]>, actions: MapToolActions, shared: MapCharactersStore): void {
  const { marker } = drag;
  const { map, project, moves } = shared.get();
  if (marker.home?.kind !== "own" || map === null) return;
  const home = marker.home;
  let object = actions.objectsAt(point)[0]?.ref.id ?? null;
  if (object === null) {
    const spot = actions.createObject(SPOT_KIND, { shape: "point", at: point }, { name: mapMessages.translate("stops.spot", { name: marker.name }) });
    if (!spot.ok) {
      actions.setStatus(mapMessages.translate("stops.failed", { reason: spot.refusal }));
      return;
    }
    object = spot.value.id;
  }
  // The marker stands at the old place until the last move of the stop is saved.
  const waiting = moves.findLast((each) => each.character === marker.character && each.stop === marker.stop);
  if (`${map}#${object}` === (waiting === undefined ? marker.place : `${waiting.map}#${waiting.object}`)) {
    actions.setStatus(mapMessages.translate("stops.same"));
    return;
  }
  const move = { character: marker.character, name: marker.name, plan: home.plan, stop: marker.stop, before: home.stop, map, object, ...(project === null ? {} : { project }) };
  shared.update((state) => ({ ...state, moves: [...state.moves, move] }));
  actions.setStatus(mapMessages.translate("stops.moved", { name: marker.name }));
}

/**
 * Makes the stop tool over a shared state.
 *
 * @param shared - the shared state the overlay fills and the writer empties
 * @returns the tool
 */
export function stopToolOver(shared: MapCharactersStore): MapToolImplementation<StopToolState> {
  return {
    init: () => STOP_START,
    onInput(event: MapInputEvent, state: StopToolState, actions: MapToolActions): StopToolState {
      switch (event.kind) {
        case "hover":
          return event.point === null ? state : { ...state, hover: event.point };
        case "leave":
          return state.hover === null ? state : { ...state, hover: null };
        case "press":
          return event.point === null ? state : grab(event.point, state, actions, shared);
        case "drag":
          return state.drag === null || event.point === null ? state : { hover: event.point, drag: { ...state.drag, at: event.point } };
        case "release":
          if (state.drag === null) return state;
          if (event.moved && event.point !== null) drop(event.point, state.drag, actions, shared);
          else actions.setStatus(null);
          return { hover: event.point ?? state.hover, drag: null };
        case "cancel":
          actions.setStatus(null);
          if (state.drag !== null) return { ...state, drag: null };
          actions.finish();
          return STOP_START;
        default:
          return state;
      }
    },
    drawPreview(painter: MapPainter, state: StopToolState) {
      if (state.drag === null) return;
      const description = mapMessages.translate("stops.ghost", { name: state.drag.marker.name });
      painter.path([state.drag.marker.point, state.drag.at], { stroke: "accent", dashed: true, lineWidth: 2, description });
      painter.circle(state.drag.at, 7, { stroke: "accent", fill: "paper", lineWidth: 2, description });
    },
    describe(state: StopToolState) {
      if (state.drag !== null) return mapMessages.translate("stops.dragging", { name: state.drag.marker.name });
      return state.hover === null ? null : hint(markerAt(shared.get().markers, state.hover), shared);
    },
  };
}

/** The stop tool over the store the map's contributions share. */
export const stopTool: MapToolImplementation<StopToolState> = stopToolOver(store);
