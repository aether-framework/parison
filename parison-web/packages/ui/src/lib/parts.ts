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
 * The parts of the kit's compound components: menus, popovers and tabs.
 *
 * @packageDocumentation
 */

import type { ReactElement } from "react";

/**
 * A part of a compound component: a component taking the properties of the Radix part it wraps, named for React's
 * developer tools.
 *
 * @typeParam P - the properties
 */
export type Part<P> = ((props: P) => ReactElement) & {
  /** The part's name in React's developer tools and warnings, such as `Tabs.Trigger`. */
  displayName?: string;
};

/**
 * Names a part for React's developer tools.
 *
 * @typeParam P - the part's properties
 * @param name - the name, such as `DropdownMenu.Item`
 * @param component - the part
 * @returns the part, named
 */
export function named<P>(name: string, component: (props: P) => ReactElement): Part<P> {
  const part: Part<P> = component;
  part.displayName = name;
  return part;
}
