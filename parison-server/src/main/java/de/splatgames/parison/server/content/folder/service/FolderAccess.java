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

package de.splatgames.parison.server.content.folder.service;

import de.splatgames.parison.server.common.actor.Actor;
import de.splatgames.parison.server.common.web.ApiException;
import de.splatgames.parison.server.content.folder.persistence.FolderEntity;
import de.splatgames.parison.server.content.folder.persistence.FolderRepository;
import de.splatgames.parison.server.content.folder.persistence.FolderRuleEntity;
import de.splatgames.parison.server.content.folder.persistence.FolderRuleRepository;
import de.splatgames.parison.server.identity.account.persistence.UserEntity;
import de.splatgames.parison.server.workspace.organization.persistence.TeamMemberEntity;
import de.splatgames.parison.server.workspace.organization.persistence.TeamMemberRepository;
import de.splatgames.parison.server.workspace.project.persistence.ProjectAccessEntity;
import de.splatgames.parison.server.workspace.project.persistence.ProjectAccessRepository;
import de.splatgames.parison.server.workspace.project.permission.EffectiveAccess;
import de.splatgames.parison.server.workspace.project.permission.Permissions;
import de.splatgames.parison.server.workspace.project.permission.service.ActingAgent;
import de.splatgames.parison.server.workspace.project.service.ProjectAccess;
import de.splatgames.parison.server.workspace.project.service.ProjectRole;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Decides who sees and who changes which folders, and with them the documents inside.
 *
 * <h2>The rules</h2>
 *
 * <p>A folder can restrict who sees it, who changes it, or both, to chosen teams and people. A restriction holds for
 * the folder and everything below it, and a subfolder can only narrow further: a person sees a folder when every
 * view-restricted folder on the way from the top of the project down to it, the folder itself included, names them or
 * one of their teams; they change it when they see it, their role is {@link ProjectRole#EDITOR} or above, and every
 * change-restricted folder on that way names them. Rules never widen the project role: a viewer named in a change
 * rule still only reads. The project's owners and administrators, and server administrators, are exempt and see and
 * change everything.
 *
 * <h2>Using it</h2>
 *
 * <p>Every read path asks a {@link FolderLens}: documents whose folder the lens does not see are left out of lists,
 * counts, searches, history, news and exports, and a request for one is answered with 404, exactly as for an id that
 * does not exist, so nobody learns that something hidden exists. Queries that page or count in SQL use
 * {@link #rows(UserEntity, UUID)} instead, which turns the same rules into a condition on a project column and a folder
 * column.
 *
 * <h2>Agents</h2>
 * When the current request is an agent's acting for the person asked about, {@link #lens(UUID, UserEntity)},
 * {@link #lenses(UserEntity, Collection)} and {@link #rows(UserEntity, UUID)} answer for the agent: its lens is the
 * person's narrowed by the agent's grant, and its rows are limited to what the grant reaches. The methods named
 * {@code person...} answer for the person alone, whoever acts.
 *
 * <p>The service is stateless and thread-safe; a lens reflects the rules at the moment it is computed.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see FolderLens
 */
@Service
public class FolderAccess {

    /**
     * Stands in for an empty list in SQL, which some databases refuse in {@code in (...)}; no row has this id.
     */
    @NotNull
    private static final UUID NOTHING = new UUID(0L, 0L);

    /**
     * Reads the folders.
     */
    @NotNull
    private final FolderRepository folders;

    /**
     * Reads the rules.
     */
    @NotNull
    private final FolderRuleRepository rules;

    /**
     * Reads the person's own role.
     */
    @NotNull
    private final ProjectAccess projects;

    /**
     * Reads the ways people reach projects.
     */
    @NotNull
    private final ProjectAccessRepository access;

    /**
     * Reads team memberships.
     */
    @NotNull
    private final TeamMemberRepository teamMembers;

    /**
     * Tells whether the current request is an agent's.
     */
    @NotNull
    private final ActingAgent acting;

    /**
     * Computes an agent's access; looked up when needed, since it asks this service for the person's lens itself.
     */
    @NotNull
    private final ObjectProvider<Permissions> permissions;

    /**
     * Creates the service.
     *
     * @param folders     reads the folders
     * @param rules       reads the rules
     * @param projects    reads the person's own role
     * @param access      reads the ways people reach projects
     * @param teamMembers reads team memberships
     * @param acting      tells whether the current request is an agent's
     * @param permissions computes an agent's access and the module rules of a person's rows
     * @throws NullPointerException if an argument is {@code null}
     */
    public FolderAccess(@NotNull final FolderRepository folders,
                        @NotNull final FolderRuleRepository rules,
                        @NotNull final ProjectAccess projects,
                        @NotNull final ProjectAccessRepository access,
                        @NotNull final TeamMemberRepository teamMembers,
                        @NotNull final ActingAgent acting,
                        @NotNull final ObjectProvider<Permissions> permissions) {
        this.folders = Objects.requireNonNull(folders, "folders");
        this.rules = Objects.requireNonNull(rules, "rules");
        this.projects = Objects.requireNonNull(projects, "projects");
        this.access = Objects.requireNonNull(access, "access");
        this.teamMembers = Objects.requireNonNull(teamMembers, "teamMembers");
        this.acting = Objects.requireNonNull(acting, "acting");
        this.permissions = Objects.requireNonNull(permissions, "permissions");
    }

    /**
     * Computes what a person sees and may change of a project's tree, or, when the current request is an agent's
     * acting for them, what the agent sees and may change.
     *
     * @param projectId the project
     * @param user      the person
     * @return the lens
     * @throws ApiException         with status 404 if the project does not exist or the person (or the agent) cannot
     *                              reach it
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    @Transactional(readOnly = true)
    public FolderLens lens(@NotNull final UUID projectId, @NotNull final UserEntity user) {
        Objects.requireNonNull(projectId, "projectId");
        Objects.requireNonNull(user, "user");
        final Optional<Actor> agent = this.acting.agentFor(user);
        if (agent.isPresent()) {
            final EffectiveAccess access = this.permissions.getObject().of(projectId, agent.get());
            if (access.role().isEmpty()) {
                throw ApiException.notFound("There is no project " + projectId);
            }
            return access.folders();
        }
        final ProjectRole role = this.projects.personRoleOf(projectId, user).orElseThrow(() -> ApiException.notFound(
                "There is no project " + projectId));
        return this.personLens(projectId, user, role);
    }

    /**
     * Computes what a person themselves sees and may change of a project's tree, with a role already known.
     *
     * @param projectId the project
     * @param user      the person
     * @param role      the person's own role in the project
     * @return the lens
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    @Transactional(readOnly = true)
    public FolderLens personLens(@NotNull final UUID projectId,
                                 @NotNull final UserEntity user,
                                 @NotNull final ProjectRole role) {
        Objects.requireNonNull(projectId, "projectId");
        Objects.requireNonNull(user, "user");
        Objects.requireNonNull(role, "role");
        return this.lens(projectId, role, this.folders.findByProjectIdOrderByIdAsc(projectId), user.id(),
                role.includes(ProjectRole.ADMIN) ? Set.of() : this.teamsOf(user));
    }

    /**
     * Computes the lenses of a person for several projects at once, or of the agent acting for them on the current
     * request.
     *
     * @param user       the person
     * @param projectIds the projects; those the person (or the agent) cannot reach are left out of the result
     * @return the lenses, by project
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    @Unmodifiable
    @Transactional(readOnly = true)
    public Map<UUID, FolderLens> lenses(@NotNull final UserEntity user, @NotNull final Collection<UUID> projectIds) {
        Objects.requireNonNull(user, "user");
        final Optional<Actor> agent = this.acting.agentFor(user);
        if (agent.isPresent()) {
            final Map<UUID, FolderLens> lenses = new HashMap<>();
            for (final UUID projectId : new LinkedHashSet<>(projectIds)) {
                final EffectiveAccess access = this.permissions.getObject().of(projectId, agent.get());
                if (access.role().isPresent()) {
                    lenses.put(projectId, access.folders());
                }
            }
            return Map.copyOf(lenses);
        }
        return this.personLenses(user, projectIds);
    }

    /**
     * Computes the lenses of a person themselves for several projects at once.
     *
     * @param user       the person
     * @param projectIds the projects; those the person cannot reach are left out of the result
     * @return the lenses, by project
     */
    @NotNull
    @Unmodifiable
    private Map<UUID, FolderLens> personLenses(@NotNull final UserEntity user,
                                               @NotNull final Collection<UUID> projectIds) {
        final Set<UUID> wanted = new LinkedHashSet<>(projectIds);
        if (wanted.isEmpty()) {
            return Map.of();
        }
        final Map<UUID, ProjectRole> roles = new HashMap<>();
        for (final UUID projectId : wanted) {
            this.projects.personRoleOf(projectId, user).ifPresent(role -> roles.put(projectId, role));
        }
        final Map<UUID, List<FolderEntity>> byProject = this.folders.findByProjectIdIn(roles.keySet()).stream()
                .collect(Collectors.groupingBy(FolderEntity::projectId));
        final Set<UUID> teams = roles.values().stream().allMatch(role -> role.includes(ProjectRole.ADMIN))
                ? Set.of() : this.teamsOf(user);
        final Map<UUID, FolderLens> lenses = new HashMap<>();
        roles.forEach((projectId, role) -> lenses.put(projectId, this.lens(projectId, role,
                byProject.getOrDefault(projectId, List.of()), user.id(), teams)));
        return Map.copyOf(lenses);
    }

    /**
     * Returns the condition under which a person sees recorded rows that carry a project and a folder column, or the
     * agent acting for them on the current request.
     *
     * @param user      the person
     * @param projectId the one project the rows are limited to, or {@code null} for every project the person reaches
     * @return the condition, from {@link Permissions#rows(Actor, UUID)}; {@link RowScope#everything()} for server
     *         administrators acting themselves
     * @throws NullPointerException if {@code user} is {@code null}
     */
    @NotNull
    @Transactional(readOnly = true)
    public RowScope rows(@NotNull final UserEntity user, @Nullable final UUID projectId) {
        Objects.requireNonNull(user, "user");
        return this.permissions.getObject().rows(this.acting.agentFor(user).orElseGet(() -> Actor.of(user)),
                projectId);
    }

    /**
     * Returns the condition under which a person themselves sees recorded rows, by folder rules alone.
     *
     * @param user      the person
     * @param projectId the one project the rows are limited to, or {@code null} for every project the person reaches
     * @return the condition, hiding no module; {@link RowScope#everything()} for server administrators
     * @throws NullPointerException if {@code user} is {@code null}
     */
    @NotNull
    @Transactional(readOnly = true)
    public RowScope personRows(@NotNull final UserEntity user, @Nullable final UUID projectId) {
        Objects.requireNonNull(user, "user");
        if (user.administrator()) {
            return RowScope.everything();
        }
        final Collection<UUID> reached = projectId != null ? List.of(projectId)
                : this.access.findByUserId(user.id()).stream().map(ProjectAccessEntity::projectId)
                        .collect(Collectors.toCollection(LinkedHashSet::new));
        final Set<UUID> open = new HashSet<>();
        final Set<UUID> seen = new HashSet<>();
        for (final FolderLens lens : this.personLenses(user, reached).values()) {
            if (lens.exempt()) {
                open.add(lens.projectId());
            } else {
                seen.addAll(lens.visibleIds());
            }
        }
        return new RowScope(false, open, seen);
    }

    /**
     * Lists the teams a person belongs to.
     *
     * @param user the person
     * @return the team ids
     */
    @NotNull
    @Unmodifiable
    private Set<UUID> teamsOf(@NotNull final UserEntity user) {
        return this.teamMembers.findByUserId(user.id()).stream().map(TeamMemberEntity::teamId)
                .collect(Collectors.toUnmodifiableSet());
    }

    /**
     * Computes a lens from the folders and the person's teams.
     *
     * @param projectId   the project
     * @param role        the person's role
     * @param folderList  the project's folders
     * @param userId      the person
     * @param teams       the person's teams; ignored for the exempt
     * @return the lens
     */
    @NotNull
    private FolderLens lens(@NotNull final UUID projectId,
                            @NotNull final ProjectRole role,
                            @NotNull final List<FolderEntity> folderList,
                            @NotNull final UUID userId,
                            @NotNull final Set<UUID> teams) {
        final Map<UUID, FolderEntity> byId = new HashMap<>();
        folderList.forEach(folder -> byId.put(folder.id(), folder));
        if (role.includes(ProjectRole.ADMIN)) {
            return new FolderLens(projectId, role, byId, byId.keySet(), byId.keySet());
        }
        final List<UUID> restricted = folderList.stream().filter(folder -> folder.viewRestricted()
                || folder.changeRestricted()).map(FolderEntity::id).toList();
        final Map<UUID, List<FolderRuleEntity>> rulesByFolder = restricted.isEmpty() ? Map.of()
                : this.rules.findByFolderIdIn(restricted).stream()
                        .collect(Collectors.groupingBy(FolderRuleEntity::folderId));
        final UserMatch match = new UserMatch(userId, teams, rulesByFolder);
        final Map<UUID, boolean[]> decided = new HashMap<>();
        final Set<UUID> visible = new HashSet<>();
        final Set<UUID> changeable = new HashSet<>();
        for (final FolderEntity folder : folderList) {
            final boolean[] verdict = decide(folder, byId, match, decided, new ArrayList<>());
            if (verdict[0]) {
                visible.add(folder.id());
            }
            if (verdict[1]) {
                changeable.add(folder.id());
            }
        }
        final Set<UUID> principals = new HashSet<>(teams);
        principals.add(userId);
        return new FolderLens(projectId, role, byId, visible, changeable, principals);
    }

    /**
     * Decides whether a person sees and may change a folder, from its parent's verdict and its own rules.
     *
     * <p>The tree is walked from the folder up and the verdicts are kept, so every folder is decided once. A broken
     * tree, a cycle or a missing parent, which the folder rules never produce, counts as hidden.
     *
     * @param folder  the folder
     * @param byId    every folder of the project
     * @param match   whether the person matches a folder's rules
     * @param decided the verdicts so far, {@code [sees, changes]}
     * @param walking the folders on the current way up, to notice a cycle
     * @return the verdict
     */
    @NotNull
    private static boolean[] decide(@NotNull final FolderEntity folder,
                                    @NotNull final Map<UUID, FolderEntity> byId,
                                    @NotNull final UserMatch match,
                                    @NotNull final Map<UUID, boolean[]> decided,
                                    @NotNull final List<UUID> walking) {
        final boolean[] known = decided.get(folder.id());
        if (known != null) {
            return known;
        }
        if (walking.contains(folder.id())) {
            return new boolean[] {false, false};
        }
        walking.add(folder.id());
        final boolean[] parent;
        if (folder.parentId() == null) {
            parent = new boolean[] {true, true};
        } else {
            final FolderEntity above = byId.get(folder.parentId());
            parent = above == null ? new boolean[] {false, false} : decide(above, byId, match, decided, walking);
        }
        final boolean sees = parent[0] && (!folder.viewRestricted()
                || match.named(folder.id(), FolderRuleEntity.Scope.VIEW));
        final boolean changes = sees && parent[1] && (!folder.changeRestricted()
                || match.named(folder.id(), FolderRuleEntity.Scope.CHANGE));
        final boolean[] verdict = {sees, changes};
        decided.put(folder.id(), verdict);
        return verdict;
    }

    /**
     * Tells whether a person is named by a folder's rules.
     *
     * @param userId the person
     * @param teams  the person's teams
     * @param rules  the rules of the restricted folders
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record UserMatch(@NotNull UUID userId,
                             @NotNull Set<UUID> teams,
                             @NotNull Map<UUID, List<FolderRuleEntity>> rules) {

        /**
         * Tells whether a rule of a folder in a scope names the person.
         *
         * @param folderId the folder
         * @param scope    the scope
         * @return {@code true} if a rule names the person or one of their teams
         */
        boolean named(@NotNull final UUID folderId, @NotNull final FolderRuleEntity.Scope scope) {
            for (final FolderRuleEntity rule : this.rules.getOrDefault(folderId, List.of())) {
                if (rule.scope() != scope) {
                    continue;
                }
                final boolean names = switch (rule.principalKind()) {
                    case USER -> rule.principalId().equals(this.userId);
                    case TEAM -> this.teams.contains(rule.principalId());
                };
                if (names) {
                    return true;
                }
            }
            return false;
        }
    }

    /**
     * The rows of a recorded table a person sees: every row for {@code all}, else those of projects they are exempt
     * in, those at the top of a project, and those in a folder they see; in either case without the rows of the
     * modules hidden from them.
     *
     * <p>Two more limits only ever apply to an agent, so a person's condition reads exactly as it always did: a set of
     * {@code projects} the rows must belong to (the projects the agent's grant reaches), and the {@code rootless}
     * projects whose rows at the top are not seen (those where the grant reaches only some folders). A query that asks
     * the scope of an agent binds their parameters, or fails, never shows more.
     *
     * @param all           whether every row is seen, as by a server administrator
     * @param open          the projects the person is exempt in
     * @param seen          the folders the person sees in the other projects
     * @param hiddenModules the ids of the modules whose rows the person does not see, by module rules or an agent's
     *                      grant; empty when no module is hidden
     * @param projects      the projects the rows must belong to, or {@code null} for no such limit
     * @param rootless      the projects whose rows at the top of the project are not seen; empty for a person
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record RowScope(boolean all,
                           @NotNull @Unmodifiable Set<UUID> open,
                           @NotNull @Unmodifiable Set<UUID> seen,
                           @NotNull @Unmodifiable Set<String> hiddenModules,
                           @Nullable @Unmodifiable Set<UUID> projects,
                           @NotNull @Unmodifiable Set<UUID> rootless) {

        /**
         * Copies the sets.
         *
         * @throws NullPointerException     if a set other than {@code projects} is {@code null}
         * @throws IllegalArgumentException if {@code all} comes with a project limit or rootless projects
         */
        @SuppressWarnings("RequireJavadocComplete")
        public RowScope {
            open = Set.copyOf(open);
            seen = Set.copyOf(seen);
            hiddenModules = Set.copyOf(hiddenModules);
            projects = projects == null ? null : Set.copyOf(projects);
            rootless = Set.copyOf(rootless);
            if (all && (projects != null || !rootless.isEmpty())) {
                throw new IllegalArgumentException("A scope of every row has no project limits");
            }
        }

        /**
         * Creates a scope without the limits only agents have.
         *
         * @param all           whether every row is seen, as by a server administrator
         * @param open          the projects the person is exempt in
         * @param seen          the folders the person sees in the other projects
         * @param hiddenModules the ids of the modules whose rows the person does not see
         * @throws NullPointerException if a set is {@code null}
         */
        public RowScope(final boolean all,
                        @NotNull final Set<UUID> open,
                        @NotNull final Set<UUID> seen,
                        @NotNull final Set<String> hiddenModules) {
            this(all, open, seen, hiddenModules, null, Set.of());
        }

        /**
         * Creates a scope that hides no module.
         *
         * @param all  whether every row is seen, as by a server administrator
         * @param open the projects the person is exempt in
         * @param seen the folders the person sees in the other projects
         * @throws NullPointerException if a set is {@code null}
         */
        public RowScope(final boolean all, @NotNull final Set<UUID> open, @NotNull final Set<UUID> seen) {
            this(all, open, seen, Set.of());
        }

        /**
         * Returns the scope of someone who sees every row, such as a server administrator.
         *
         * @return the scope
         */
        @NotNull
        public static RowScope everything() {
            return new RowScope(true, Set.of(), Set.of());
        }

        /**
         * Returns the SQL condition, or {@code "1 = 1"} for {@link #everything()}; it ignores the hidden modules.
         *
         * @param projectColumn the column with the row's project
         * @param folderColumn  the column with the row's folder
         * @return the condition, with the parameters {@code :scopeOpen} and {@code :scopeSeen}, and for an agent's
         *         scope {@code :scopeRootless} when a project is rootless and {@code :scopeProjects} when the projects
         *         are limited
         * @see #condition(String, String, String)
         */
        @NotNull
        public String condition(@NotNull final String projectColumn, @NotNull final String folderColumn) {
            if (this.all()) {
                return "1 = 1";
            }
            final String top = this.rootless.isEmpty() ? folderColumn + " is null"
                    : "(" + folderColumn + " is null and " + projectColumn + " not in (:scopeRootless))";
            final String base = "(" + projectColumn + " in (:scopeOpen) or " + top + " or " + folderColumn
                    + " in (:scopeSeen))";
            return this.projects == null ? base : "(" + base + " and " + projectColumn + " in (:scopeProjects))";
        }

        /**
         * Returns the SQL condition including the hidden modules.
         *
         * @param projectColumn the column with the row's project
         * @param folderColumn  the column with the row's folder
         * @param moduleColumn  the column with the id of the row's module
         * @return the condition of {@link #condition(String, String)}, followed, when a module is hidden, by
         *         {@code and <moduleColumn> not in (:scopeHiddenModules)}
         */
        @NotNull
        public String condition(@NotNull final String projectColumn,
                                @NotNull final String folderColumn,
                                @NotNull final String moduleColumn) {
            final String base = this.condition(projectColumn, folderColumn);
            if (this.hiddenModules.isEmpty()) {
                return base;
            }
            return "(" + base + " and " + moduleColumn + " not in (:scopeHiddenModules))";
        }

        /**
         * Returns the value of {@code :scopeHiddenModules}, sorted so a query reads the same for the same scope.
         *
         * @return the hidden modules' ids; empty when none is hidden, when the condition has no such parameter
         */
        @NotNull
        @Unmodifiable
        public List<String> hiddenModulesParameter() {
            return this.hiddenModules.stream().sorted().toList();
        }

        /**
         * Returns the value of {@code :scopeOpen}.
         *
         * @return the open projects, or a list with an id no row has if there are none
         */
        @NotNull
        @Unmodifiable
        public List<UUID> openParameter() {
            return this.open.isEmpty() ? List.of(NOTHING) : List.copyOf(this.open);
        }

        /**
         * Returns the value of {@code :scopeSeen}.
         *
         * @return the folders seen, or a list with an id no row has if there are none
         */
        @NotNull
        @Unmodifiable
        public List<UUID> seenParameter() {
            return this.seen.isEmpty() ? List.of(NOTHING) : List.copyOf(this.seen);
        }

        /**
         * Returns the value of {@code :scopeProjects}.
         *
         * @return the projects the rows must belong to, or a list with an id no row has if the limit admits none;
         *         empty when there is no limit, when the condition has no such parameter
         */
        @NotNull
        @Unmodifiable
        public List<UUID> projectsParameter() {
            if (this.projects == null) {
                return List.of();
            }
            return this.projects.isEmpty() ? List.of(NOTHING) : List.copyOf(this.projects);
        }

        /**
         * Returns the value of {@code :scopeRootless}.
         *
         * @return the rootless projects; empty when there are none, when the condition has no such parameter
         */
        @NotNull
        @Unmodifiable
        public List<UUID> rootlessParameter() {
            return List.copyOf(this.rootless);
        }

        /**
         * Tells whether the scope has parameters only an agent's scope has, which a query must bind.
         *
         * @return {@code true} if {@link #condition(String, String)} names {@code :scopeProjects} or
         *         {@code :scopeRootless}
         */
        public boolean limitsProjects() {
            return this.projects != null || !this.rootless.isEmpty();
        }

        /**
         * Tells whether a row is in the scope.
         *
         * @param projectId the row's project
         * @param folderId  the row's folder, or {@code null} at the top
         * @return {@code true} if the person sees the row
         */
        public boolean admits(@NotNull final UUID projectId, @Nullable final UUID folderId) {
            if (this.all()) {
                return true;
            }
            if (this.projects != null && !this.projects.contains(projectId)) {
                return false;
            }
            return this.open.contains(projectId)
                    || (folderId == null ? !this.rootless.contains(projectId) : this.seen.contains(folderId));
        }

        /**
         * Tells whether a row of a module is in the scope.
         *
         * @param projectId the row's project
         * @param folderId  the row's folder, or {@code null} at the top
         * @param moduleId  the row's module
         * @return {@code true} if the person sees the row and its module is not hidden
         */
        public boolean admits(@NotNull final UUID projectId,
                              @Nullable final UUID folderId,
                              @NotNull final String moduleId) {
            return this.admits(projectId, folderId) && !this.hiddenModules.contains(moduleId);
        }
    }
}
