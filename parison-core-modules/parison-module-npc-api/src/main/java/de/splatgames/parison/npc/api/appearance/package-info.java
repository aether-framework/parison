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
 * How characters look: layered and sheet looks, the variants characters take on, and how a look is drawn.
 *
 * <p>A {@link de.splatgames.parison.npc.api.appearance.Look} is dressed from a rig's parts or drawn as one sheet, and
 * recolors the rig's palettes with ramps. {@link de.splatgames.parison.npc.api.appearance.VariantChoice} picks the
 * variant of a game day, stable for a character and a day;
 * {@link de.splatgames.parison.npc.api.appearance.Composition} merges it into the look and lists the layers to draw;
 * {@link de.splatgames.parison.npc.api.appearance.Bake} lays them into one sheet for an export, without storing it.
 * The browser's preview follows the same rules.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
package de.splatgames.parison.npc.api.appearance;
