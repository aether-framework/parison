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
 * The stored organizations, their members and teams, the roles teams have in projects, and the provider groups that
 * fill teams.
 *
 * <p>The entities are changed only through the organization rules, which keep at least one owner per organization and
 * make every team member a member of the team's organization.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see de.splatgames.parison.server.workspace.organization.persistence.OrganizationEntity
 * @see de.splatgames.parison.server.workspace.organization.persistence.TeamEntity
 */
package de.splatgames.parison.server.workspace.organization.persistence;
