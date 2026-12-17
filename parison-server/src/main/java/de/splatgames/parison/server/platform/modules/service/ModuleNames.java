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

package de.splatgames.parison.server.platform.modules.service;

import de.splatgames.parison.module.api.manifest.ModuleManifest;
import de.splatgames.parison.server.common.json.JsonText;
import de.splatgames.parison.server.platform.modules.dto.ModuleName;
import de.splatgames.parison.server.platform.modules.loading.InstalledModule;
import de.splatgames.parison.server.platform.modules.loading.ModuleRegistry;
import de.splatgames.parison.server.platform.modules.persistence.ModuleNameEntity;
import de.splatgames.parison.server.platform.modules.persistence.ModuleNameRepository;
import java.time.Clock;
import java.time.Instant;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.JsonNodeFactory;
import tools.jackson.databind.node.ObjectNode;

/**
 * Remembers the name every module gave itself, so the documents of a module that is no longer installed are still
 * named the way it named them.
 *
 * <p>When the server is ready it stores the display name and its translations of every module whose manifest it could
 * read, active or failed, replacing what an earlier version of the module said. Rows are never deleted: a project
 * keeps the documents of a module whose jar was removed, and those documents keep their module's name.
 *
 * <p>The component is thread-safe; the database serializes its writes.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see ModuleName
 */
@Component
public class ModuleNames {

    /**
     * Stores the names.
     */
    @NotNull
    private final ModuleNameRepository repository;

    /**
     * The installed modules, whose names are stored when the server is ready.
     */
    @NotNull
    private final ModuleRegistry registry;

    /**
     * Tells when a module was seen.
     */
    @NotNull
    private final Clock clock;

    /**
     * Creates the component.
     *
     * @param repository stores the names
     * @param registry   the installed modules
     * @param clock      tells when a module was seen
     * @throws NullPointerException if an argument is {@code null}
     */
    public ModuleNames(@NotNull final ModuleNameRepository repository,
                       @NotNull final ModuleRegistry registry,
                       @NotNull final Clock clock) {
        this.repository = Objects.requireNonNull(repository, "repository");
        this.registry = Objects.requireNonNull(registry, "registry");
        this.clock = Objects.requireNonNull(clock, "clock");
    }

    /**
     * Stores the names of the installed modules once the server is ready.
     */
    @EventListener(ApplicationReadyEvent.class)
    @Transactional
    public void rememberInstalled() {
        this.remember(this.registry.modules());
    }

    /**
     * Stores the name of every module whose manifest was read, replacing the name stored for its id.
     *
     * @param modules the modules; one without a manifest is passed over
     * @throws NullPointerException if {@code modules} is or contains {@code null}
     */
    @Transactional
    public void remember(@NotNull final List<InstalledModule> modules) {
        final Instant now = this.clock.instant();
        for (final InstalledModule module : Objects.requireNonNull(modules, "modules")) {
            final ModuleManifest manifest = Objects.requireNonNull(module, "module").manifest();
            if (manifest == null) {
                continue;
            }
            final String id = manifest.id().value();
            final String translations = write(manifest.displayNameTranslations().orElse(Map.of()));
            this.repository.findById(id).ifPresentOrElse(
                    row -> row.seen(manifest.displayName(), translations, now),
                    () -> this.repository.save(new ModuleNameEntity(id, manifest.displayName(), translations, now)));
        }
    }

    /**
     * Lists the name of every module the server has loaded, installed now or not.
     *
     * @return the names, sorted by module id
     */
    @NotNull
    @Unmodifiable
    @Transactional(readOnly = true)
    public List<ModuleName> names() {
        return this.repository.findAll().stream()
                .sorted(Comparator.comparing(ModuleNameEntity::moduleId))
                .map(row -> new ModuleName(row.moduleId(), row.displayName(), read(row.displayNames())))
                .toList();
    }

    /**
     * Writes translations as a compact JSON object.
     *
     * @param translations the translations by language tag
     * @return the JSON text
     */
    @NotNull
    private static String write(@NotNull final Map<String, String> translations) {
        final ObjectNode object = JsonNodeFactory.instance.objectNode();
        translations.entrySet().stream().sorted(Map.Entry.comparingByKey())
                .forEach(entry -> object.put(entry.getKey(), entry.getValue()));
        return JsonText.write(object);
    }

    /**
     * Reads stored translations.
     *
     * @param text the compact JSON object
     * @return the translations by language tag
     * @throws IllegalStateException if the text is not a JSON object of texts
     */
    @NotNull
    private static Map<String, String> read(@NotNull final String text) {
        final JsonNode tree = JsonText.read(text);
        if (!tree.isObject()) {
            throw new IllegalStateException("Stored module name translations are not a JSON object");
        }
        final Map<String, String> translations = new LinkedHashMap<>();
        for (final Map.Entry<String, JsonNode> entry : tree.properties()) {
            if (!entry.getValue().isString()) {
                throw new IllegalStateException("Stored module name translations hold something other than text");
            }
            translations.put(entry.getKey(), entry.getValue().asString());
        }
        return translations;
    }
}
