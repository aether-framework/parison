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
 * The extension API of the host fixture: the types of the slot it opens, and nothing else.
 *
 * @packageDocumentation
 */

import type { ComponentType } from "react";

/** What a badge component receives. */
export interface BadgeProps {
  /** The text the host shows beside the badge. */
  readonly label: string;
}

/** What a contributor gives the badges slot. */
export interface Badge {
  /** The accessible name of the badge, a key in the contributor's messages. */
  readonly title: string;
  /** Loads the component that draws the badge. */
  readonly load: () => Promise<ComponentType<BadgeProps>>;
}

declare module "@parison/module-sdk" {
  interface SlotTypes {
    "fixture.host/badges@1": Badge;
  }
}
