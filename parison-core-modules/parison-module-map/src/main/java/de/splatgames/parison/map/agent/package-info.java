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
 * What the Map module offers agents: the tools that read and change maps, the TMX resource and the "check this map"
 * prompt, declared by {@link de.splatgames.parison.map.agent.MapAgentTools}.
 *
 * <p>The tools read a map in pieces through {@link de.splatgames.parison.map.agent.MapReader}, the one place that
 * decides how a map's head, regions of cells and layers of objects are read. They check a call whole before they
 * propose anything, and every write names what the agent read, so a call made on an outdated reading changes
 * nothing.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
package de.splatgames.parison.map.agent;
