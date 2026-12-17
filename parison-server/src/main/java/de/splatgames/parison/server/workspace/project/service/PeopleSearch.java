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

package de.splatgames.parison.server.workspace.project.service;

import de.splatgames.parison.server.common.web.ApiException;
import de.splatgames.parison.server.identity.account.persistence.UserEntity;
import de.splatgames.parison.server.identity.account.service.AccountState;
import de.splatgames.parison.server.identity.account.service.NameSearch;
import de.splatgames.parison.server.workspace.project.persistence.ProjectMemberEntity;
import de.splatgames.parison.server.workspace.project.persistence.ProjectMemberRepository;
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
 * Finds the people a project's administrator can add as members, by a part of their name.
 *
 * <p>Only a person who may add members ({@link ProjectRole#ADMIN} or higher in the project) can search, and the
 * answer holds no more than the name the people already show each other: the login name and the display name, never
 * an email address. Active accounts are found; people who are members of the project already are found too and
 * marked, so the searcher sees why they cannot be added again instead of wondering where they went. The project's
 * owner also finds invited accounts that have not joined yet, marked as such, so a newcomer can be added before
 * they accept their invitation; an administrator below the owner does not, because who is invited to the server is
 * the owner's and the server administrator's business. Disabled accounts are never found. The bounds of
 * {@link NameSearch} hold: at least {@value NameSearch#MIN_QUERY} characters, at most {@value NameSearch#LIMIT}
 * people, {@value NameSearch#SEARCHES_PER_MINUTE} searches a minute.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Service
public class PeopleSearch {

    /**
     * Checks the searcher's role.
     */
    @NotNull
    private final ProjectService projects;

    /**
     * Finds the accounts.
     */
    @NotNull
    private final NameSearch names;

    /**
     * Reads the project's members.
     */
    @NotNull
    private final ProjectMemberRepository members;

    /**
     * Creates the search.
     *
     * @param projects checks the searcher's role
     * @param names    finds the accounts
     * @param members  reads the project's members
     * @throws NullPointerException if an argument is {@code null}
     */
    public PeopleSearch(@NotNull final ProjectService projects, @NotNull final NameSearch names,
                        @NotNull final ProjectMemberRepository members) {
        this.projects = Objects.requireNonNull(projects, "projects");
        this.names = Objects.requireNonNull(names, "names");
        this.members = Objects.requireNonNull(members, "members");
    }

    /**
     * Finds the accounts whose login name or display name contains a text, ignoring case: active ones, and for the
     * project's owner invited ones too, each marked when it is a member of the project already.
     *
     * @param projectId the project
     * @param query     what the searcher typed
     * @param user      the searcher
     * @return at most {@link NameSearch#LIMIT} people, by display name
     * @throws ApiException with status 404 if the project does not exist or the searcher cannot reach it, 403 if
     *                      the searcher may not add members, 422 if the query is shorter than
     *                      {@link NameSearch#MIN_QUERY} or longer than {@link NameSearch#MAX_QUERY} characters, 429 if
     *                      the searcher searched too often
     */
    @NotNull
    @Transactional(readOnly = true)
    public List<Found> search(@NotNull final UUID projectId, @Nullable final String query,
                              @NotNull final UserEntity user) {
        this.projects.require(projectId, user, ProjectRole.ADMIN);
        final boolean owner = this.projects.roleOf(projectId, user).filter(ProjectRole.OWNER::equals).isPresent();
        final Set<AccountState> states = owner
                ? EnumSet.of(AccountState.ACTIVE, AccountState.INVITED) : EnumSet.of(AccountState.ACTIVE);
        final List<UserEntity> accounts = this.names.find(query, user, states);
        final Set<UUID> taken = this.members.findByProjectId(projectId).stream().map(ProjectMemberEntity::userId)
                .collect(Collectors.toSet());
        return accounts.stream().map(account -> new Found(account, taken.contains(account.id()))).toList();
    }

    /**
     * A person the search found.
     *
     * @param account the account
     * @param member  whether the account is a member of the project already
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record Found(@NotNull UserEntity account, boolean member) {

        /**
         * Checks the account.
         *
         * @param account the account
         * @param member  whether the account is a member of the project already
         * @throws NullPointerException if {@code account} is {@code null}
         */
        public Found {
            Objects.requireNonNull(account, "account");
        }
    }
}
