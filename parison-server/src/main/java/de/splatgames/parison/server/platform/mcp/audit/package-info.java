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
 * The log of agents' calls, for a person's agents page and the administrators' overview.
 *
 * <p>Each call of an agent is one entry: who, which client, which method and tool, which project, the outcome, how
 * many edits were stored, suggested and refused, and how long it took. Arguments and results are not logged.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
package de.splatgames.parison.server.platform.mcp.audit;
