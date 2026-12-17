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
 * Which of the person's tabs writes the map, for the parts of the view that offer editing.
 *
 * @packageDocumentation
 */

import { createContext, useContext } from "react";

/**
 * Which of the person's tabs writes the map, and how to make it this one.
 */
export interface MapWriter {
  /**
   * `here` when this tab writes, `otherTab` while another tab of the person does, `takingOver` while this tab takes
   * over, `opening` while a map the person just came back to is read again.
   */
  readonly writer: "here" | "otherTab" | "takingOver" | "opening";
  /**
   * Takes the map over from the tab that writes it.
   *
   * @returns a promise that settles when this tab writes
   */
  readonly editHere: () => Promise<void>;
}

/** This tab writes; the default where no map view provides the context, as in tests of single panels. */
const HERE: MapWriter = Object.freeze({ writer: "here", editHere: () => Promise.resolve() });

/** The writer of the map view's document. */
export const MapWriterContext = createContext<MapWriter>(HERE);

/**
 * Returns which of the person's tabs writes the map.
 *
 * @returns the writer
 */
export function useMapWriter(): MapWriter {
  return useContext(MapWriterContext);
}
