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
 * What the Characters module offers agents: the names of its tools, prompt and resources in
 * {@link de.splatgames.parison.npc.api.agent.NpcAgents}, and the records the tools and the prompt take and return.
 *
 * <p>The records are what an agent sees: Parison derives each tool's JSON Schema from them and their
 * {@link de.splatgames.parison.module.api.tool.ToolField} descriptions. Values travel as JSON text in the stored form
 * of the character, so an agent reads a value and writes it back in the same shape. Every change names the value it
 * replaces, so a change never lands on a value the agent did not read.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
package de.splatgames.parison.npc.api.agent;
