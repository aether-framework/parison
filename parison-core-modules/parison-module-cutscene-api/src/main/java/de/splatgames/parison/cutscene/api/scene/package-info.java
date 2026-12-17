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
 * How a scene is stored: the {@link de.splatgames.parison.cutscene.api.scene.Scene} with who is in it
 * ({@link de.splatgames.parison.cutscene.api.scene.CastMember}), what happens
 * ({@link de.splatgames.parison.cutscene.api.scene.SceneStep}), when it starts
 * ({@link de.splatgames.parison.cutscene.api.scene.SceneTrigger}) and the places people picked
 * ({@link de.splatgames.parison.cutscene.api.scene.Spot}).
 *
 * <p>A scene is read whenever its members and steps have ids, and no id is there twice. Everything else that a later
 * version, a missing add-on or a hand has written is kept and written back as it was:
 * <ul>
 *   <li>a <strong>step of an unknown kind</strong>, with its data untouched;</li>
 *   <li>a <strong>field this version does not know</strong>, at any depth; {@code unknownFields()} names those of an
 *       object itself;</li>
 *   <li>a <strong>known field whose value cannot be read</strong>, such as a place of a kind that came later. It
 *       counts as absent, and {@code unreadFields()} names it.</li>
 * </ul>
 * Only setting a field through a builder replaces what was stored there.
 *
 * <p>Every type is immutable and thread-safe; builders belong to one thread.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
package de.splatgames.parison.cutscene.api.scene;
