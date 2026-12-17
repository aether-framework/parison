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

package de.splatgames.parison.server.workspace.organization.service;

import org.jetbrains.annotations.NotNull;

/**
 * What a person may do in an organization, from fewest to most rights.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see OrganizationService
 */
public enum OrganizationRole {

    /**
     * Belongs to the organization: sees its members, its teams and the projects they can reach. A member's rights in
     * projects come from teams and from direct memberships only.
     */
    MEMBER,

    /**
     * Also manages the organization: its name, members, teams and the roles teams have in projects, and owns every
     * project of the organization.
     */
    OWNER;

    /**
     * Tells whether this role has at least the rights of another.
     *
     * @param other the role an action needs
     * @return {@code true} if this role is {@code other} or above it
     */
    public boolean includes(@NotNull final OrganizationRole other) {
        return this.compareTo(other) >= 0;
    }
}
