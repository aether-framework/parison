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
 * Live inheritance of characters from archetypes: resolving a character's effective values, where each came from,
 * refusing an archetype that would inherit from itself, and the own values that no longer fit the cast.
 *
 * <p>A character or archetype inherits every value it leaves empty from the archetype it names, which inherits from its
 * own in turn. Scalars and texts are inherited one by one, a list or map whole, a module's aspect per type and a team
 * field per field. Resolution only reads: an archetype's change never touches the values of those that inherit from
 * it. A chain that loops or names a missing archetype resolves as far as it goes and reports the break.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
package de.splatgames.parison.npc.inherit;
