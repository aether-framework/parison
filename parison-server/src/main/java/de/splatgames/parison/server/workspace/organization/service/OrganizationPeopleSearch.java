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

import de.splatgames.parison.server.common.web.ApiException;
import de.splatgames.parison.server.identity.account.persistence.UserEntity;
import de.splatgames.parison.server.identity.account.service.AccountState;
import de.splatgames.parison.server.identity.account.service.NameSearch;
import de.splatgames.parison.server.workspace.organization.persistence.OrganizationEntity;
import de.splatgames.parison.server.workspace.organization.persistence.OrganizationMemberEntity;
import de.splatgames.parison.server.workspace.organization.persistence.OrganizationMemberRepository;
import java.util.EnumSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Finds the people an organization's owner can add as members, by a part of their name.
 *
 * <p>Only an owner of the organization, or a server administrator, can search. The answer holds the login name and
 * the display name of active accounts, never an email address; people who belong to the organization already are
 * part of it and marked, so the owner sees why they cannot be added again. Invited accounts are left out: an
 * organization's owner does not manage who is invited to the server. The bounds of {@link NameSearch} hold, and its
 * searches a minute are counted together with those of the project search.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Service
public class OrganizationPeopleSearch {

    /**
     * Checks the searcher's role.
     */
    @NotNull
    private final OrganizationService organizations;

    /**
     * Finds the accounts.
     */
    @NotNull
    private final NameSearch names;

    /**
     * Reads the organization's members.
     */
    @NotNull
    private final OrganizationMemberRepository members;

    /**
     * Creates the search.
     *
     * @param organizations checks the searcher's role
     * @param names         finds the accounts
     * @param members       reads the organization's members
     * @throws NullPointerException if an argument is {@code null}
     */
    public OrganizationPeopleSearch(@NotNull final OrganizationService organizations,
                                    @NotNull final NameSearch names,
                                    @NotNull final OrganizationMemberRepository members) {
        this.organizations = Objects.requireNonNull(organizations, "organizations");
        this.names = Objects.requireNonNull(names, "names");
        this.members = Objects.requireNonNull(members, "members");
    }

    /**
     * Finds the active accounts whose login name or display name contains a text, ignoring case, each marked when it
     * belongs to the organization already.
     *
     * @param slug  the organization's short name
     * @param query what the searcher typed
     * @param user  the searcher
     * @return at most {@link NameSearch#LIMIT} people, by display name
     * @throws ApiException with status 404 if the organization does not exist or the searcher does not belong to it,
     *                      403 if the searcher is no owner, 422 if the query is shorter than
     *                      {@link NameSearch#MIN_QUERY} or longer than {@link NameSearch#MAX_QUERY} characters, 429 if
     *                      the searcher searched too often
     */
    @NotNull
    @Transactional(readOnly = true)
    public List<Found> search(@NotNull final String slug, @Nullable final String query,
                              @NotNull final UserEntity user) {
        final OrganizationEntity organization = this.organizations.require(slug, user, OrganizationRole.OWNER);
        final List<UserEntity> accounts = this.names.find(query, user, EnumSet.of(AccountState.ACTIVE));
        final Set<UUID> taken = this.members.findByOrganizationId(organization.id()).stream()
                .map(OrganizationMemberEntity::userId).collect(Collectors.toSet());
        return accounts.stream().map(account -> new Found(account, taken.contains(account.id()))).toList();
    }

    /**
     * A person the search found.
     *
     * @param account the account
     * @param member  whether the account belongs to the organization already
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record Found(@NotNull UserEntity account, boolean member) {

        /**
         * Checks the account.
         *
         * @param account the account
         * @param member  whether the account belongs to the organization already
         * @throws NullPointerException if {@code account} is {@code null}
         */
        public Found {
            Objects.requireNonNull(account, "account");
        }
    }
}
