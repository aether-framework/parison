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

import de.splatgames.parison.server.common.web.ApiException;
import de.splatgames.parison.server.content.folder.persistence.FolderEntity;
import de.splatgames.parison.server.workspace.project.service.ProjectRole;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/**
 * What one person sees and may change of one project's folder tree, at one moment.
 *
 * <p>Every read path that lists, counts, searches, exports or reports documents or folders asks a lens before it
 * shows anything: {@link #sees(UUID)} for the folder a document or a recorded change sits in, {@link #changes(UUID)}
 * before a change. The top of the project ({@code null}) is open to every member as far as the role reaches. A folder
 * the lens does not know, one deleted since, is seen only by the exempt: the project's owners and administrators, and
 * server administrators.
 *
 * <p>A lens is immutable and thread-safe; it is computed by {@link FolderAccess#lens(java.util.UUID,
 * de.splatgames.parison.server.identity.account.persistence.UserEntity)} and is cheap to ask.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see FolderAccess
 */
public final class FolderLens {

    /**
     * The separator between folder names in a {@linkplain #location(UUID) location}.
     */
    @NotNull
    public static final String SEPARATOR = " › ";

    /**
     * The project.
     */
    @NotNull
    private final UUID projectId;

    /**
     * The person's role in the project.
     */
    @NotNull
    private final ProjectRole role;

    /**
     * Every folder of the project, by id, also those the person does not see.
     */
    @NotNull
    @Unmodifiable
    private final Map<UUID, FolderEntity> folders;

    /**
     * The folders the person sees.
     */
    @NotNull
    @Unmodifiable
    private final Set<UUID> visible;

    /**
     * The folders the person may change, as far as folder rules go; the role is checked separately.
     */
    @NotNull
    @Unmodifiable
    private final Set<UUID> changeable;

    /**
     * Whether the top of the project is seen; {@code false} only for a lens of someone who does not reach the project.
     */
    private final boolean rootVisible;

    /**
     * Whether what sits at the top of the project may be changed as far as the place goes; {@code false} for an agent
     * whose grant reaches only some folders.
     */
    private final boolean rootChangeable;

    /**
     * Whether the lens was narrowed for an agent; a narrowed lens is never exempt, whatever the role.
     */
    private final boolean narrowed;

    /**
     * The folders an agent passes only for single documents its grant lists, outside the folders it reaches: it learns
     * their names and finds the listed documents in them, and nothing else there.
     */
    @NotNull
    @Unmodifiable
    private final Set<UUID> passage;

    /**
     * The single documents an agent's grant lists, which it finds in a folder of {@link #passage}.
     */
    @NotNull
    @Unmodifiable
    private final Set<UUID> listed;

    /**
     * The ids folder rules may name the person by: the person's own and those of their teams; empty for the exempt and
     * for an agent.
     */
    @NotNull
    @Unmodifiable
    private final Set<UUID> principals;

    /**
     * Creates a lens that no rule of a deleted folder names.
     *
     * @param projectId  the project
     * @param role       the person's role
     * @param folders    every folder of the project, by id
     * @param visible    the folders the person sees
     * @param changeable the folders folder rules let the person change
     * @throws NullPointerException if an argument is {@code null}
     */
    FolderLens(@NotNull final UUID projectId,
               @NotNull final ProjectRole role,
               @NotNull final Map<UUID, FolderEntity> folders,
               @NotNull final Set<UUID> visible,
               @NotNull final Set<UUID> changeable) {
        this(projectId, role, folders, visible, changeable, Set.of());
    }

