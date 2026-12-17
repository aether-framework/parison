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

import de.splatgames.parison.module.api.ModuleId;
import de.splatgames.parison.module.api.document.DocumentDefinition;
import de.splatgames.parison.server.common.web.ApiException;
import de.splatgames.parison.server.content.archive.dto.ArchiveViews;
import de.splatgames.parison.server.content.archive.persistence.ExportProfileEntity;
import de.splatgames.parison.server.content.archive.persistence.ExportProfileRepository;
import de.splatgames.parison.server.content.archive.service.ArchiveService;
import de.splatgames.parison.server.identity.account.persistence.UserEntity;
import de.splatgames.parison.server.platform.modules.loading.ModuleRegistry;
import de.splatgames.parison.server.workspace.project.persistence.ProjectModuleEntity;
import de.splatgames.parison.server.workspace.project.persistence.ProjectRepository;
import de.splatgames.parison.server.workspace.project.service.ProjectRole;
import de.splatgames.parison.server.workspace.project.service.ProjectService;
import java.time.Clock;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.NavigableMap;
import java.util.Objects;
import java.util.Set;
import java.util.SortedMap;
import java.util.TreeMap;
import java.util.UUID;
import java.util.stream.Collectors;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Reads and saves a project's export settings: the formats an export writes per document type.
 *
 * <p>Every member reads them; editors and above save them. Saving checks every format against what the type offers
 * on this server (its own formats and those installed modules contribute) and refuses formats that would write over
 * each other; a contributed format is accepted even while the project does not use its module, since turning the
 * module on brings it back. An export reads the settings leniently by {@link ExportFormats}' rules, so a format that
 * is gone never fails an export.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see ExportFormats
 */
@Service
public class ExportProfiles {

    /**
     * Reads and writes the stored JSON.
     */
    private static final JsonMapper MAPPER = JsonMapper.builder().build();

    /**
     * The saved settings.
     */
    @NotNull
    private final ExportProfileRepository profiles;

    /**
     * The projects, for roles and modules.
     */
    @NotNull
    private final ProjectService projects;

    /**
     * The project rows, locked while settings are saved.
     */
    @NotNull
    private final ProjectRepository projectRows;

    /**
     * The installed modules.
     */
    @NotNull
    private final ModuleRegistry registry;

    /**
     * The clock for the save time.
     */
    @NotNull
    private final Clock clock;

    /**
     * Creates the service.
     *
     * @param profiles    the saved settings
     * @param projects    the projects
     * @param projectRows the project rows, locked while settings are saved
     * @param registry    the installed modules
     * @param clock       the clock
     */
    public ExportProfiles(@NotNull final ExportProfileRepository profiles,
                          @NotNull final ProjectService projects,
                          @NotNull final ProjectRepository projectRows,
                          @NotNull final ModuleRegistry registry,
                          @NotNull final Clock clock) {
        this.profiles = Objects.requireNonNull(profiles, "profiles");
        this.projects = Objects.requireNonNull(projects, "projects");
        this.projectRows = Objects.requireNonNull(projectRows, "projectRows");
        this.registry = Objects.requireNonNull(registry, "registry");
        this.clock = Objects.requireNonNull(clock, "clock");
    }

    /**
     * Returns a project's export settings and what an export writes with them now.
     *
     * @param projectId the project
     * @param user      the reader, any member
     * @return the settings
     * @throws ApiException with status 404 if the project does not exist or the user is no member
     */
    @NotNull
    @Transactional(readOnly = true)
    public ArchiveViews.ExportProfile read(@NotNull final UUID projectId, @NotNull final UserEntity user) {
        this.projects.require(projectId, user, ProjectRole.VIEWER);
        return this.view(projectId, user);
    }

