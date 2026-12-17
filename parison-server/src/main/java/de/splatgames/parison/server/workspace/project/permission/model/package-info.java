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
 * The permission model as a pure function: from the facts about one actor and one project (the person's ways and
 * roles, the rules on those ways, the project's modules, the person's folder lens and, for an agent, its connection,
 * grant and the project's agent policy) to one
 * {@link de.splatgames.parison.server.workspace.project.permission.EffectiveAccess}.
 *
 * <p>Nothing here reads the database; the service that does collects the facts and hands them over, so the rules can
 * be checked against a reference model over random facts without a server.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
package de.splatgames.parison.server.workspace.project.permission.model;
