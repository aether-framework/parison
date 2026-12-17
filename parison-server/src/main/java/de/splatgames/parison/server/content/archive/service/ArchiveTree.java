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

package de.splatgames.parison.server.content.archive.service;

import de.splatgames.parison.module.api.StableIds;
import de.splatgames.parison.module.api.data.JsonNodeOps;
import de.splatgames.parison.server.common.ids.OrderedIds;
import de.splatgames.parison.server.common.names.EntryNames;
import de.splatgames.parison.server.common.names.ExportPaths;
import de.splatgames.parison.server.common.names.PathProblem;
import de.splatgames.parison.server.common.web.ApiException;
import de.splatgames.parison.server.common.web.ProblemType;
import de.splatgames.parison.server.content.archive.dto.ArchiveViews;
import de.splatgames.parison.server.content.archive.persistence.KnownIds;
import de.splatgames.parison.server.content.asset.persistence.AssetStore;
import de.splatgames.parison.server.content.document.persistence.DocumentEntity;
import de.splatgames.parison.server.content.folder.persistence.FolderEntity;
import de.splatgames.parison.server.content.folder.persistence.FolderRepository;
import de.splatgames.parison.server.content.folder.persistence.FolderRuleEntity;
import de.splatgames.parison.server.content.folder.persistence.FolderRuleRepository;
import de.splatgames.parison.server.content.folder.service.FolderLens;
import de.splatgames.parison.server.identity.account.persistence.UserEntity;
import de.splatgames.parison.server.identity.account.persistence.UserRepository;
import de.splatgames.parison.server.identity.securitylog.service.SecurityEventKind;
import de.splatgames.parison.server.identity.securitylog.service.SecurityEvents;
import de.splatgames.parison.server.workspace.organization.persistence.TeamEntity;
import de.splatgames.parison.server.workspace.organization.persistence.TeamProjectEntity;
import de.splatgames.parison.server.workspace.organization.persistence.TeamProjectRepository;
import de.splatgames.parison.server.workspace.organization.persistence.TeamRepository;
import de.splatgames.parison.server.workspace.project.persistence.ProjectEntity;
import de.splatgames.parison.server.workspace.project.persistence.ProjectRepository;
import de.splatgames.parison.server.workspace.project.service.ProjectRole;
import de.splatgames.parison.server.workspace.project.service.ProjectService;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;
import org.springframework.stereotype.Component;