    /**
     * Creates a lens.
     *
     * @param projectId  the project
     * @param role       the person's role
     * @param folders    every folder of the project, by id
     * @param visible    the folders the person sees
     * @param changeable the folders folder rules let the person change
     * @param principals the ids folder rules may name the person by, the person's own and those of their teams
     * @throws NullPointerException if an argument is {@code null}
     */
    FolderLens(@NotNull final UUID projectId,
               @NotNull final ProjectRole role,
               @NotNull final Map<UUID, FolderEntity> folders,
               @NotNull final Set<UUID> visible,
               @NotNull final Set<UUID> changeable,
               @NotNull final Set<UUID> principals) {
        this.principals = Set.copyOf(principals);
        this.projectId = Objects.requireNonNull(projectId, "projectId");
        this.role = Objects.requireNonNull(role, "role");
        this.folders = Map.copyOf(folders);
        this.visible = Set.copyOf(visible);
        this.changeable = Set.copyOf(changeable);
        this.rootVisible = true;
        this.rootChangeable = true;
        this.narrowed = false;
        this.passage = Set.of();
        this.listed = Set.of();
    }

    /**
     * Creates a lens with every field given, for {@link #none(UUID)} and
     * {@link #narrowed(ProjectRole, Set, Set, Set, boolean)}.
     *
     * @param projectId      the project
     * @param role           the role the lens checks changes against
     * @param folders        every folder of the project, by id
     * @param visible        the folders seen
     * @param changeable     the folders whose contents may be changed as far as the place goes
     * @param rootVisible    whether the top of the project is seen
     * @param rootChangeable whether what sits at the top may be changed as far as the place goes
     * @param narrowed       whether the lens is an agent's, which is never exempt
     * @param passage        the folders passed only for listed documents
     * @param listed         the documents listed by themselves
     * @throws NullPointerException if an argument is {@code null}
     */
    private FolderLens(@NotNull final UUID projectId,
                       @NotNull final ProjectRole role,
                       @NotNull final Map<UUID, FolderEntity> folders,
                       @NotNull final Set<UUID> visible,
                       @NotNull final Set<UUID> changeable,
                       final boolean rootVisible,
                       final boolean rootChangeable,
                       final boolean narrowed,
                       @NotNull final Set<UUID> passage,
                       @NotNull final Set<UUID> listed) {
        this.principals = Set.of();
        this.projectId = Objects.requireNonNull(projectId, "projectId");
        this.role = Objects.requireNonNull(role, "role");
        this.folders = Map.copyOf(folders);
        this.visible = Set.copyOf(visible);
        this.changeable = Set.copyOf(changeable);
        this.rootVisible = rootVisible;
        this.rootChangeable = rootChangeable;
        this.narrowed = narrowed;
        this.passage = Set.copyOf(passage);
        this.listed = Set.copyOf(listed);
    }

    /**
     * Returns the lens of someone who does not reach a project: it sees nothing, not even the top, and changes
     * nothing.
     *
     * @param projectId the project
     * @return the lens
     * @throws NullPointerException if {@code projectId} is {@code null}
     */
    @NotNull
    public static FolderLens none(@NotNull final UUID projectId) {
        return new FolderLens(projectId, ProjectRole.VIEWER, Map.of(), Set.of(), Set.of(), false, false, true,
                Set.of(), Set.of());
    }

