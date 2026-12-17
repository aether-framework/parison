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
 * The API of the Cutscenes module. Start here:
 *
 * <ul>
 *   <li>{@link de.splatgames.parison.cutscene.api.CutsceneApi}: the ids and extension points;</li>
 *   <li>{@link de.splatgames.parison.cutscene.api.step}: add a kind of step;</li>
 *   <li>{@link de.splatgames.parison.cutscene.api.export}: write scenes for an engine;</li>
 *   <li>{@link de.splatgames.parison.cutscene.api.testing}: check such an export in a test;</li>
 *   <li>{@link de.splatgames.parison.cutscene.api.core}: the kinds of steps Parison brings;</li>
 *   <li>{@link de.splatgames.parison.cutscene.api.scene}: a scene as it is stored, and what survives a read and a
 *       write.</li>
 * </ul>
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
package de.splatgames.parison.cutscene.api;
