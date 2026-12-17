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
 * The entry of the "bad-react" fixture.
 *
 * @packageDocumentation
 */

import { useState } from "react";

/**
 * Reads React state; enough to pull React into the bundle.
 *
 * @returns the state
 */
export function useCounter(): number {
  return useState(0)[0];
}

export default { id: "fixture.bad-react", views: [], useCounter };