    /**
     * Replaces a project's export settings for the document types of the modules the project uses.
     *
     * <p>Saved settings of types whose module the project does not use now are kept, so they come back with the
     * module. Saves of one project are serialized: the project's row is locked while the settings are read and written.
     *
     * @param projectId the project
     * @param formats   the formats per document type, keyed {@code <module>:<type>}
     * @param user      who saves, an editor or above
     * @return the settings as saved
     * @throws ApiException with status 404 if the project does not exist or the user is no member, 403 below editor,
     *                      422 if a type is not one of the project's, a format is unknown or named twice, or two
     *                      formats of a type would write over each other (type format-collision)
     */
    @NotNull
    @Transactional
    public ArchiveViews.ExportProfile write(@NotNull final UUID projectId,
                                            @Nullable final Map<String, List<String>> formats,
                                            @NotNull final UserEntity user) {
        this.projects.require(projectId, user, ProjectRole.EDITOR);
        if (formats == null) {
            throw ApiException.invalid("Send the formats per document type, for example {\"formats\": "
                    + "{\"core.translation:table\": [\"csv\"]}}");
        }
        final SortedMap<String, DocumentDefinition<?>> types = ExportFormats.types(this.registry,
                this.enabled(projectId, user));
        final SortedMap<String, List<String>> checked = new TreeMap<>();
        for (final Map.Entry<String, List<String>> choice : formats.entrySet()) {
            checked.put(choice.getKey(), this.check(types, choice.getKey(), choice.getValue()));
        }
        this.lock(projectId);
        final NavigableMap<String, List<String>> stored = new TreeMap<>(this.saved(projectId));
        stored.navigableKeySet().removeIf(type -> types.containsKey(type));
        stored.putAll(checked);
        this.store(projectId, stored, user);
        return this.view(projectId, user);
    }

    /**
     * Saves the formats of one document type in a project's export settings and keeps every other type's.
     *
     * <p>Saves of one project are serialized, so two people who change two types at the same time keep both changes.
     *
     * @param projectId the project
     * @param type      the document type, {@code <module>:<type>}
     * @param formats   the formats in the order to write them; empty for Parison's data only
     * @param user      who saves, an editor or above
     * @return the settings as saved
     * @throws ApiException under the conditions of {@link #write(UUID, Map, UserEntity)}
     */
    @NotNull
    @Transactional
    public ArchiveViews.ExportProfile writeType(@NotNull final UUID projectId,
                                                @NotNull final String type,
                                                @Nullable final List<String> formats,
                                                @NotNull final UserEntity user) {
        this.projects.require(projectId, user, ProjectRole.EDITOR);
        final List<String> checked = this.check(ExportFormats.types(this.registry, this.enabled(projectId, user)), type,
                formats);
        this.lock(projectId);
        final SortedMap<String, List<String>> stored = new TreeMap<>(this.saved(projectId));
        stored.put(type, checked);
        this.store(projectId, stored, user);
        return this.view(projectId, user);
    }

    /**
     * Checks the formats of one type before they are saved.
     *
     * @param types   the project's document types
     * @param type    the type id
     * @param formats the format names
     * @return the names as checked
     * @throws ApiException with status 422 per {@link #write(UUID, Map, UserEntity)}
     */
    @NotNull
    @Unmodifiable
    private List<String> check(@NotNull final SortedMap<String, DocumentDefinition<?>> types,
                               @NotNull final String type,
                               @Nullable final List<String> formats) {
        final DocumentDefinition<?> definition = types.get(type);
        if (definition == null) {
            throw ApiException.invalid("The project has no document type " + type
                    + "; use <module>:<type>, for example core.translation:table");
        }
        if (formats == null) {
            throw ApiException.invalid("The document type " + type + " needs a list of formats; send an empty list "
                    + "for Parison's data only");
        }
        final List<ExportFormats.Option> offered = ExportFormats.offered(definition, this.registry);
        final List<ExportFormats.Option> named = ExportFormats.strict(definition, formats, offered, offered);
        ExportFormats.requireNoCollision(type, named);
        return named.stream().map(ExportFormats.Option::name).toList();
    }

