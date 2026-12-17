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
 * The entry of the "scope-leak" fixture: a module that uses `hidden`, `block` and `md:hidden`, the first of which the
 * shell uses too, together with a flex row from the md breakpoint on.
 *
 * @packageDocumentation
 */

import "./module.css";

/** The classes of the module's element in the browser test. */
export const CLASSES = "hidden block md:hidden";

export default { id: "fixture.scope-leak", views: [], classes: CLASSES };
