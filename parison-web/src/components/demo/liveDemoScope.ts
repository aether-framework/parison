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
 * Whether a screen renders inside a live demo, for the few real screens that act on the page around them as they
 * open.
 *
 * @packageDocumentation
 */

import { createContext, useContext } from "react";

/** `true` inside the frame of a live demo; outside every demo it is `false`. */
export const LiveDemoScope = createContext<boolean>(false);

/**
 * Tells whether the screen renders inside a live demo.
 *
 * @remarks
 * A demo renders a real screen on the real page, inside the page's own router and browser session. A screen that
 * reads the page's address or the browser session when it opens, and acts on what it finds there (such as carrying
 * on an action after the person confirmed who they are through a provider), leaves that to the real screen when it
 * renders in a demo: the demo's copy neither reads nor changes the address or the session.
 *
 * @example
 * ```tsx
 * const inDemo = useInLiveDemo();
 * useEffect(() => {
 *   if (!inDemo) {
 *     readWhatTheAddressSays();
 *   }
 * }, [inDemo]);
 * ```
 *
 * @returns whether the screen renders inside a live demo
 */
export function useInLiveDemo(): boolean {
  return useContext(LiveDemoScope);
}