    /**
     * Locks a project's row until the transaction ends, so saves of its settings never interleave.
     *
     * @param projectId the project
     * @throws ApiException with status 404 if the project is gone
     */
    private void lock(@NotNull final UUID projectId) {
        if (this.projectRows.lockById(projectId).isEmpty()) {
            throw ApiException.notFound("The project " + projectId + " does not exist");
        }
    }

    /**
     * Writes a project's settings.
     *
     * @param projectId the project
     * @param formats   the formats per type id
     * @param user      who saves
     */
    private void store(@NotNull final UUID projectId,
                       @NotNull final SortedMap<String, List<String>> formats,
                       @NotNull final UserEntity user) {
        final String json = MAPPER.writeValueAsString(formats);
        final ExportProfileEntity saved = this.profiles.findById(projectId).orElse(null);
        if (saved == null) {
            this.profiles.save(new ExportProfileEntity(projectId, json, this.clock.instant(), user.id()));
        } else {
            saved.change(json, this.clock.instant(), user.id());
        }
    }

    /**
     * Returns a project's saved settings, as saved.
     *
     * @param projectId the project
     * @return the format names per document type; empty if the project saved none
     */
    @NotNull
    @Unmodifiable
    public Map<String, List<String>> saved(@NotNull final UUID projectId) {
        return this.profiles.findById(projectId).map(entity -> parse(entity.formats())).orElse(Map.of());
    }

    /**
     * Describes the settings of a project for a member.
     *
     * @param projectId the project
     * @param user      the member
     * @return the saved and the effective formats
     */
    @NotNull
    private ArchiveViews.ExportProfile view(@NotNull final UUID projectId, @NotNull final UserEntity user) {
        final Set<ModuleId> enabled = this.enabled(projectId, user);
        final Map<String, List<String>> saved = this.saved(projectId);
        final SortedMap<String, List<ExportFormats.Option>> effective = ExportFormats.resolve(
                ExportFormats.types(this.registry, enabled), saved, Map.of(), this.registry, enabled);
        final Map<String, List<String>> names = new TreeMap<>();
        effective.forEach((type, options) -> names.put(type, options.stream().map(ExportFormats.Option::name)
                .toList()));
        return new ArchiveViews.ExportProfile(saved, names);
    }

    /**
     * Returns the modules a project uses.
     *
     * @param projectId the project
     * @param user      a member
     * @return their ids
     */
    @NotNull
    private Set<ModuleId> enabled(@NotNull final UUID projectId, @NotNull final UserEntity user) {
        return this.projects.modules(projectId, user).stream().map(ProjectModuleEntity::moduleId)
                .filter(ModuleId::isValid).map(ModuleId::of).collect(Collectors.toUnmodifiableSet());
    }

    /**
     * Reads stored settings.
     *
     * <p>Each value is a list of names; a single name, as an export recorded before settings had lists, counts as a
     * list of that name, and {@code none} as the empty list. Anything else is left out.
     *
     * @param json the compact JSON object
     * @return the names per type id, in key order
     */
    @NotNull
    @Unmodifiable
    static Map<String, List<String>> parse(@NotNull final String json) {
        final JsonNode tree;
        try {
            tree = MAPPER.readTree(json);
        } catch (final JacksonException exception) {
            return Map.of();
        }
        final SortedMap<String, List<String>> parsed = new TreeMap<>();
        for (final Map.Entry<String, JsonNode> entry : tree.properties()) {
            final JsonNode value = entry.getValue();
            if (value.isString()) {
                parsed.put(entry.getKey(), ArchiveService.NO_FORMAT.equals(value.stringValue()) ? List.of()
                        : List.of(value.stringValue()));
            } else if (value.isArray()) {
                final List<String> names = new ArrayList<>();
                value.forEach(name -> {
                    if (name.isString()) {
                        names.add(name.stringValue());
                    }
                });
                parsed.put(entry.getKey(), List.copyOf(names));
            }
        }
        return Collections.unmodifiableSortedMap(parsed);
    }
}