    /**
     * Returns this lens narrowed for an agent acting for the person it belongs to.
     *
     * <p>The agent sees a folder only where the person does, and only inside the folders its grant reaches (with
     * everything below them) or on the way down to one of them, so it can find them; it changes what sits in a folder
     * only where the person may, inside the folders its grant reaches, and only if its grant allows any change at all.
     * The top of the project stays seen; what sits there may be changed only by a grant that reaches every folder. A
     * narrowed lens is never exempt, so folder rules apply to it even when the person is an owner, through the person's
     * own verdicts.
     *
     * <p>A grant that lists single documents beside its folders reaches a listed document wherever it lies. A folder
     * holding one outside the reached folders, and the folders on the way down to it, are not seen: the agent learns
     * only their names, through {@link #location(UUID)}, and finds only the listed documents in them, through
     * {@link #seesDocument(UUID, UUID)}; their other documents, their files and the folders below them stay hidden,
     * and nothing in them is changed through the lens. Which listed documents the agent reads the effective access
     * decides.
     *
     * @param agentRole the role the agent acts with, never above the person's
     * @param reach     the folders the grant reaches, each with everything below it, or {@code null} for every folder
     * @param along     the folders holding the single documents the grant lists
     * @param listed    the single documents the grant lists
     * @param mayChange whether the grant allows any change in the project
     * @return the narrowed lens
     * @throws NullPointerException if {@code agentRole}, {@code along} or {@code listed} is {@code null}
     */
    @NotNull
    public FolderLens narrowed(@NotNull final ProjectRole agentRole,
                               @Nullable final Set<UUID> reach,
                               @NotNull final Set<UUID> along,
                               @NotNull final Set<UUID> listed,
                               final boolean mayChange) {
        Objects.requireNonNull(agentRole, "agentRole");
        Objects.requireNonNull(along, "along");
        Objects.requireNonNull(listed, "listed");
        final ProjectRole role = agentRole.compareTo(this.role) <= 0 ? agentRole : this.role;
        final Set<UUID> personSees = new HashSet<>();
        final Set<UUID> personChanges = new HashSet<>();
        for (final UUID folderId : this.folders.keySet()) {
            if (this.sees(folderId)) {
                personSees.add(folderId);
            }
            if (this.changes(folderId)) {
                personChanges.add(folderId);
            }
        }
        final Set<UUID> inside = new HashSet<>();
        final Set<UUID> onTheWay = new HashSet<>();
        final Set<UUID> passing = new HashSet<>();
        for (final UUID folderId : this.folders.keySet()) {
            if (reach == null) {
                inside.add(folderId);
                continue;
            }
            final List<FolderEntity> path = this.path(folderId);
            final boolean below = path.stream().anyMatch(folder -> reach.contains(folder.id()))
                    && path.size() <= this.folders.size() && !path.isEmpty() && path.getFirst().parentId() == null;
            if (below) {
                inside.add(folderId);
                path.forEach(folder -> onTheWay.add(folder.id()));
            } else if (along.contains(folderId) && !path.isEmpty() && path.getFirst().parentId() == null) {
                path.forEach(folder -> passing.add(folder.id()));
            }
        }
        final Set<UUID> sees = new HashSet<>(personSees);
        sees.retainAll(reach == null ? inside : union(inside, onTheWay));
        final Set<UUID> changes = new HashSet<>();
        if (mayChange) {
            changes.addAll(personChanges);
            changes.retainAll(inside);
        }
        passing.retainAll(personSees);
        passing.removeAll(sees);
        final boolean passes = reach != null && !passing.isEmpty();
        return new FolderLens(this.projectId, role, this.folders, sees, changes, this.rootVisible,
                mayChange && reach == null && this.rootChangeable && this.changes(null), true,
                passes ? passing : Set.of(), passes ? listed : Set.of());
    }

    /**
     * Joins two sets.
     *
     * @param left  one set
     * @param right the other
     * @return a new set with both
     */
    @NotNull
    private static Set<UUID> union(@NotNull final Set<UUID> left, @NotNull final Set<UUID> right) {
        final Set<UUID> joined = new HashSet<>(left);
        joined.addAll(right);
        return joined;
    }

    /**
     * Returns the project.
     *
     * @return the project id
     */
    @NotNull
    public UUID projectId() {
        return this.projectId;
    }

    /**
     * Returns the person's role in the project.
     *
     * @return the role, {@link ProjectRole#OWNER} for server administrators
     */
    @NotNull
    public ProjectRole role() {
        return this.role;
    }

    /**
     * Tells whether folder rules leave the person out: owners and administrators of the project see and change
     * everything. A lens narrowed for an agent is never exempt.
     *
     * @return {@code true} for a role of {@link ProjectRole#ADMIN} or above, unless the lens is an agent's
     */
    public boolean exempt() {
        return !this.narrowed && this.role.includes(ProjectRole.ADMIN);
    }

