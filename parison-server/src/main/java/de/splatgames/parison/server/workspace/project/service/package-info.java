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
 * The project rules: who may do what in a project, its members and the modules it uses.
 *
 * <p>{@link de.splatgames.parison.server.workspace.project.service.ProjectService} applies the rules, with
 * {@link de.splatgames.parison.server.workspace.project.service.ProjectRole} as the ladder of rights.
 * {@link de.splatgames.parison.server.workspace.project.service.ProjectResponses} and
 * {@link de.splatgames.parison.server.workspace.project.service.ProjectMapper} turn the results into response records.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see de.splatgames.parison.server.workspace.project.service.ProjectService
 * @see de.splatgames.parison.server.workspace.project.service.ProjectRole
 */
package de.splatgames.parison.server.workspace.project.service;
