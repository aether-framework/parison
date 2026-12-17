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

package de.splatgames.parison.server.content.template.service;

import de.splatgames.parison.module.api.LocalizedText;
import de.splatgames.parison.module.api.ModuleDefinition;
import de.splatgames.parison.module.api.template.FolderTemplate;
import de.splatgames.parison.module.api.template.FolderTemplateCheck;
import de.splatgames.parison.module.api.template.TemplateProblem;
import de.splatgames.parison.server.common.ids.OrderedIds;
import de.splatgames.parison.server.common.names.ExportPaths;
import de.splatgames.parison.server.common.web.ApiException;
import de.splatgames.parison.server.common.web.ProblemType;
import de.splatgames.parison.server.content.template.dto.FolderTemplateViews;
import de.splatgames.parison.server.content.template.persistence.FolderTemplateEntity;
import de.splatgames.parison.server.content.template.persistence.FolderTemplateRepository;
import de.splatgames.parison.server.content.template.persistence.ModuleTemplateSwitchEntity;
import de.splatgames.parison.server.content.template.persistence.ModuleTemplateSwitchRepository;
import de.splatgames.parison.server.identity.account.persistence.UserEntity;
import de.splatgames.parison.server.identity.account.persistence.UserRepository;
import de.splatgames.parison.server.platform.modules.loading.InstalledModule;
import de.splatgames.parison.server.platform.modules.loading.ModuleRegistry;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * The folder templates the server offers, and their administration.
 *
 * <h2>Sources</h2>
 * Templates come from two places on the server. Server administrators upload them: the YAML is checked before it is
 * stored, a template with problems is refused with every problem, and a stored one can be replaced by a corrected file,
 * turned off and on, and deleted. Modules ship them in their jars: the module scanner checks them when it loads the
 * module, and administrators can turn each off and on; a shipped template is offered until it is turned off. A
 * person creating a project can also read in a file of their own, which is checked here and used for that project
 * only, see {@link TemplateApplier}.
 *
 * <h2>Checking</h2>
 * {@link #check(String)} applies the rules of {@link FolderTemplate#read(String)} and one rule of the server's own:
 * every folder's exported path, in every language of the template, keeps the project limit of
 * {@value ExportPaths#MAX_LENGTH} characters, because a project starts with that limit. Uploaded templates are checked
 * again whenever they are read, so a template that a newer server reads differently shows its problems instead of
 * being offered.
 *
 * <h2>Ids</h2>
 * An uploaded template is named by its UUID, a shipped one by its module id and its name in the jar joined by a colon
 * ({@code core.translation:by-scene}); the two never collide, since a UUID holds no colon.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see TemplateApplier
 */
@Service
public class FolderTemplates {

    /**
     * The installed modules.
     */
    @NotNull
    private final ModuleRegistry modules;

    /**
     * Stores uploaded templates.
     */
    @NotNull
    private final FolderTemplateRepository uploaded;

    /**
     * Stores the switches of shipped templates.
     */
    @NotNull
    private final ModuleTemplateSwitchRepository switches;

    /**
     * Names who changed a template.
     */
    @NotNull
    private final UserRepository users;

    /**
     * The source of timestamps and ids.
     */
    @NotNull
    private final Clock clock;

    /**
     * Creates the service.
     *
     * @param modules  the installed modules
     * @param uploaded stores uploaded templates
     * @param switches stores the switches of shipped templates
     * @param users    names who changed a template
     * @param clock    the source of timestamps and ids
     * @throws NullPointerException if an argument is {@code null}
     */
    public FolderTemplates(@NotNull final ModuleRegistry modules,
                           @NotNull final FolderTemplateRepository uploaded,
                           @NotNull final ModuleTemplateSwitchRepository switches,
                           @NotNull final UserRepository users,
                           @NotNull final Clock clock) {
        this.modules = Objects.requireNonNull(modules, "modules");
        this.uploaded = Objects.requireNonNull(uploaded, "uploaded");
        this.switches = Objects.requireNonNull(switches, "switches");
        this.users = Objects.requireNonNull(users, "users");
        this.clock = Objects.requireNonNull(clock, "clock");
    }

    // ----------------------------------------------------------------------------------------------------- checking

    /**
     * Checks a template's text by the format's rules and the project limit on exported paths.
     *
     * @param source the YAML
     * @return the template, or every problem in file order
     * @throws NullPointerException if {@code source} is {@code null}
     */
    @NotNull
    public static FolderTemplateCheck check(@NotNull final String source) {
        final FolderTemplateCheck read = FolderTemplate.read(Objects.requireNonNull(source, "source"));
        if (!read.ok()) {
            return read;
        }
        final FolderTemplate template = read.require();
        final Set<String> languages = new LinkedHashSet<>();
        languages.add("");
        collectLanguages(template.folders(), languages);
        final List<TemplateProblem> problems = new ArrayList<>();
        final List<String> lines = lines(source);
        pathProblems(template.folders(), List.of(), "/folders", languages, lines, problems);
        if (problems.isEmpty()) {
            return read;
        }
        problems.sort(Comparator.comparingInt(TemplateProblem::line).thenComparingInt(TemplateProblem::column));
        return new FolderTemplateCheck(null, problems);
    }

    /**
     * Checks a template's text and converts the outcome into its response form.
     *
     * @param source the YAML, or {@code null}
     * @return the outcome; a missing text is a problem of kind {@code empty}
     */
    @NotNull
    public FolderTemplateViews.Check checkView(@Nullable final String source) {
        final FolderTemplateCheck check = check(source == null ? "" : source);
        return view(check, "", null, null);
    }

    /**
     * Adds every language the folders are translated into.
     *
     * @param folders   the folders of one place
     * @param languages receives the language tags
     */
    private static void collectLanguages(@NotNull final List<FolderTemplate.Folder> folders,
                                         @NotNull final Set<String> languages) {
        for (final FolderTemplate.Folder folder : folders) {
            languages.addAll(folder.name().translations().keySet());
            collectLanguages(folder.folders(), languages);
        }
    }

    /**
     * Reports every folder whose exported path is too long in a language, once per folder.
     *
     * @param folders   the folders of one place
     * @param parents   the parent folders' names by language, from the top down
     * @param path      the pointer of the list
     * @param languages the languages, the empty string for the names as written
     * @param lines     the source's lines
     * @param problems  receives the problems
     */
    private static void pathProblems(@NotNull final List<FolderTemplate.Folder> folders,
                                     @NotNull final List<LocalizedText> parents,
                                     @NotNull final String path,
                                     @NotNull final Set<String> languages,
                                     @NotNull final List<String> lines,
                                     @NotNull final List<TemplateProblem> problems) {
        for (int index = 0; index < folders.size(); index++) {
            final FolderTemplate.Folder folder = folders.get(index);
            final List<LocalizedText> chain = new ArrayList<>(parents);
            chain.add(folder.name());
            final String pointer = path + "/" + index;
            for (final String language : languages) {
                final List<String> names = chain.stream().map(name -> language.isEmpty() ? name.text()
                        : name.in(language)).toList();
                final int length = ExportPaths.path(names).length();
                if (length > ExportPaths.MAX_LENGTH) {
                    final String excerpt = folder.line() <= lines.size() ? lines.get(folder.line() - 1) : "";
                    problems.add(new TemplateProblem(folder.line(), folder.column(), pointer,
                            TemplateProblem.Kind.PATH_TOO_LONG, Map.of("length", Integer.toString(length), "max",
                            Integer.toString(ExportPaths.MAX_LENGTH), "language", language), "This folder's "
                            + "exported path " + (language.isEmpty() ? "" : "in " + language + " ") + "has " + length
                            + " characters; a project allows " + ExportPaths.MAX_LENGTH + ", so an export can be "
                            + "unpacked on Windows; shorten the names on the way", excerpt));
                    break;
                }
            }
            pathProblems(folder.folders(), chain, pointer + "/folders", languages, lines, problems);
        }
    }

    /**
     * Splits a text into lines at {@code \n}, {@code \r\n} and {@code \r}, after a byte order mark.
     *
     * @param text the text
     * @return the lines without their breaks
     */
    @NotNull
    private static List<String> lines(@NotNull final String text) {
        final String body = text.startsWith("﻿") ? text.substring(1) : text;
        final List<String> lines = new ArrayList<>();
        int start = 0;
        int index = 0;
        while (index < body.length()) {
            final char character = body.charAt(index);
            if (character == '\n' || character == '\r') {
                lines.add(body.substring(start, index));
                final boolean pair = character == '\r' && index + 1 < body.length() && body.charAt(index + 1) == '\n';
                index += pair ? 2 : 1;
                start = index;
            } else {
                index++;
            }
        }
        lines.add(body.substring(start));
        return lines;
    }

    // ------------------------------------------------------------------------------------------------------ reading

    /**
     * Lists the templates people creating a project are offered.
     *
     * @return the uploaded templates by name, then the shipped ones in the modules' load order; only those that can
     *         be used and are turned on
     */
    @NotNull
    @Transactional(readOnly = true)
    public List<FolderTemplateViews.Template> offered() {
        final List<FolderTemplateViews.Template> offered = new ArrayList<>();
        for (final FolderTemplateEntity entity : this.uploaded.findAllByOrderByNameAscIdAsc()) {
            final FolderTemplateCheck check = check(entity.source());
            if (entity.enabled() && check.ok()) {
                offered.add(FolderTemplateViews.Template.of(entity.id().toString(), FolderTemplateViews.Origin.SERVER,
                        null, check.require()));
            }
        }
        for (final Shipped shipped : this.shipped()) {
            if (shipped.enabled() && shipped.check().ok()) {
                offered.add(FolderTemplateViews.Template.of(shipped.key(), FolderTemplateViews.Origin.MODULE,
                        shipped.module(), shipped.check().require()));
            }
        }
        return offered;
    }

    /**
     * Finds a template people are offered, by its id.
     *
     * @param id the template's id
     * @return the template, or empty if no template of that id is offered
     */
    @NotNull
    @Transactional(readOnly = true)
    public Optional<FolderTemplate> findOffered(@NotNull final String id) {
        Objects.requireNonNull(id, "id");
        final UUID uuid = uuid(id);
        if (uuid != null) {
            return this.uploaded.findById(uuid).filter(FolderTemplateEntity::enabled)
                    .map(entity -> check(entity.source())).filter(FolderTemplateCheck::ok)
                    .map(FolderTemplateCheck::require);
        }
        return this.shipped().stream().filter(shipped -> shipped.key().equals(id) && shipped.enabled()
                && shipped.check().ok()).map(shipped -> shipped.check().require()).findFirst();
    }

    /**
     * Lists every template for server administrators: the uploaded ones by name, then the shipped ones in the modules'
     * load order, each with its problems and its switch.
     *
     * @param actor the administrator
     * @return the templates
     * @throws ApiException with status 403 if {@code actor} is no active administrator
     */
    @NotNull
    @Transactional(readOnly = true)
    public List<FolderTemplateViews.Managed> managed(@NotNull final UserEntity actor) {
        requireAdministrator(actor);
        final List<FolderTemplateViews.Managed> managed = new ArrayList<>();
        for (final FolderTemplateEntity entity : this.uploaded.findAllByOrderByNameAscIdAsc()) {
            managed.add(this.managed(entity));
        }
        for (final Shipped shipped : this.shipped()) {
            final ModuleTemplateSwitchEntity row = this.switches.findById(shipped.key()).orElse(null);
            final FolderTemplateViews.Check check = view(shipped.check(), shipped.key(),
                    FolderTemplateViews.Origin.MODULE, shipped.module());
            managed.add(new FolderTemplateViews.Managed(shipped.key(), FolderTemplateViews.Origin.MODULE,
                    shipped.module(), shipped.name(), check.template(), check.problems(), shipped.enabled(),
                    row == null ? null : row.updatedAt(), row == null ? null : this.nameOf(row.updatedBy()), null,
                    null));
        }
        return managed;
    }

    // ----------------------------------------------------------------------------------------------------- changing

    /**
     * Uploads a template, offered from the start.
     *
     * @param actor  the administrator
     * @param source the YAML
     * @return the stored template, or the problems that refused it; nothing is stored then
     * @throws ApiException with status 403 if {@code actor} is no active administrator
     */
    @NotNull
    @Transactional
    public FolderTemplateViews.Upload upload(@NotNull final UserEntity actor, @Nullable final String source) {
        requireAdministrator(actor);
        final String text = source == null ? "" : source;
        final FolderTemplateCheck check = check(text);
        final FolderTemplateViews.Check view = view(check, "", FolderTemplateViews.Origin.SERVER, null);
        if (!check.ok()) {
            return new FolderTemplateViews.Upload(null, view.problems());
        }
        final FolderTemplateEntity entity = this.uploaded.saveAndFlush(new FolderTemplateEntity(
                UUID.fromString(OrderedIds.next(this.clock)), check.require().name().text(), text,
                this.clock.instant(), actor.id()));
        return new FolderTemplateViews.Upload(this.managed(entity), List.of());
    }

    /**
     * Replaces an uploaded template's text with a corrected one; whether it is offered stays as it was.
     *
     * @param actor   the administrator
     * @param id      the template's id
     * @param source  the YAML
     * @param version the version the correction is based on
     * @return the stored template, or the problems that refused the correction; nothing changes then
     * @throws ApiException with status 403 if {@code actor} is no active administrator, 404 if there is no uploaded
     *                      template of that id, 409 if the version is outdated, 422 if the version is missing
     */
    @NotNull
    @Transactional
    public FolderTemplateViews.Upload replace(@NotNull final UserEntity actor,
                          @NotNull final String id,
                          @Nullable final String source,
                          @Nullable final Long version) {
        requireAdministrator(actor);
        final FolderTemplateEntity entity = this.requireUploaded(id);
        requireVersion(entity, version);
        final String text = source == null ? "" : source;
        final FolderTemplateCheck check = check(text);
        final FolderTemplateViews.Check view = view(check, id, FolderTemplateViews.Origin.SERVER, null);
        if (!check.ok()) {
            return new FolderTemplateViews.Upload(null, view.problems());
        }
        entity.replace(check.require().name().text(), text, this.clock.instant(), actor.id());
        return new FolderTemplateViews.Upload(this.managed(this.uploaded.saveAndFlush(entity)), List.of());
    }

    /**
     * Turns a template's offer on or off.
     *
     * @param actor   the administrator
     * @param id      the template's id, uploaded or shipped
     * @param enabled whether people creating a project are offered it
     * @param version for an uploaded template, the version the change is based on
     * @return the template after the change
     * @throws ApiException with status 403 if {@code actor} is no active administrator, 404 if there is no template of
     *                      that id, 409 if the version of an uploaded template is outdated, 422 if it is missing
     */
    @NotNull
    @Transactional
    public FolderTemplateViews.Managed setEnabled(@NotNull final UserEntity actor,
                                                  @NotNull final String id,
                                                  final boolean enabled,
                                                  @Nullable final Long version) {
        requireAdministrator(actor);
        final Instant now = this.clock.instant();
        if (uuid(id) != null) {
            final FolderTemplateEntity entity = this.requireUploaded(id);
            requireVersion(entity, version);
            if (entity.enabled() != enabled) {
                entity.enable(enabled, now, actor.id());
            }
            return this.managed(this.uploaded.saveAndFlush(entity));
        }
        final Shipped shipped = this.shipped().stream().filter(candidate -> candidate.key().equals(id)).findFirst()
                .orElseThrow(() -> ApiException.notFound("There is no folder template " + id));
        final ModuleTemplateSwitchEntity row = this.switches.findById(id).orElse(null);
        if (row == null) {
            this.switches.saveAndFlush(new ModuleTemplateSwitchEntity(id, enabled, now, actor.id()));
        } else if (row.enabled() != enabled) {
            row.set(enabled, now, actor.id());
            this.switches.saveAndFlush(row);
        }
        return this.managed(actor).stream().filter(managed -> managed.id().equals(shipped.key())).findFirst()
                .orElseThrow();
    }

    /**
     * Deletes an uploaded template; projects that started from it keep their folders.
     *
     * @param actor the administrator
     * @param id    the template's id
     * @throws ApiException with status 403 if {@code actor} is no active administrator, 404 if there is no uploaded
     *                      template of that id; a shipped template cannot be deleted, only turned off
     */
    @Transactional
    public void delete(@NotNull final UserEntity actor, @NotNull final String id) {
        requireAdministrator(actor);
        this.uploaded.delete(this.requireUploaded(id));
    }

    // ------------------------------------------------------------------------------------------------------ helpers

    /**
     * A template a module ships, with its check and switch.
     *
     * @param key     the template's id
     * @param module  the module that ships it
     * @param name    its name in the jar
     * @param check   its check from when the module loaded
     * @param enabled whether it is offered
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record Shipped(@NotNull String key,
                           @NotNull FolderTemplateViews.ModuleRef module,
                           @NotNull String name,
                           @NotNull FolderTemplateCheck check,
                           boolean enabled) {
    }

    /**
     * Lists the templates the active modules ship, in the modules' load order.
     *
     * @return the shipped templates
     */
    @NotNull
    private List<Shipped> shipped() {
        final List<Shipped> shipped = new ArrayList<>();
        for (final InstalledModule module : this.modules.active()) {
            final ModuleDefinition definition = Objects.requireNonNull(module.definition());
            final FolderTemplateViews.ModuleRef ref = new FolderTemplateViews.ModuleRef(definition.id().value(),
                    FolderTemplateViews.localized(definition.localizedDisplayName()));
            module.folderTemplates().forEach((name, check) -> {
                final String key = definition.id().value() + ":" + name;
                final boolean enabled = this.switches.findById(key).map(ModuleTemplateSwitchEntity::enabled)
                        .orElse(true);
                shipped.add(new Shipped(key, ref, name, check, enabled));
            });
        }
        return shipped;
    }

    /**
     * Converts an uploaded template into its managed form.
     *
     * @param entity the template
     * @return the managed form
     */
    @NotNull
    private FolderTemplateViews.Managed managed(@NotNull final FolderTemplateEntity entity) {
        final String id = entity.id().toString();
        final FolderTemplateViews.Check check = view(check(entity.source()), id, FolderTemplateViews.Origin.SERVER,
                null);
        return new FolderTemplateViews.Managed(id, FolderTemplateViews.Origin.SERVER, null, null, check.template(),
                check.problems(), entity.enabled(), entity.updatedAt(), this.nameOf(entity.updatedBy()),
                entity.version(), entity.source());
    }

    /**
     * Converts a check into its response form.
     *
     * @param check  the check
     * @param id     the template's id
     * @param origin where it comes from, or {@code null}
     * @param module the module that ships it, or {@code null}
     * @return the response form
     */
    @NotNull
    private static FolderTemplateViews.Check view(@NotNull final FolderTemplateCheck check,
                                                  @NotNull final String id,
                                                  @Nullable final FolderTemplateViews.Origin origin,
                                                  @Nullable final FolderTemplateViews.ModuleRef module) {
        final FolderTemplate template = check.template();
        return new FolderTemplateViews.Check(template == null ? null
                : FolderTemplateViews.Template.of(id, origin, module, template),
                check.problems().stream().map(FolderTemplateViews.Problem::of).toList());
    }

    /**
     * Returns an uploaded template.
     *
     * @param id the template's id
     * @return the template
     * @throws ApiException with status 404 if there is no uploaded template of that id
     */
    @NotNull
    private FolderTemplateEntity requireUploaded(@NotNull final String id) {
        final UUID uuid = uuid(id);
        return (uuid == null ? Optional.<FolderTemplateEntity>empty() : this.uploaded.findById(uuid))
                .orElseThrow(() -> ApiException.notFound("There is no uploaded folder template " + id));
    }

    /**
     * Checks the version a change of an uploaded template is based on.
     *
     * @param entity  the template
     * @param version the version sent
     * @throws ApiException with status 422 if the version is missing, 409 if it is outdated
     */
    private static void requireVersion(@NotNull final FolderTemplateEntity entity, @Nullable final Long version) {
        if (version == null) {
            throw ApiException.invalid("The version is missing; send the version of the template you changed");
        }
        if (version != entity.version()) {
            throw ApiException.conflict(ProblemType.VERSION_CONFLICT, "Someone else changed the template; read it "
                    + "again");
        }
    }

    /**
     * Names an account for a template's history.
     *
     * @param id the account id, or {@code null}
     * @return the display name, or {@code null} if the account is unknown
     */
    @Nullable
    private String nameOf(@Nullable final UUID id) {
        return id == null ? null : this.users.findById(id).map(UserEntity::displayName).orElse(null);
    }

    /**
     * Reads an id as a UUID.
     *
     * @param id the id
     * @return the UUID, or {@code null} if the id is none
     */
    @Nullable
    private static UUID uuid(@NotNull final String id) {
        if (id.indexOf(':') >= 0) {
            return null;
        }
        try {
            return UUID.fromString(id);
        } catch (final IllegalArgumentException exception) {
            return null;
        }
    }

    /**
     * Refuses anyone but an active server administrator.
     *
     * @param actor the account
     * @throws ApiException with status 403 if the account is no active administrator
     */
    private static void requireAdministrator(@NotNull final UserEntity actor) {
        if (!actor.active() || !actor.administrator()) {
            throw ApiException.forbidden("Only server administrators manage folder templates");
        }
    }
}