    /**
     * Tells whether the person sees a place.
     *
     * @param folderId the folder, or {@code null} for the top of the project
     * @return {@code true} for the top of the project (unless the lens is {@link #none(UUID)}'s), a folder the person
     *         sees, or any folder for the exempt
     */
    public boolean sees(@Nullable final UUID folderId) {
        if (folderId == null) {
            return this.rootVisible;
        }
        return this.exempt() || this.visible.contains(folderId);
    }

    /**
     * Tells whether the person saw what was in a folder that is in the trash, as far as that folder's own rules go;
     * the folders above it are asked on their own.
     *
     * @param restricted whether only some people saw the folder
     * @param viewers    the ids of the people and teams its rules named
     * @return {@code true} for the exempt, and for a person if everybody saw the folder or a rule names them;
     *         {@code false} for an agent, whose grant names no folder in the trash
     * @throws NullPointerException if {@code viewers} is {@code null}
     */
    public boolean sawTrashed(final boolean restricted, @NotNull final Set<UUID> viewers) {
        Objects.requireNonNull(viewers, "viewers");
        if (this.narrowed) {
            return false;
        }
        return this.exempt() || !restricted || this.principals.stream().anyMatch(viewers::contains);
    }

    /**
     * Tells whether a document is found: it sits in a place the lens sees, or it is one an agent's grant lists by
     * itself and sits in a folder the agent passes for it.
     *
     * @param folderId   the document's folder, or {@code null} for the top of the project
     * @param documentId the document
     * @return {@code true} if the document's place is seen or the document is listed and passed to
     */
    public boolean seesDocument(@Nullable final UUID folderId, @NotNull final UUID documentId) {
        return this.sees(folderId) || (folderId != null && this.passage.contains(folderId)
                && this.listed.contains(documentId));
    }

    /**
     * Keeps the documents the lens finds, by {@link #seesDocument(UUID, UUID)}.
     *
     * @param <T>      the item type
     * @param items    the documents
     * @param folder   where a document sits: its folder, or {@code null} for the top of the project
     * @param document a document's id
     * @return the documents found, in their order
     */
    @NotNull
    @Unmodifiable
    public <T> List<T> filterDocuments(@NotNull final List<T> items,
                                       @NotNull final Function<T, UUID> folder,
                                       @NotNull final Function<T, UUID> document) {
        if (this.exempt()) {
            return List.copyOf(items);
        }
        return items.stream().filter(item -> this.seesDocument(folder.apply(item), document.apply(item))).toList();
    }

    /**
     * Tells whether the person may change what sits in a place.
     *
     * @param folderId the folder, or {@code null} for the top of the project
     * @return {@code true} if the role allows changes and the place is open to the person's changes; the top of the
     *         project is open unless the lens is an agent's whose grant reaches only some folders
     */
    public boolean changes(@Nullable final UUID folderId) {
        if (!this.role.includes(ProjectRole.EDITOR)) {
            return false;
        }
        if (folderId == null) {
            return this.rootChangeable;
        }
        if (this.exempt()) {
            return this.folders.containsKey(folderId);
        }
        return this.changeable.contains(folderId);
    }

    /**
     * Returns a folder the person sees.
     *
     * @param folderId the folder
     * @return the folder
     * @throws ApiException with status 404 if the project has no such folder or the person does not see it; the two
     *                      cases read the same, so nobody learns of a folder hidden from them
     */
    @NotNull
    public FolderEntity requireVisible(@NotNull final UUID folderId) {
        final FolderEntity folder = this.folders.get(folderId);
        if (folder == null || !this.sees(folderId)) {
            throw ApiException.notFound("Project " + this.projectId + " has no folder " + folderId);
        }
        return folder;
    }

    /**
     * Checks that the person may change what sits in a place they see.
     *
     * @param folderId the folder, or {@code null} for the top of the project
     * @throws ApiException with status 404 if the person does not see the folder, 403 if they see it but may not
     *                      change it
     */
    public void requireChange(@Nullable final UUID folderId) {
        if (folderId != null) {
            this.requireVisible(folderId);
        }
        if (!this.changes(folderId)) {
            throw ApiException.forbidden(this.role.includes(ProjectRole.EDITOR)
                    ? "Only some people may change what is in this folder; ask a project administrator"
                    : "This needs the role EDITOR in the project; you are " + this.role);
        }
    }

