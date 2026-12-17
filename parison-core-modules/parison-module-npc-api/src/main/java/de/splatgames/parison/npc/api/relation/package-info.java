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
 * Ties between characters: a {@link de.splatgames.parison.npc.api.relation.Relation} is stored once on the character
 * that states it, its kind is a key of the cast's relation kinds, and
 * {@link de.splatgames.parison.npc.api.relation.Relations} reads it from both sides. Relations are built in and can be
 * switched off for a project in the cast; switched off, they are kept and not shown.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
package de.splatgames.parison.npc.api.relation;
