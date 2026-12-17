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
 * The four kinds of suggestion as data: the shape each must have ({@link
 * de.splatgames.parison.server.content.suggestion.kind.SuggestionShapes}), how a document fits a suggestion's base
 * ({@link de.splatgames.parison.server.content.suggestion.kind.SuggestionFits}), and how an accepted one is applied
 * ({@link de.splatgames.parison.server.content.suggestion.kind.SuggestionWriter}).
 *
 * <p>The fit and the write follow the same rules, so a suggestion shown as fitting is one accepting applies, and one
 * shown as stale is one accepting refuses. The write checks the base again where it writes, under the document's lock
 * or version, so the shown state is never what decides.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
package de.splatgames.parison.server.content.suggestion.kind;
