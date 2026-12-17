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

package de.splatgames.parison.server.workspace.people.service;

import de.splatgames.parison.server.identity.account.persistence.UserEntity;
import de.splatgames.parison.server.workspace.organization.service.OrganizationService;
import java.util.Objects;
import org.jetbrains.annotations.NotNull;
import org.springframework.stereotype.Component;

/**
 * Takes a departing person out of every organization and team.
 *
 * <p>When the person is the last owner of an organization, the departure is refused with 409 naming the organization,
 * and the whole removal is undone: an organization must keep an owner. The component is thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see OrganizationService#removeEverywhere
 */
@Component
public class OrganizationDeparture implements PersonDeparture {

    /**
     * Removes the memberships.
     */
    @NotNull
    private final OrganizationService organizations;

    /**
     * Creates the component.
     *
     * @param organizations removes the memberships
     * @throws NullPointerException if {@code organizations} is {@code null}
     */
    public OrganizationDeparture(@NotNull final OrganizationService organizations) {
        this.organizations = Objects.requireNonNull(organizations, "organizations");
    }

    /**
     * {@inheritDoc}
     *
     * @param actor {@inheritDoc}
     * @param user  {@inheritDoc}
     */
    @Override
    public void depart(@NotNull final UserEntity actor, @NotNull final UserEntity user) {
        this.organizations.removeEverywhere(user, actor);
    }
}
