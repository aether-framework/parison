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
 * An object of a map as the map hands it to other modules.
 *
 * @packageDocumentation
 */

import type { WorldPoint } from "../render/paintTypes.ts";
import type { MapObjectShape } from "../service/mapsTypes.ts";

/**
 * An object of a map, by the stable ids of its object layer and of itself.
 *
 * @remarks
 * Stable ids never change while the object exists, unlike the Tiled id a map file gives it. A module keeps a
 * reference to an object as a `LocationRef`, which adds the map.
 */
export interface ObjectRef {
  /** The stable id of the object layer. */
  readonly layerId: string;
  /** The object's stable id, unique in its layer. */
  readonly id: string;
}

/**
 * An object of the map as a contribution sees it: read only, with its properties as text.
 *
 * @remarks
 * Points, sizes and positions are in the map's object space, the space Tiled stores objects in: map pixels on
 * orthogonal maps, Tiled's projected space on isometric ones. Change an object through the actions a slot passes,
 * never by keeping this value and editing it.
 */
export interface ObjectView {
  /** The object. */
  readonly ref: ObjectRef;
  /** The id of the object kind it is of (`<module id>:<name>`), or `null` when no contributed kind claims its class. */
  readonly kind: string | null;
  /** Its class, as Tiled writes it in `type`; empty without one. */
  readonly className: string;
  /** Its name; empty without one. */
  readonly name: string;
  /** Its shape. */
  readonly shape: MapObjectShape | "tile";
  /** Its position across. */
  readonly x: number;
  /** Its position down. */
  readonly y: number;
  /** Its width; 0 for points. */
  readonly width: number;
  /** Its height; 0 for points. */
  readonly height: number;
  /** Its rotation in degrees, clockwise. */
  readonly rotation: number;
  /** The points of a polygon or polyline, relative to its position; empty for other shapes. */
  readonly points: readonly WorldPoint[];
  /** Its properties with a plain value, by name, as Tiled writes the value in text. */
  readonly properties: Readonly<Record<string, string>>;
}
