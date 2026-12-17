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
 * What a scene, a conversation or an item changes in the game: changes of flags, variables, inputs, the time and
 * facts of other modules, and a moment of the game they are applied to.
 *
 * <p>A change is data: a document stores it, and nothing changes until somebody applies it to a
 * {@link de.splatgames.parison.world.api.effect.WorldMoment}. What a moment does not know it says, so a module never
 * has to guess.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
package de.splatgames.parison.world.api.effect;
