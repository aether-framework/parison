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
 * What the Map module offers agents: its tools, resource and prompt in
 * {@link de.splatgames.parison.map.api.agent.MapAgent}, and the records the tools take and answer with, sorted by
 * what they do: reading
 * ({@link de.splatgames.parison.map.api.agent.MapReading}), painting cells
 * ({@link de.splatgames.parison.map.api.agent.CellWriting}), changing objects
 * ({@link de.splatgames.parison.map.api.agent.ObjectWriting}) and checking
 * ({@link de.splatgames.parison.map.api.agent.MapChecking}).
 *
 * <p>Another module calls none of these: agents do, through Parison. The records are public because Parison derives
 * the tools' JSON schemas from them, and a module that tests its own map content with the Map module's tools may run
 * them by these references.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
package de.splatgames.parison.map.api.agent;
