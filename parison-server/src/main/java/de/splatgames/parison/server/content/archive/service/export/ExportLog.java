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

package de.splatgames.parison.server.content.archive.service.export;

import de.splatgames.parison.server.common.ids.OrderedIds;
import de.splatgames.parison.server.common.web.ApiException;
import de.splatgames.parison.server.content.archive.dto.ArchiveViews;
import de.splatgames.parison.server.content.archive.persistence.ProjectExportEntity;
import de.splatgames.parison.server.content.archive.persistence.ProjectExportRepository;
import de.splatgames.parison.server.content.archive.service.ArchiveService;
import de.splatgames.parison.server.identity.account.dto.AccountViews;
import de.splatgames.parison.server.identity.account.persistence.UserEntity;
import de.splatgames.parison.server.identity.account.service.UserReferences;
import de.splatgames.parison.server.workspace.activity.dto.ActivityViews;
import de.splatgames.parison.server.workspace.project.persistence.ProjectEntity;
import de.splatgames.parison.server.workspace.project.persistence.ProjectRepository;
import de.splatgames.parison.server.workspace.project.service.ProjectRole;
import de.splatgames.parison.server.workspace.project.service.ProjectService;
import jakarta.persistence.EntityManager;
import jakarta.persistence.TypedQuery;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.SortedMap;
import java.util.UUID;
import java.util.stream.Collectors;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.json.JsonMapper;

/**
 * Records every export of a project and lists the exports a user may see.
 *
 * <p>The log answers how data leaves Parison: which project was exported when, by whom, in which formats, and whether
 * a person did it in the browser or a tool such as a CI pipeline did it with an API token.
 *
 * <h2>Access</h2>
 * The list only contains projects the user is a member of, every project for server administrators, as
 * {@link ProjectService#list(UserEntity)} does. Losing access to a project hides its exports at once; deleting a
 * project deletes them.
 *
 * <p>Every public method runs in a transaction; {@link #record} joins the export's own, so an export that fails
 * leaves no entry. The service is thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see ArchiveService#export
 */
@Service
public class ExportLog {

    /**
     * The number of exports a list has when the request names none.
     */
    public static final int DEFAULT_LIMIT = 50;

    /**
     * The longest list of exports.
     */
    public static final int MAX_LIMIT = 200;

    /**
     * Writes and reads the formats column.
     */
    private static final JsonMapper MAPPER = JsonMapper.builder().build();

    /**
     * Runs the list query, whose filters are optional.
     */
    @NotNull
    private final EntityManager entityManager;

    /**
     * Stores the exports.
     */
    @NotNull
    private final ProjectExportRepository exports;

    /**
     * Checks access to a single project.
     */
    @NotNull
    private final ProjectService projects;

    /**
     * Stores projects, for their names.
     */
    @NotNull
    private final ProjectRepository projectRepository;

    /**
     * Resolves who exported.
     */
    @NotNull
    private final UserReferences users;

    /**
     * The source of ids and export times.
     */
    @NotNull
    private final Clock clock;

    /**
     * Creates the service.
     *
     * @param entityManager     runs the list query
     * @param exports           stores the exports
     * @param projects          checks access to a single project
     * @param projectRepository stores projects
     * @param users             resolves who exported
     * @param clock             the source of ids and export times
     * @throws NullPointerException if an argument is {@code null}
     */
    public ExportLog(@NotNull final EntityManager entityManager,
                     @NotNull final ProjectExportRepository exports,
                     @NotNull final ProjectService projects,
                     @NotNull final ProjectRepository projectRepository,
                     @NotNull final UserReferences users,
                     @NotNull final Clock clock) {
        this.entityManager = Objects.requireNonNull(entityManager, "entityManager");
        this.exports = Objects.requireNonNull(exports, "exports");
        this.projects = Objects.requireNonNull(projects, "projects");
        this.projectRepository = Objects.requireNonNull(projectRepository, "projectRepository");
        this.users = Objects.requireNonNull(users, "users");
        this.clock = Objects.requireNonNull(clock, "clock");
    }

