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
 * The few shapes of the Map module's slots the world uses, written here by their structure so the world builds
 * without the Map module: the place field it embeds, and the view setting and status item it adds to the map editor.
 *
 * @packageDocumentation
 */

import type { ProvidedComponent, SlotComponent } from "@parison/module-sdk";

/** A place on a map: an object of a map document. */
export interface LocationRef {
  /** The map document. */
  readonly map: {
    /** The map document's id. */
    readonly document: string;
  };
  /** The object's id on that map. */
  readonly object: string;
}

/** The properties of the Map module's place field. */
export interface LocationFieldProps {
  /** The place, or `null`. */
  readonly value: LocationRef | null;
  /** Called with the place the person chose, or `null` when they cleared it. */
  readonly onChange: (value: LocationRef | null) => void;
  /** The field's name. */
  readonly label: string;
  /** Whether the field is disabled. */
  readonly disabled?: boolean;
  /** The maps near the field's subject, most relevant first; the picker opens on the first one while the field is empty. */
  readonly nearMaps?: readonly string[];
}

/** What the map editor tells a status item about the map. */
export interface MapStatusMap {
  /** The contributor's own view settings, by the id it gave each. */
  readonly settings: Readonly<Record<string, boolean | string>>;
}

/** What a status item receives. */
export interface MapStatusProps {
  /** The map. */
  readonly map: MapStatusMap;
}

/** A switch beside the map view's own. */
export interface MapViewSwitch {
  /** Always a switch. */
  readonly kind: "switch";
  /** Its name, a key of the contributor's messages. */
  readonly title: string;
  /** The value before the person chose. */
  readonly initial: boolean;
}

/** A short fact in the map's status bar. */
export interface MapStatusItem {
  /** Loads the component. */
  readonly load: () => Promise<SlotComponent<MapStatusProps>>;
}

declare module "@parison/module-sdk" {
  interface SlotTypes {
    /** The Map module's place field, as the world embeds it. */
    "core.map/location-field@1": ProvidedComponent<LocationFieldProps>;
    /** The map view's switches, as the world adds one. */
    "core.map/view-settings@1": MapViewSwitch;
    /** The map's status bar, as the world adds the clock. */
    "core.map/status@1": MapStatusItem;
  }
}
