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
 * What the Translation module offers agents: the names of its tools, prompts, resource and language scope in
 * {@link de.splatgames.parison.translation.api.agent.TranslationAgents}, and the records the tools and prompts take
 * and return.
 *
 * <p>The records are what an agent sees: Parison derives each tool's JSON Schema from them and their
 * {@link de.splatgames.parison.module.api.tool.ToolField} descriptions. Every write names what it builds on (the text
 * it replaces, the source text a translation was written from, the text a review judged), so a write never lands on
 * a value the agent did not read.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
package de.splatgames.parison.translation.api.agent;
