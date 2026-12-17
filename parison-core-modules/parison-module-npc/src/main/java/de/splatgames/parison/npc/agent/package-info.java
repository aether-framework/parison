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
 * The Characters module's agent tools, prompt and resources: reading characters and archetypes with where every value
 * comes from, adding and changing them, simulating a day, and the canonical JSON and the readable sheet of one.
 *
 * <p>The tools read only what the host hands them, the documents and Translation rows the caller may read, so an
 * inherited value of a hidden archetype reads as missing, exactly as in the character editor. They write through
 * edits the host applies with the same guards as a person's save, and a change of an inherited value only ever
 * edits the character itself.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
package de.splatgames.parison.npc.agent;
