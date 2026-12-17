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
 * Scenes as an export sees them, and what an engine can play of them.
 *
 * <p>An export is a {@link de.splatgames.parison.cutscene.api.export.SceneFormat}: it names its
 * {@link de.splatgames.parison.cutscene.api.export.SceneTarget} and writes an
 * {@link de.splatgames.parison.cutscene.api.export.ExportedScene}. Parison refuses every scene that needs more than the
 * target says, so the format handles only what it named.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
package de.splatgames.parison.cutscene.api.export;
