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

package de.splatgames.parison.server.workspace.activity.service;

import de.splatgames.parison.module.api.manifest.ModuleManifest;
import de.splatgames.parison.server.common.web.ApiException;
import de.splatgames.parison.server.content.folder.service.FolderAccess;
import de.splatgames.parison.server.identity.account.dto.AccountViews;
import de.splatgames.parison.server.identity.account.persistence.UserEntity;
import de.splatgames.parison.server.identity.account.service.UserReferences;
import de.splatgames.parison.server.platform.modules.loading.InstalledModule;
import de.splatgames.parison.server.platform.modules.loading.ModuleRegistry;
import de.splatgames.parison.server.workspace.activity.dto.ActivityViews;
import de.splatgames.parison.server.workspace.project.persistence.ProjectEntity;
import de.splatgames.parison.server.workspace.project.persistence.ProjectRepository;
import de.splatgames.parison.server.workspace.project.service.ProjectRole;
import de.splatgames.parison.server.workspace.project.service.ProjectService;
import jakarta.persistence.EntityManager;
import jakarta.persistence.Query;
import java.time.Clock;
import java.time.DateTimeException;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.time.zone.ZoneOffsetTransition;
import java.time.zone.ZoneRules;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.TreeMap;
import java.util.UUID;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Counts the document changes per local day, grouped by module, project, user or kind of change.
 *
 * <h2>Days</h2>
 * The window is the last {@code days} calendar days in the requested time zone, today included: from the start of
 * the first day up to the start of tomorrow. A day starts at the first instant of its date in that zone, so a day
 * with a daylight saving change has 23 or 25 hours. A change counts on the date it has in that zone.
 *
 * <h2>Counting</h2>
 * The database counts: one query reads the changes of the window through the index on {@code changed_at} and returns
 * one row per day and group, never one per change. The local date of a change is its UTC epoch second plus the zone's
 * offset at that instant, divided by the seconds of a day; the query switches the offset at every transition of the
 * zone inside the window, so the dates are exact for every zone the Java runtime knows, independent of the time zone
 * data of the database.
 *
 * <h2>Access</h2>
 * Only changes in projects the user is a member of count, in every project for server administrators, as
 * {@link ProjectService#list(UserEntity)} does.
 *
 * <p>Every public method runs in its own read-only transaction. The service is thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see ActivityGroup
 */
@Service
public class DailyActivity {

    /**
     * The number of days when the request names none.
     */
    public static final int DEFAULT_DAYS = 30;

    /**
     * The largest number of days, a leap year.
     */
    public static final int MAX_DAYS = 366;

    /**
     * The seconds of a day without a daylight saving change, the unit of epoch days.
     */
    private static final int SECONDS_PER_DAY = 86_400;

    /**
     * Runs the counting query.
     */
    @NotNull
    private final EntityManager entityManager;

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
     * Resolves who made changes.
     */
    @NotNull
    private final UserReferences users;

    /**
     * The installed modules, for their display names.
     */
    @NotNull
    private final ModuleRegistry registry;

    /**
     * The source of today's date.
     */
    @NotNull
    private final Clock clock;

    /**
     * Leaves out changes in folders hidden from the user.
     */
    @NotNull
    private final FolderAccess folders;

    /**
     * Creates the service.
     *
     * @param entityManager     runs the counting query
     * @param projects          checks access to a single project
     * @param projectRepository stores projects
     * @param users             resolves who made changes
     * @param registry          the installed modules
     * @param clock             the source of today's date
     * @param folders           leaves out changes in folders hidden from the user
     * @throws NullPointerException if an argument is {@code null}
     */
    public DailyActivity(@NotNull final EntityManager entityManager,
                         @NotNull final ProjectService projects,
                         @NotNull final ProjectRepository projectRepository,
                         @NotNull final UserReferences users,
                         @NotNull final ModuleRegistry registry,
                         @NotNull final Clock clock,
                         @NotNull final FolderAccess folders) {
        this.folders = Objects.requireNonNull(folders, "folders");
        this.entityManager = Objects.requireNonNull(entityManager, "entityManager");
        this.projects = Objects.requireNonNull(projects, "projects");
        this.projectRepository = Objects.requireNonNull(projectRepository, "projectRepository");
        this.users = Objects.requireNonNull(users, "users");
        this.registry = Objects.requireNonNull(registry, "registry");
        this.clock = Objects.requireNonNull(clock, "clock");
    }

    /**
     * Counts the document changes per day of the last days in the projects a user can see, leaving out changes of
     * documents in folders hidden from the user and changes of folders.
     *
     * @param user      the acting user
     * @param days      the number of days including today, or {@code null} for {@value #DEFAULT_DAYS}
     * @param group     the name of an {@link ActivityGroup}, or {@code null} for {@link ActivityGroup#MODULE}
     * @param zone      the IANA time zone id the days are counted in, or {@code null} for UTC
     * @param projectId only changes of this project, or {@code null} for every project the user can see
     * @return the days, oldest first, and one series per group key that has changes, ordered by key
     * @throws ApiException with status 404 if {@code projectId} names a project that does not exist or the user is no
     *                      member of, 422 if {@code days} is not between 1 and {@value #MAX_DAYS}, {@code group} names
     *                      no group or {@code zone} no time zone
     */
    @NotNull
    @Transactional(readOnly = true)
    public ActivityViews.Daily daily(@NotNull final UserEntity user,
                                     @Nullable final Integer days,
                                     @Nullable final String group,
                                     @Nullable final String zone,
                                     @Nullable final UUID projectId) {
        final int count = days == null ? DEFAULT_DAYS : days;
        if (count < 1 || count > MAX_DAYS) {
            throw ApiException.invalid("The number of days must be between 1 and " + MAX_DAYS + "; it is " + count);
        }
        final ActivityGroup grouping = group(group);
        final ZoneId zoneId = zone(zone);
        if (projectId != null) {
            this.projects.require(projectId, user, ProjectRole.VIEWER);
        }
        final LocalDate today = LocalDate.ofInstant(this.clock.instant(), zoneId);
        final LocalDate first = today.minusDays(count - 1L);
        final Instant start = first.atStartOfDay(zoneId).toInstant();
        final Instant end = today.plusDays(1).atStartOfDay(zoneId).toInstant();
        final List<Object[]> rows = this.count(user, grouping, zoneId, start, end, projectId);
        final Map<String, Named> names = this.names(grouping, rows);
        final Map<String, long[]> counts = new TreeMap<>();
        final Map<String, String> labels = new HashMap<>();
        for (final Object[] row : rows) {
            final long index = ((Number) row[0]).longValue() - first.toEpochDay();
            if (index < 0 || index >= count) {
                continue;
            }
            final String raw = (String) row[1];
            final Named named = raw == null ? Named.NOBODY : names.getOrDefault(raw, Named.NOBODY);
            labels.putIfAbsent(named.key(), named.label());
            counts.computeIfAbsent(named.key(), ignored -> new long[count])[(int) index] += ((Number) row[2])
                    .longValue();
        }
        final List<String> dates = new ArrayList<>(count);
        for (int day = 0; day < count; day++) {
            dates.add(first.plusDays(day).toString());
        }
        final List<ActivityViews.Series> series = new ArrayList<>(counts.size());
        for (final Map.Entry<String, long[]> entry : counts.entrySet()) {
            series.add(new ActivityViews.Series(entry.getKey(), Objects.requireNonNull(labels.get(entry.getKey()),
                    "label"), Arrays.stream(entry.getValue()).boxed().toList()));
        }
        return new ActivityViews.Daily(dates, series);
    }

    /**
     * Runs the counting query.
     *
     * @param user      the acting user
     * @param grouping  what to group by
     * @param zoneId    the time zone of the days
     * @param start     the start of the first day
     * @param end       the start of the day after today
     * @param projectId only changes of this project, or {@code null} for every project the user can see
     * @return one row per local epoch day and raw group value: the epoch day, the group column as text or
     *         {@code null}, and the number of changes
     */
    @NotNull
    @SuppressWarnings("unchecked")
    private List<Object[]> count(@NotNull final UserEntity user,
                                 @NotNull final ActivityGroup grouping,
                                 @NotNull final ZoneId zoneId,
                                 @NotNull final Instant start,
                                 @NotNull final Instant end,
                                 @Nullable final UUID projectId) {
        final ZoneRules rules = zoneId.getRules();
        final List<Instant> transitions = new ArrayList<>();
        final List<Integer> offsets = new ArrayList<>();
        offsets.add(rules.getOffset(start).getTotalSeconds());
        ZoneOffsetTransition transition = rules.nextTransition(start);
        while (transition != null && transition.getInstant().isBefore(end)) {
            transitions.add(transition.getInstant());
            offsets.add(transition.getOffsetAfter().getTotalSeconds());
            transition = rules.nextTransition(transition.getInstant());
        }
        final StringBuilder offset = new StringBuilder();
        if (transitions.isEmpty()) {
            offset.append('(').append(offsets.getFirst()).append(')');
        } else {
            offset.append("case");
            for (int index = 0; index < transitions.size(); index++) {
                offset.append(" when c.changed_at < :transition").append(index).append(" then (")
                        .append(offsets.get(index)).append(')');
            }
            offset.append(" else (").append(offsets.getLast()).append(") end");
        }
        final StringBuilder sql = new StringBuilder("select d.day_number, d.group_key, count(*) from (select ")
                .append("(cast(floor(extract(epoch from c.changed_at)) as bigint) + ").append(offset).append(") / ")
                .append(SECONDS_PER_DAY).append(" as day_number, cast(c.").append(grouping.column())
                .append(" as varchar(64)) as group_key from document_change c ")
                .append("where c.changed_at >= :start and c.changed_at < :end and c.subject = 'DOCUMENT'");
        final FolderAccess.RowScope scope = this.folders.rows(user, projectId);
        if (!scope.all()) {
            sql.append(" and ").append(scope.condition("c.project_id", "c.folder_id", "c.module_id"));
        }
        if (projectId != null) {
            sql.append(" and c.project_id = :projectId");
        } else if (!user.administrator()) {
            sql.append(" and c.project_id in (select a.project_id from project_access a where a.user_id = :userId)");
        }
        sql.append(") d group by d.day_number, d.group_key");
        final Query query = this.entityManager.createNativeQuery(sql.toString())
                .setParameter("start", start).setParameter("end", end);
        for (int index = 0; index < transitions.size(); index++) {
            query.setParameter("transition" + index, transitions.get(index));
        }
        if (projectId != null) {
            query.setParameter("projectId", projectId);
        } else if (!user.administrator()) {
            query.setParameter("userId", user.id());
        }
        if (!scope.all()) {
            query.setParameter("scopeOpen", scope.openParameter()).setParameter("scopeSeen", scope.seenParameter());
            if (!scope.hiddenModules().isEmpty()) {
                query.setParameter("scopeHiddenModules", scope.hiddenModulesParameter());
            }
            if (!scope.rootless().isEmpty()) {
                query.setParameter("scopeRootless", scope.rootlessParameter());
            }
            if (scope.limitsProjects()) {
                query.setParameter("scopeProjects", scope.projectsParameter());
            }
        }
        return (List<Object[]>) query.getResultList();
    }

    /**
     * Resolves the raw group values of the rows to series keys and labels.
     *
     * @param grouping what the rows are grouped by
     * @param rows     the rows of the counting query
     * @return the key and label of every raw value that is not {@code null}; a user id without account maps to
     *         {@link Named#NOBODY}
     */
    @NotNull
    private Map<String, Named> names(@NotNull final ActivityGroup grouping, @NotNull final List<Object[]> rows) {
        final List<String> raws = rows.stream().map(row -> (String) row[1]).filter(Objects::nonNull).distinct()
                .toList();
        final Map<String, Named> result = new HashMap<>();
        switch (grouping) {
            case MODULE -> {
                final Map<String, String> displayNames = new HashMap<>();
                for (final InstalledModule module : this.registry.modules()) {
                    final ModuleManifest manifest = module.manifest();
                    if (manifest != null) {
                        displayNames.putIfAbsent(manifest.id().value(), manifest.displayName());
                    }
                }
                raws.forEach(raw -> result.put(raw, new Named(raw, displayNames.getOrDefault(raw, raw))));
            }
            case PROJECT -> {
                final Map<String, String> projectNames = new HashMap<>();
                for (final ProjectEntity project : this.projectRepository.findAllById(raws.stream()
                        .map(UUID::fromString).toList())) {
                    projectNames.put(project.id().toString(), project.name());
                }
                raws.forEach(raw -> result.put(raw, new Named(raw, projectNames.getOrDefault(raw, raw))));
            }
            case USER -> {
                final Map<UUID, AccountViews.UserReference> references = this.users.of(raws.stream()
                        .map(UUID::fromString).toList());
                for (final String raw : raws) {
                    final AccountViews.UserReference reference = references.get(UUID.fromString(raw));
                    result.put(raw, reference == null ? Named.NOBODY
                            : new Named(reference.username(), reference.displayName()));
                }
            }
            case KIND -> raws.forEach(raw -> result.put(raw, new Named(raw, raw)));
        }
        return result;
    }

    /**
     * Parses the requested grouping.
     *
     * @param group the name of an {@link ActivityGroup}, or {@code null} for {@link ActivityGroup#MODULE}
     * @return the grouping
     * @throws ApiException with status 422 if {@code group} names no grouping
     */
    @NotNull
    private static ActivityGroup group(@Nullable final String group) {
        if (group == null) {
            return ActivityGroup.MODULE;
        }
        for (final ActivityGroup candidate : ActivityGroup.values()) {
            if (candidate.name().equals(group)) {
                return candidate;
            }
        }
        throw ApiException.invalid("There is no group \"" + group + "\"; use MODULE, PROJECT, USER or KIND");
    }

    /**
     * Parses the requested time zone.
     *
     * @param zone the time zone id, or {@code null} for UTC
     * @return the zone
     * @throws ApiException with status 422 if {@code zone} is no time zone id
     */
    @NotNull
    private static ZoneId zone(@Nullable final String zone) {
        if (zone == null) {
            return ZoneOffset.UTC;
        }
        try {
            return ZoneId.of(zone);
        } catch (final DateTimeException exception) {
            throw ApiException.invalid("\"" + zone + "\" is not a time zone; use an IANA time zone id such as "
                    + "Europe/Berlin or UTC");
        }
    }

    /**
     * The key and label of one series.
     *
     * @param key   the stable key of the series
     * @param label the text users see for it
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record Named(@NotNull String key, @NotNull String label) {

        /**
         * The series of changes whose user no longer exists.
         */
        static final Named NOBODY = new Named("", "");
    }
}
