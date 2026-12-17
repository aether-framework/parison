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
 * The rig documents and the checks of how characters look: whether a rig's animations, bodies, parts and rules name
 * what the rig has, whether a look and its variants dress from what their rig offers, and whether every expression
 * of the cast has a portrait.
 *
 * <p>Drawing itself - the layers of a look, the variant of the day and the baked sheet of an export - lives in the
 * module's API, so that exporters can use it too.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
package de.splatgames.parison.npc.appearance;
