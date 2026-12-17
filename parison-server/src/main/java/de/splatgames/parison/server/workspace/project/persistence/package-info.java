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
 * The stored projects, memberships and enabled modules and their repositories.
 *
 * <p>The entities are changed only through the project rules, which keep at least one owner per project and refuse to
 * disable a module another enabled module requires.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see de.splatgames.parison.server.workspace.project.persistence.ProjectEntity
 * @see de.splatgames.parison.server.workspace.project.persistence.ProjectMemberEntity
 * @see de.splatgames.parison.server.workspace.project.persistence.ProjectModuleEntity
 */
package de.splatgames.parison.server.workspace.project.persistence;
