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
 * Texts other modules own in Translation: the request and answer of Translation's action
 * {@link de.splatgames.parison.translation.api.owned.OwnedText#ACTION}.
 *
 * <p>A module whose documents carry player-facing text, such as a character's name, keeps that text in a
 * translation table instead of in its own document, and holds a
 * {@link de.splatgames.parison.translation.api.StringRef} to it. The person types the text in the module's editor;
 * the module runs the action inside its own action, so the key is made behind the scenes and the document and its
 * text are stored together or not at all.
 *
 * <p>A document whose texts come and go with its elements, such as the lines of a scene, keeps no reference: its module
 * names the texts with a {@link de.splatgames.parison.translation.api.owned.TextOwner}, and their rows follow the
 * document. What happens when one person writes a line another one deletes is described there.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
package de.splatgames.parison.translation.api.owned;
