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
 * Writes a conversation out of Parison: as open JSON for a game to read, and as a screenplay in Markdown for people.
 *
 * <p>Both read the words of the lines from the Translation module and refuse to export when they cannot, so nothing
 * leaves Parison without its words. {@link de.splatgames.parison.dialog.export.DialogJsonFormat} keeps everything and
 * gives the same bytes for the same conversation; {@link de.splatgames.parison.dialog.export.ScreenplayFormat} is for
 * reading through and recording.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
package de.splatgames.parison.dialog.export;
