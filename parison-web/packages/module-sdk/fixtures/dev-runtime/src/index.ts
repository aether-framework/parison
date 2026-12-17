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
 * The entry of the "dev-runtime" fixture: it calls `jsxDEV`, which is undefined in the production shell.
 *
 * @packageDocumentation
 */

import { jsxDEV } from "react/jsx-dev-runtime";

/**
 * Renders a paragraph with the development JSX runtime.
 *
 * @returns the element
 */
export function paragraph(): unknown {
  return jsxDEV("p", {}, undefined, false, undefined, undefined);
}

export default { id: "fixture.dev-runtime", views: [], paragraph };
