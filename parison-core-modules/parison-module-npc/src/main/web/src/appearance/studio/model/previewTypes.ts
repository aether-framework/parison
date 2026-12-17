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
 * The shape of a frame the appearance studio's preview shows. Types only, so other modules can name it through the
 * Characters module's API without pulling in its code.
 *
 * @packageDocumentation
 */

import type { FrameRect } from "../../compose/types.ts";

/** One frame of an animation in one direction. */
export interface PreviewFrame {
  /** The frame's number within the animation, from 0. */
  readonly index: number;
  /** Where the frame lies on a sheet. */
  readonly rect: FrameRect;
  /** How long it shows, in milliseconds. */
  readonly duration: number;
}
