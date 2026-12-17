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
 * Glazz2D's checks of characters: whether the rigs a character is drawn on fit the engine's frame size and have the
 * animations the engine plays on its own.
 *
 * <p>{@link de.splatgames.parison.glazz2d.npc.check.RigFit} knows what the engine needs and words each fault in
 * English, German and Japanese; {@link de.splatgames.parison.glazz2d.npc.check.RigFitCheck} reports the faults on the
 * characters and archetypes that name such a rig. The types refer to the Characters module's API, so only the
 * Characters integration loads them.
 *
 * <p>All types in the package are stateless or immutable and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
package de.splatgames.parison.glazz2d.npc.check;