/**
 * The folder side of archives: the access rules an export writes, and the plan and creation of an import's folders.
 *
 * <h2>Access rules</h2>
 * Only an export by one of the project's owners or administrators carries who may see and change a restricted folder,
 * since only they may read it; teams are written by name and people by username. An import restores the restriction
 * itself whenever the importer may set access in the new project, which an importer who owns it always may. Of the
 * teams and people it names, it keeps those that reach the new project: a team with a role in it, a person with a
 * role in it. The others are dropped with a note, so the folder is never opened to more people than the archive
 * allowed; a restriction left without anyone named is for the project's owners and administrators only.
 *
 * <h2>Ids</h2>
 * An import keeps an archive's id for a folder or document where that is safe: the id is a valid id of the kind this
 * server creates, appears once in the archive, and {@link KnownIds} does not know it. Otherwise the entry gets a new
 * id. So an archive restored on another server keeps its ids, and the same archive imported twice on one server gives
 * two projects with ids of their own.
 *
 * <h2>Names</h2>
 * Names are checked by the rules of the live tree. Two entries of one folder whose names clash, as an archive from
 * before the tree or one put together by hand may hold, are kept apart by adding {@code " (2)"}, {@code " (3)"} in id
 * order, with a note.
 *
 * <p>The component is thread-safe; each method runs in the caller's transaction.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Component
public class ArchiveTree {

    /**
     * How many places beyond the limits a refusal lists by path.
     */
    static final int LISTED_VIOLATIONS = PathProblem.LISTED;

    /**
     * The archive path prefix of folders' access files.
     */
    private static final String DATA_FOLDERS = ArchiveManifest.DATA + "/folders/";

    /**
     * Stores folders.
     */
    @NotNull
    private final FolderRepository folders;

    /**
     * Stores access rules.
     */
    @NotNull
    private final FolderRuleRepository rules;

    /**
     * Reads teams.
     */
    @NotNull
    private final TeamRepository teams;

    /**
     * Reads the teams that have a role in a project.
     */
    @NotNull
    private final TeamProjectRepository teamProjects;

    /**
     * Reads people.
     */
    @NotNull
    private final UserRepository users;

    /**
     * Checks project roles.
     */
    @NotNull
    private final ProjectService projects;

    /**
     * Stores projects.
     */
    @NotNull
    private final ProjectRepository projectRepository;

    /**
     * Tells which ids the server knows.
     */
    @NotNull
    private final KnownIds knownIds;

    /**
     * Writes the security log.
     */
    @NotNull
    private final SecurityEvents events;

    /**
     * The source of ids and times.
     */
    @NotNull
    private final Clock clock;

    /**
     * Creates the component.
     *
     * @param folders           stores folders
     * @param rules             stores access rules
     * @param teams             reads teams
     * @param teamProjects      reads the teams that have a role in a project
     * @param users             reads people
     * @param projects          checks project roles
     * @param projectRepository stores projects
     * @param knownIds          tells which ids the server knows
     * @param events            writes the security log
     * @param clock             the source of ids and times
     * @throws NullPointerException if an argument is {@code null}
     */
    public ArchiveTree(@NotNull final FolderRepository folders,
                       @NotNull final FolderRuleRepository rules,
                       @NotNull final TeamRepository teams,
                       @NotNull final TeamProjectRepository teamProjects,
                       @NotNull final UserRepository users,
                       @NotNull final ProjectService projects,
                       @NotNull final ProjectRepository projectRepository,
                       @NotNull final KnownIds knownIds,
                       @NotNull final SecurityEvents events,
                       @NotNull final Clock clock) {
        this.folders = Objects.requireNonNull(folders, "folders");
        this.rules = Objects.requireNonNull(rules, "rules");
        this.teams = Objects.requireNonNull(teams, "teams");
        this.teamProjects = Objects.requireNonNull(teamProjects, "teamProjects");
        this.users = Objects.requireNonNull(users, "users");
        this.projects = Objects.requireNonNull(projects, "projects");
        this.projectRepository = Objects.requireNonNull(projectRepository, "projectRepository");
        this.knownIds = Objects.requireNonNull(knownIds, "knownIds");
        this.events = Objects.requireNonNull(events, "events");
        this.clock = Objects.requireNonNull(clock, "clock");
    }

    // ------------------------------------------------------------------------------------------------------ export

    /**
     * Returns the access rules an export writes.
     *
     * @param lens    the exporting person's lens
     * @param visible the folders being exported
     * @return the rules of each restricted folder, by folder id; empty unless the person is an owner or administrator
     */
    @NotNull
    @Unmodifiable
    Map<UUID, ArchiveManifest.Access> accessOf(@NotNull final FolderLens lens,
                                               @NotNull final List<FolderEntity> visible) {
        if (!lens.exempt()) {
            return Map.of();
        }
        final List<FolderEntity> restricted = visible.stream()
                .filter(folder -> folder.viewRestricted() || folder.changeRestricted()).toList();
        if (restricted.isEmpty()) {
            return Map.of();
        }
        final List<FolderRuleEntity> all = this.rules.findByFolderIdIn(restricted.stream().map(FolderEntity::id)
                .toList());
        final Set<UUID> teamIds = new HashSet<>();
        final Set<UUID> userIds = new HashSet<>();
        for (final FolderRuleEntity rule : all) {
            (rule.principalKind() == FolderRuleEntity.PrincipalKind.TEAM ? teamIds : userIds).add(rule.principalId());
        }
        final Map<UUID, String> teamNames = this.teams.findAllById(teamIds).stream()
                .collect(Collectors.toMap(TeamEntity::id, TeamEntity::name));
        final Map<UUID, String> usernames = this.users.findAllById(userIds).stream()
                .collect(Collectors.toMap(UserEntity::id, UserEntity::username));
        final Map<UUID, ArchiveManifest.Access> result = new HashMap<>();
        for (final FolderEntity folder : restricted) {
            final List<FolderRuleEntity> own = all.stream().filter(rule -> rule.folderId().equals(folder.id()))
                    .toList();
            result.put(folder.id(), new ArchiveManifest.Access(
                    side(folder.viewRestricted(), own, FolderRuleEntity.Scope.VIEW, teamNames, usernames),
                    side(folder.changeRestricted(), own, FolderRuleEntity.Scope.CHANGE, teamNames, usernames)));
        }
        return Map.copyOf(result);
    }

    /**
     * Describes one side of a folder's rules for the archive.
     *
     * @param restricted whether the side is restricted
     * @param own        the folder's rules
     * @param scope      the side
     * @param teamNames  the names of the teams the rules name, by id
     * @param usernames  the usernames of the people the rules name, by id
     * @return the side, empty if it is not restricted
     */
    @NotNull
    private static Optional<ArchiveManifest.Side> side(final boolean restricted,
                                                       @NotNull final List<FolderRuleEntity> own,
                                                       @NotNull final FolderRuleEntity.Scope scope,
                                                       @NotNull final Map<UUID, String> teamNames,
                                                       @NotNull final Map<UUID, String> usernames) {
        if (!restricted) {
            return Optional.empty();
        }
        final List<String> teamList = new ArrayList<>();
        final List<String> people = new ArrayList<>();
        for (final FolderRuleEntity rule : own) {
            if (rule.scope() != scope) {
                continue;
            }
            final String name = rule.principalKind() == FolderRuleEntity.PrincipalKind.TEAM
                    ? teamNames.get(rule.principalId()) : usernames.get(rule.principalId());
            if (name != null) {
                (rule.principalKind() == FolderRuleEntity.PrincipalKind.TEAM ? teamList : people).add(name);
            }
        }
        teamList.sort(Comparator.naturalOrder());
        people.sort(Comparator.naturalOrder());
        return Optional.of(new ArchiveManifest.Side(teamList, people));
    }

    /**
     * Refuses an export of a project that keeps its limits while something to export breaks them.
     *
     * @param project   the project
     * @param lens      the exporting person's lens
     * @param visible   the folders to export
     * @param documents the documents to export
     * @param keptFiles the kept files to export
     * @throws ApiException with status 422 and {@link ProblemType#PATH_LIMIT}, listing what breaks the limits
     */
    void requireExportWithinLimits(@NotNull final ProjectEntity project,
                                   @NotNull final FolderLens lens,
                                   @NotNull final List<FolderEntity> visible,
                                   @NotNull final List<DocumentEntity> documents,
                                   @NotNull final List<AssetStore.Asset> keptFiles) {
        if (project.pathLimitsLiftedAt() != null) {
            return;
        }
        final List<PathProblem.Place> found = new ArrayList<>();
        for (final FolderEntity folder : visible) {
            violation(lens.names(folder.id()), true, found);
        }
        for (final DocumentEntity document : documents) {
            final List<String> names = new ArrayList<>(lens.names(document.folderId()));
            names.add(document.name());
            violation(names, false, found);
        }
        for (final AssetStore.Asset file : keptFiles) {
            final List<String> names = new ArrayList<>(lens.names(file.folderId()));
            names.add(file.name());
            violation(names, false, found);
        }
        if (!found.isEmpty()) {
            throw beyondLimits("The project", found, "rename or move them (the project settings list them), or "
                    + "lift the limits, then export again");
        }
    }

    // ------------------------------------------------------------------------------------------------------ import

    /**
     * Plans an import's folders and documents: checks the tree, chooses ids and free names, and checks the limits.
     *
     * @param manifest the archive's manifest in the current format version
     * @return the plan
     * @throws ApiException with status 422 if a folder or document has no id or one used twice, a parent or folder
     *                      that is not in the archive, folders inside each other, an invalid name, or, unless the
     *                      archive lifted them, places beyond the path limits ({@link ProblemType#PATH_LIMIT})
     */
    @NotNull
    Plan plan(@NotNull final ArchiveManifest manifest) {
        final Map<String, ArchiveManifest.Folder> byId = new LinkedHashMap<>();
        final Set<String> documentIds = new HashSet<>();
        for (final ArchiveManifest.Folder folder : manifest.folders()) {
            if (folder.id().isEmpty() || byId.put(folder.id(), folder) != null) {
                throw ApiException.invalid("The archive lists the folder id \"" + folder.id() + "\" twice or empty");
            }
            EntryNames.require("folder name \"" + folder.name() + "\" in the archive", folder.name());
        }
        for (final ArchiveManifest.Document document : manifest.documents()) {
            if (document.id().isEmpty() || byId.containsKey(document.id()) || !documentIds.add(document.id())) {
                throw ApiException.invalid("The archive lists the document id \"" + document.id() + "\" twice or "
                        + "empty");
            }
            EntryNames.require("document name \"" + document.name() + "\" in the archive", document.name());
            if (document.folder().isPresent() && !byId.containsKey(document.folder().get())) {
                throw ApiException.invalid("The document \"" + document.name() + "\" sits in the folder "
                        + document.folder().get() + ", which the archive does not list");
            }
        }
        final Map<String, Integer> depths = new HashMap<>();
        for (final ArchiveManifest.Folder folder : manifest.folders()) {
            depths.put(folder.id(), depth(folder, byId));
        }
        final Map<String, UUID> ids = this.ids(manifest);
        final List<ArchiveManifest.Folder> ordered = new ArrayList<>(manifest.folders());
        ordered.sort(Comparator.comparing((ArchiveManifest.Folder folder) -> depths.get(folder.id()))
                .thenComparing(ArchiveManifest.Folder::id));
        final Map<String, Set<String>> taken = new HashMap<>();
        final List<ArchiveViews.Note> notes = new ArrayList<>();
        final Map<String, PlannedFolder> plannedFolders = new LinkedHashMap<>();
        final Map<String, List<String>> namesOf = new HashMap<>();
        namesOf.put("", List.of());
        for (final ArchiveManifest.Folder folder : ordered) {
            final String parent = folder.parent().orElse("");
            final String name = free(folder.name(), taken.computeIfAbsent(parent, key -> new HashSet<>()),
                    namesOf.get(parent), true, notes);
            final List<String> names = new ArrayList<>(namesOf.get(parent));
            names.add(name);
            namesOf.put(folder.id(), List.copyOf(names));
            plannedFolders.put(folder.id(), new PlannedFolder(folder.id(), ids.get(folder.id()),
                    folder.parent().map(ids::get).orElse(null), name, List.copyOf(names)));
        }
        final List<ArchiveManifest.Document> documents = new ArrayList<>(manifest.documents());
        documents.sort(Comparator.comparing(ArchiveManifest.Document::id));
        final List<PlannedDocument> plannedDocuments = new ArrayList<>();
        for (final ArchiveManifest.Document document : documents) {
            final String parent = document.folder().orElse("");
            final String name = free(document.name(), taken.computeIfAbsent(parent, key -> new HashSet<>()),
                    namesOf.get(parent), false, notes);
            final List<String> names = new ArrayList<>(namesOf.get(parent));
            names.add(name);
            plannedDocuments.add(new PlannedDocument(document, ids.get(document.id()),
                    document.folder().map(ids::get).orElse(null), name, List.copyOf(names)));
        }
        if (!manifest.pathLimitsLifted()) {
            final List<PathProblem.Place> found = new ArrayList<>();
            plannedFolders.values().forEach(folder -> violation(folder.names(), true, found));
            plannedDocuments.forEach(document -> violation(document.names(), false, found));
            if (!found.isEmpty()) {
                throw beyondLimits("The archive", found, "shorten them in the exporting project, or lift its "
                        + "limits there, and export again");
            }
        }
        return new Plan(List.copyOf(plannedFolders.values()), plannedDocuments, notes);
    }

    /**
     * Creates the planned folders in a new project, with their access rules where the importer may set them.
     *
     * @param project the new project
     * @param plan    the plan
     * @param entries reads the archive's entries below {@code .parison/} by path; {@code null} for an entry the
     *                archive does not have
     * @param user    the importer
     * @param notes   receives a sentence for every rule left out
     * @throws ApiException with status 422 if an access file is not valid
     */
    void create(@NotNull final ProjectEntity project,
                @NotNull final Plan plan,
                @NotNull final Function<String, byte[]> entries,
                @NotNull final UserEntity user,
                @NotNull final List<ArchiveViews.Note> notes) {
        final Instant now = this.clock.instant();
        final boolean mayRestrict = this.projects.roleOf(project.id(), user)
                .filter(role -> role.compareTo(ProjectRole.ADMIN) >= 0).isPresent();
        final Map<String, TeamEntity> projectTeams = new HashMap<>();
        for (final TeamEntity team : this.teams.findAllById(this.teamProjects.findByProjectId(project.id()).stream()
                .map(TeamProjectEntity::teamId).toList())) {
            projectTeams.put(EntryNames.key(team.name()), team);
        }
        for (final PlannedFolder planned : plan.folders()) {
            final FolderEntity folder = new FolderEntity(planned.id(), project.id(), planned.parent(), planned.name(),
                    now, user.id());
            final String path = String.join("/", planned.names());
            final byte[] data = entries.apply(DATA_FOLDERS + planned.archiveId() + ".json");
            final List<FolderRuleEntity> wanted = new ArrayList<>();
            ArchiveManifest.Access access = null;
            if (data != null) {
                access = ArchiveManifest.Access.CODEC.parse(JsonNodeOps.INSTANCE, ArchiveService.parse(data,
                        DATA_FOLDERS + planned.archiveId() + ".json")).getOrThrow(message -> ApiException.invalid(
                        "The access of the folder \"" + path + "\" in the archive is invalid: " + message));
                if (!mayRestrict) {
                    notes.add(ArchiveViews.Note.restrictionDropped(path));
                    access = null;
                }
            }
            if (access != null) {
                final List<String> teamsLeft = new ArrayList<>();
                final List<String> peopleLeft = new ArrayList<>();
                access.view().ifPresent(side -> wanted.addAll(this.resolve(planned.id(), FolderRuleEntity.Scope.VIEW,
                        side, project, projectTeams, teamsLeft, peopleLeft)));
                access.change().ifPresent(side -> wanted.addAll(this.resolve(planned.id(),
                        FolderRuleEntity.Scope.CHANGE, side, project, projectTeams, teamsLeft, peopleLeft)));
                folder.restrict(access.view().isPresent(), access.change().isPresent(), now, user.id());
                if (!teamsLeft.isEmpty() || !peopleLeft.isEmpty()) {
                    notes.add(ArchiveViews.Note.accessLeftOut(path, teamsLeft, peopleLeft));
                }
            }
            this.folders.save(folder);
            if (access != null) {
                this.folders.flush();
                this.rules.saveAll(wanted);
                this.events.event(SecurityEventKind.FOLDER_ACCESS_CHANGED).actor(user).detail("project", project.id())
                        .detail("folder", path).detail("change", "set")
                        .detail("view", access.view().isPresent() ? "restricted" : "open")
                        .detail("viewTeams", joined(wanted, FolderRuleEntity.Scope.VIEW,
                                FolderRuleEntity.PrincipalKind.TEAM, access.view()))
                        .detail("viewPeople", joined(wanted, FolderRuleEntity.Scope.VIEW,
                                FolderRuleEntity.PrincipalKind.USER, access.view()))
                        .detail("edit", access.change().isPresent() ? "restricted" : "open")
                        .detail("editTeams", joined(wanted, FolderRuleEntity.Scope.CHANGE,
                                FolderRuleEntity.PrincipalKind.TEAM, access.change()))
                        .detail("editPeople", joined(wanted, FolderRuleEntity.Scope.CHANGE,
                                FolderRuleEntity.PrincipalKind.USER, access.change())).record();
            }
        }
        this.folders.flush();
    }

    /**
     * Lifts the limits of a new project, because the archive's project had lifted them.
     *
     * @param project the new project
     * @param user    the importer
     */
    void liftLimits(@NotNull final ProjectEntity project, @NotNull final UserEntity user) {
        project.liftPathLimits(true, this.clock.instant(), user.id());
        this.projectRepository.saveAndFlush(project);
        this.events.event(SecurityEventKind.PATH_LIMITS_CHANGED).actor(user).detail("project", project.id())
                .detail("lifted", true).record();
    }

    /**
     * Turns one side of an archived restriction into rules of the new project.
     *
     * @param folderId     the new folder's id
     * @param scope        the side
     * @param side         whom the archive names
     * @param project      the new project
     * @param projectTeams the teams with a role in the project, by name key
     * @param teamsLeft    receives the name of every team left out, once
     * @param peopleLeft   receives the username of everyone left out, once
     * @return the rules for those who reach the project
     */
    @NotNull
    private List<FolderRuleEntity> resolve(@NotNull final UUID folderId,
                                           @NotNull final FolderRuleEntity.Scope scope,
                                           @NotNull final ArchiveManifest.Side side,
                                           @NotNull final ProjectEntity project,
                                           @NotNull final Map<String, TeamEntity> projectTeams,
                                           @NotNull final List<String> teamsLeft,
                                           @NotNull final List<String> peopleLeft) {
        final List<FolderRuleEntity> result = new ArrayList<>();
        final Set<UUID> seen = new HashSet<>();
        for (final String name : side.teams()) {
            final TeamEntity team = projectTeams.get(EntryNames.key(name));
            if (team == null) {
                addOnce(teamsLeft, name);
            } else if (seen.add(team.id())) {
                result.add(new FolderRuleEntity(UUID.fromString(OrderedIds.next(this.clock)), folderId, scope,
                        FolderRuleEntity.PrincipalKind.TEAM, team.id()));
            }
        }
        for (final String username : side.people()) {
            final UserEntity person = this.users.findByUsername(username).orElse(null);
            if (person == null || this.projects.roleOf(project.id(), person).isEmpty()) {
                addOnce(peopleLeft, username);
            } else if (seen.add(person.id())) {
                result.add(new FolderRuleEntity(UUID.fromString(OrderedIds.next(this.clock)), folderId, scope,
                        FolderRuleEntity.PrincipalKind.USER, person.id()));
            }
        }
        return result;
    }

    /**
     * Adds a name to a list unless it is there already.
     *
     * @param list the list
     * @param name the name
     */
    private static void addOnce(@NotNull final List<String> list, @NotNull final String name) {
        if (!list.contains(name)) {
            list.add(name);
        }
    }

    /**
     * Joins the names on one side of imported rules for the security log.
     *
     * @param wanted the rules
     * @param scope  the side
     * @param kind   teams or people
     * @param side   the archived side, empty if the side is open
     * @return the archived names that were kept, or {@code null} for none
     */
    @Nullable
    private String joined(@NotNull final List<FolderRuleEntity> wanted,
                          @NotNull final FolderRuleEntity.Scope scope,
                          @NotNull final FolderRuleEntity.PrincipalKind kind,
                          @NotNull final Optional<ArchiveManifest.Side> side) {
        if (side.isEmpty()) {
            return null;
        }
        final Set<UUID> ids = wanted.stream().filter(rule -> rule.scope() == scope && rule.principalKind() == kind)
                .map(FolderRuleEntity::principalId).collect(Collectors.toSet());
        final List<String> names = kind == FolderRuleEntity.PrincipalKind.TEAM
                ? this.teams.findAllById(ids).stream().map(TeamEntity::name).sorted().toList()
                : this.users.findAllById(ids).stream().map(UserEntity::username).sorted().toList();
        return names.isEmpty() ? null : String.join(", ", names);
    }

    /**
     * Chooses the ids of an import's folders and documents.
     *
     * @param manifest the manifest
     * @return the new id per archive id
     */
    @NotNull
    private Map<String, UUID> ids(@NotNull final ArchiveManifest manifest) {
        final List<String> all = new ArrayList<>();
        manifest.folders().forEach(folder -> all.add(folder.id()));
        manifest.documents().forEach(document -> all.add(document.id()));
        final Set<UUID> candidates = all.stream().filter(StableIds::isValid).map(UUID::fromString)
                .collect(Collectors.toSet());
        final Set<UUID> known = candidates.isEmpty() ? Set.of() : this.knownIds.among(candidates);
        final Map<String, UUID> result = new HashMap<>();
        for (final String id : all) {
            final boolean keep = StableIds.isValid(id) && !known.contains(UUID.fromString(id));
            result.put(id, keep ? UUID.fromString(id) : UUID.fromString(OrderedIds.next(this.clock)));
        }
        return result;
    }

    /**
     * Returns how deep a folder of the archive lies.
     *
     * @param folder the folder
     * @param byId   the archive's folders by id
     * @return 1 for a folder at the top
     * @throws ApiException with status 422 if its parent is not in the archive or folders lie inside each other
     */
    private static int depth(@NotNull final ArchiveManifest.Folder folder,
                             @NotNull final Map<String, ArchiveManifest.Folder> byId) {
        int depth = 1;
        ArchiveManifest.Folder current = folder;
        while (current.parent().isPresent()) {
            final ArchiveManifest.Folder parent = byId.get(current.parent().get());
            if (parent == null) {
                throw ApiException.invalid("The folder \"" + current.name() + "\" sits in the folder "
                        + current.parent().get() + ", which the archive does not list");
            }
            depth++;
            if (depth > byId.size()) {
                throw ApiException.invalid("The folder \"" + folder.name() + "\" lies inside itself in the archive");
            }
            current = parent;
        }
        return depth;
    }

    /**
     * Returns a name that is free in a folder of the plan, and takes it.
     *
     * @param name     the name wanted
     * @param taken    the name keys taken in the folder; the chosen one is added
     * @param above    the names of the folders above, for the note
     * @param isFolder whether the entry is a folder, for the note
     * @param notes    receives a note if a number was added
     * @return the name, with the smallest free number from 2 on if it was taken
     */
    @NotNull
    private static String free(@NotNull final String name,
                               @NotNull final Set<String> taken,
                               @NotNull final List<String> above,
                               final boolean isFolder,
                               @NotNull final List<ArchiveViews.Note> notes) {
        String candidate = name;
        int number = 2;
        while (!taken.add(EntryNames.key(candidate))) {
            candidate = EntryNames.numbered(name, number);
            number++;
        }
        if (!candidate.equals(name)) {
            notes.add(ArchiveViews.Note.numbered(String.join("/", above), isFolder ? "folder" : "document", name,
                    candidate));
        }
        return candidate;
    }

    /**
     * Adds a place to a list of violations if it breaks a limit.
     *
     * @param names    the names from the top down to the place
     * @param isFolder whether the place is a folder
     * @param found    receives the place
     */
    private static void violation(@NotNull final List<String> names,
                                  final boolean isFolder,
                                  @NotNull final List<PathProblem.Place> found) {
        final PathProblem problem = ExportPaths.check(names, isFolder);
        if (problem != null) {
            found.add(problem.at(ExportPaths.path(names)));
        }
    }

    /**
     * Builds the refusal for places beyond the limits.
     *
     * @param subject what breaks them, such as {@code "The archive"}
     * @param found   the places
     * @param advice  what to do, the end of the sentence
     * @return the exception, with status 422, {@link ProblemType#PATH_LIMIT} and the places in the member
     *         {@code places}
     */
    @NotNull
    private static ApiException beyondLimits(@NotNull final String subject,
                                             @NotNull final List<PathProblem.Place> found,
                                             @NotNull final String advice) {
        final List<String> sentences = new ArrayList<>(found.size());
        for (final PathProblem.Place place : found) {
            sentences.add(place.path() + " " + new PathProblem(place.kind(), place.value(), place.limit()).sentence());
        }
        sentences.sort(Comparator.naturalOrder());
        final List<String> listed = sentences.subList(0, Math.min(sentences.size(), LISTED_VIOLATIONS));
        final String more = sentences.size() > listed.size() ? "; and " + (sentences.size() - listed.size())
                + " more" : "";
        return PathProblem.refusal(false, subject + " has " + found.size() + (found.size() == 1 ? " place"
                : " places") + " beyond the limits on exported paths, so it would not unpack on Windows: "
                + String.join("; ", listed) + more + ". To go on, " + advice + ".", found);
    }

    /**
     * What an import will create.
     *
     * @param folders   the folders, each after its parent
     * @param documents the documents, in archive id order
     * @param notes     a sentence for every name a number was added to
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record Plan(@NotNull @Unmodifiable List<PlannedFolder> folders,
                @NotNull @Unmodifiable List<PlannedDocument> documents,
                @NotNull @Unmodifiable List<ArchiveViews.Note> notes) {

        /**
         * Copies the lists.
         *
         * @throws NullPointerException if a component is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        Plan {
            folders = List.copyOf(folders);
            documents = List.copyOf(documents);
            notes = List.copyOf(notes);
        }
    }

    /**
     * A folder an import creates.
     *
     * @param archiveId the folder's id in the archive
     * @param id        its id in the new project
     * @param parent    its parent's id in the new project, or {@code null} at the top
     * @param name      its name, with a number added if it clashed
     * @param names     the names from the top down to it
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record PlannedFolder(@NotNull String archiveId,
                         @NotNull UUID id,
                         @Nullable UUID parent,
                         @NotNull String name,
                         @NotNull @Unmodifiable List<String> names) {
    }

    /**
     * A document an import creates.
     *
     * @param archived the document as the archive lists it
     * @param id       its id in the new project
     * @param folder   its folder's id in the new project, or {@code null} at the top
     * @param name     its name, with a number added if it clashed
     * @param names    the names from the top down to it
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record PlannedDocument(@NotNull ArchiveManifest.Document archived,
                           @NotNull UUID id,
                           @Nullable UUID folder,
                           @NotNull String name,
                           @NotNull @Unmodifiable List<String> names) {
    }
}
