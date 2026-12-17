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
 * The tools modules offer agents, loaded from the active modules' definitions: each with its published name, the JSON
 * Schemas of its input and output, the codecs that turn an agent's arguments into the input record and the output
 * record into structured content, and the edit applier the module's documents are changed with.
 *
 * <p>{@link de.splatgames.parison.server.platform.modules.agent.tool.ModuleTools} holds every module tool; the agents'
 * endpoint lists and dispatches them through it. The schemas and codecs come from one walk over each record, so what a
 * tool's schema promises is exactly what its input decoding accepts.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see de.splatgames.parison.server.platform.modules.agent.tool.ModuleTools
 */
package de.splatgames.parison.server.platform.modules.agent.tool;