    /**
     * Returns a folder of the project, seen or not.
     *
     * @param folderId the folder
     * @return the folder, or {@code null} if the project has none with that id
     */
    @Nullable
    public FolderEntity folder(@NotNull final UUID folderId) {
        return this.folders.get(folderId);
    }

    /**
     * Returns every folder of the project, also those the person does not see.
     *
     * @return the folders, by id
     */
    @NotNull
    @Unmodifiable
    public Map<UUID, FolderEntity> all() {
        return this.folders;
    }

    /**
     * Returns the folders the person sees.
     *
     * @return the folders, in id order
     */
    @NotNull
    @Unmodifiable
    public List<FolderEntity> visibleFolders() {
        return this.folders.values().stream().filter(folder -> this.sees(folder.id()))
                .sorted((left, right) -> left.id().compareTo(right.id())).toList();
    }

    /**
     * Returns the ids of the folders the person sees.
     *
     * @return the ids
     */
    @NotNull
    @Unmodifiable
    public Set<UUID> visibleIds() {
        return this.exempt() ? this.folders.keySet() : this.visible;
    }

    /**
     * Keeps the items that sit in a place the person sees.
     *
     * @param <T>    the item type
     * @param items  the items
     * @param folder where an item sits: its folder, or {@code null} for the top of the project
     * @return the items the person sees, in their order
     */
    @NotNull
    @Unmodifiable
    public <T> List<T> filter(@NotNull final List<T> items, @NotNull final Function<T, UUID> folder) {
        if (this.exempt()) {
            return List.copyOf(items);
        }
        return items.stream().filter(item -> this.sees(folder.apply(item))).toList();
    }

    /**
     * Returns the folders from the top of the project down to a folder.
     *
     * @param folderId the folder, or {@code null} for the top of the project
     * @return the folders, the given one last; empty for the top or a folder the project does not have
     */
    @NotNull
    @Unmodifiable
    public List<FolderEntity> path(@Nullable final UUID folderId) {
        final List<FolderEntity> path = new ArrayList<>();
        UUID current = folderId;
        while (current != null && path.size() <= this.folders.size()) {
            final FolderEntity folder = this.folders.get(current);
            if (folder == null) {
                break;
            }
            path.add(folder);
            current = folder.parentId();
        }
        Collections.reverse(path);
        return List.copyOf(path);
    }

    /**
     * Returns where a place is, for people.
     *
     * <p>The location is the names of the folders from the top of the project down, joined by
     * {@value #SEPARATOR}, such as {@code Chapters › 01 Harbor}. It never names a folder the person does not see,
     * since a folder is only seen together with every folder above it; an agent also learns the names of the folders
     * it passes for a document its grant lists. It is meant to be shown, never parsed.
     *
     * @param folderId the folder, or {@code null} for the top of the project
     * @return the location; empty for the top of the project
     */
    @NotNull
    public String location(@Nullable final UUID folderId) {
        final StringBuilder location = new StringBuilder();
        for (final FolderEntity folder : this.path(folderId)) {
            if (!this.sees(folder.id()) && !this.passage.contains(folder.id())) {
                return "";
            }
            if (!location.isEmpty()) {
                location.append(SEPARATOR);
            }
            location.append(folder.name());
        }
        return location.toString();
    }

    /**
     * Returns the names from the top of the project down to a folder, for exported paths.
     *
     * @param folderId the folder, or {@code null} for the top of the project
     * @return the names, the given folder's last
     */
    @NotNull
    @Unmodifiable
    public List<String> names(@Nullable final UUID folderId) {
        return this.path(folderId).stream().map(FolderEntity::name).toList();
    }
}
