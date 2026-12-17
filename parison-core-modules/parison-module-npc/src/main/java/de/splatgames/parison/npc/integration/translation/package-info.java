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
 * How characters live in Translation: their names and descriptions as rows of a translation table that follow the
 * character, and characters as speakers of dialogue lines.
 *
 * <p>A character's texts are rows the characters module owns in one table, {@code Characters}, made on first use.
 * Writing a name or a description finds the row or adds it with the key {@code <character key>.<slot>}, writes the
 * text and links the row from the character. The key is never renamed, so games keep using it when a character's own
 * key changes. Trashing a character through this module marks its rows as belonging to a trashed owner; restoring its
 * texts takes the mark away. Rows are never deleted, so no translation is lost, and a text that cannot be stored is
 * quoted back in the failure, so what a person typed is never lost.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
package de.splatgames.parison.npc.integration.translation;