    /**
     * Records an export.
     *
     * @param projectId the exported project
     * @param user      the user who exported, also when acting with an API token
     * @param tokenName the name of the API token the request was authenticated with, or {@code null} for a browser
     *                  session
     * @param formats   the formats used per document type, keyed {@code <module>:<type>}, each list in the order the
     *                  formats were written; stored in key order
     * @throws NullPointerException if an argument other than {@code tokenName} is {@code null}
     */
    @Transactional
    public void record(@NotNull final UUID projectId,
                       @NotNull final UserEntity user,
                       @Nullable final String tokenName,
                       @NotNull final SortedMap<String, List<String>> formats) {
        Objects.requireNonNull(projectId, "projectId");
        Objects.requireNonNull(user, "user");
        Objects.requireNonNull(formats, "formats");
        final Instant now = this.clock.instant();
        this.exports.save(new ProjectExportEntity(UUID.fromString(OrderedIds.next(this.clock)), projectId, user.id(),
                tokenName, MAPPER.writeValueAsString(formats), now));
    }

    /**
     * Returns the newest exports of the projects a user can see.
     *
     * @param user      the acting user
     * @param projectId only exports of this project, or {@code null} for every project the user can see
     * @param limit     the number of exports, or {@code null} for {@value #DEFAULT_LIMIT}
     * @return the exports, newest first, ties broken by id
     * @throws ApiException with status 404 if {@code projectId} names a project that does not exist or the user is no
     *                      member of, 422 if {@code limit} is not between 1 and {@value #MAX_LIMIT}
     */
    @NotNull
    @Unmodifiable
    @Transactional(readOnly = true)
    public List<ArchiveViews.ExportEntry> list(@NotNull final UserEntity user,
                                               @Nullable final UUID projectId,
                                               @Nullable final Integer limit) {
        if (limit != null && (limit < 1 || limit > MAX_LIMIT)) {
            throw ApiException.invalid("The limit must be between 1 and " + MAX_LIMIT + "; it is " + limit);
        }
        if (projectId != null) {
            this.projects.require(projectId, user, ProjectRole.VIEWER);
        }
        final StringBuilder jpql = new StringBuilder("select e from ProjectExportEntity e where 1 = 1");
        if (projectId != null) {
            jpql.append(" and e.projectId = :projectId");
        } else if (!user.administrator()) {
            jpql.append(" and e.projectId in (select a.projectId from ProjectAccessEntity a where a.userId = :userId)");
        }
        jpql.append(" order by e.exportedAt desc, e.id desc");
        final TypedQuery<ProjectExportEntity> query = this.entityManager.createQuery(jpql.toString(),
                ProjectExportEntity.class).setMaxResults(limit == null ? DEFAULT_LIMIT : limit);
        if (projectId != null) {
            query.setParameter("projectId", projectId);
        } else if (!user.administrator()) {
            query.setParameter("userId", user.id());
        }
        final List<ProjectExportEntity> page = query.getResultList();
        final Map<UUID, ProjectEntity> projectsById = new HashMap<>();
        for (final ProjectEntity project : this.projectRepository.findAllById(page.stream()
                .map(ProjectExportEntity::projectId).collect(Collectors.toSet()))) {
            projectsById.put(project.id(), project);
        }
        final Map<UUID, AccountViews.UserReference> references = this.users.of(page.stream()
                .map(ProjectExportEntity::userId).filter(Objects::nonNull).toList());
        final List<ArchiveViews.ExportEntry> result = new ArrayList<>(page.size());
        for (final ProjectExportEntity export : page) {
            final ProjectEntity project = Objects.requireNonNull(projectsById.get(export.projectId()), "project");
            final Map<String, List<String>> profile = ExportProfiles.parse(export.formats());
            final Map<String, String> first = new LinkedHashMap<>();
            profile.forEach((type, names) -> first.put(type, names.isEmpty() ? ArchiveService.NO_FORMAT
                    : names.getFirst()));
            final boolean several = profile.values().stream().anyMatch(names -> names.size() > 1);
            result.add(new ArchiveViews.ExportEntry(export.id(), export.exportedAt(),
                    new ActivityViews.ProjectReference(project.id(), project.name()),
                    export.userId() == null ? null : references.get(export.userId()), export.viaToken(),
                    export.tokenName(), Collections.unmodifiableMap(first), several ? profile : null));
        }
        return List.copyOf(result);
    }
}
