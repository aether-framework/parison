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

import de.splatgames.parison.module.api.ModuleDefinition;
import de.splatgames.parison.module.api.ModuleId;
import de.splatgames.parison.module.api.ModuleSpec;
import de.splatgames.parison.module.api.extension.Contributed;
import de.splatgames.parison.module.api.extension.ExtensionPoint;
import de.splatgames.parison.module.api.extension.Extensions;
import de.splatgames.parison.server.common.web.ApiException;
import de.splatgames.parison.server.identity.account.persistence.UserEntity;
import de.splatgames.parison.server.platform.modules.dto.ExtensionViews;
import de.splatgames.parison.server.platform.modules.loading.InstalledModule;
import de.splatgames.parison.server.platform.modules.loading.ModuleRegistry;
import de.splatgames.parison.server.workspace.project.persistence.ProjectModuleEntity;
import de.splatgames.parison.server.workspace.project.service.ProjectService;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.jetbrains.annotations.NotNull;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Describes what the modules enabled in a project contribute to a described extension point, for the browser.
 *
 * <p>A module declares a point described with
 * {@link ModuleSpec#extensionPoint(ExtensionPoint, java.util.function.Function)}; the
 * describer turns each contribution into JSON. The answer lists the contributions of the modules enabled in the
 * project, in the order {@link Extensions} gives them. A describer that fails leaves its contribution out and is
 * logged against the contributing module; a point whose owning module is not enabled in the project has no
 * contributions there.
 *
 * <p>The service is stateless and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Service
public class ProjectExtensions {

    /**
     * Logs describers that fail.
     */
    private static final Logger LOG = LoggerFactory.getLogger(ProjectExtensions.class);

    /**
     * The installed modules.
     */
    @NotNull
    private final ModuleRegistry registry;

    /**
     * Checks projects and the modules they use.
     */
    @NotNull
    private final ProjectService projects;

    /**
     * Creates the service.
     *
     * @param registry the installed modules
     * @param projects checks projects and the modules they use
     * @throws NullPointerException if an argument is {@code null}
     */
    public ProjectExtensions(@NotNull final ModuleRegistry registry, @NotNull final ProjectService projects) {
        this.registry = Objects.requireNonNull(registry, "registry");
        this.projects = Objects.requireNonNull(projects, "projects");
    }

    /**
     * Describes the contributions to a point in a project.
     *
     * @param projectId the project
     * @param owner     the id of the module that owns the point
     * @param point     the point's name, an at sign and its major, such as {@code object-kinds@1}
     * @param user      the person, at least a viewer of the project
     * @return the described contributions
     * @throws ApiException with status 404 if the project does not exist or
     *                                                              the person is no member, or no active module
     *                                                              declares the point described
     */
    @NotNull
    @Transactional(readOnly = true)
    public ExtensionViews.Described describe(@NotNull final UUID projectId,
                                             @NotNull final String owner,
                                             @NotNull final String point,
                                             @NotNull final UserEntity user) {
        final List<ProjectModuleEntity> modules = this.projects.modules(projectId, user);
        final String pointId = owner + "/" + point;
        if (!ExtensionPoint.isValidId(pointId)) {
            throw ApiException.notFound("No module declares a described extension point " + pointId);
        }
        final Optional<ModuleDefinition> host = this.registry.active().stream().map(InstalledModule::definition)
                .filter(Objects::nonNull).filter(definition -> definition.id().value().equals(owner))
                .filter(definition -> definition.describes(pointId)).findFirst();
        if (host.isEmpty()) {
            throw ApiException.notFound("No installed module declares a described extension point " + pointId);
        }
        final Set<ModuleId> enabled = new LinkedHashSet<>();
        for (final ProjectModuleEntity module : modules) {
            if (ModuleId.isValid(module.moduleId())) {
                enabled.add(ModuleId.of(module.moduleId()));
            }
        }
        final ModuleDefinition definition = host.get();
        if (!enabled.contains(definition.id())) {
            return new ExtensionViews.Described(pointId, List.of());
        }
        final ExtensionPoint<?> declared = definition.extensionPoints().stream()
                .filter(candidate -> candidate.id().equals(pointId)).findFirst().orElseThrow();
        final Extensions extensions = this.registry.extensions(enabled, failure -> LOG.warn(
                "Describing a contribution in project {} failed: {}", projectId, failure.message(), failure.cause()));
        final List<ExtensionViews.Item> items = new ArrayList<>();
        for (final Contributed<?> contribution : extensions.of(declared)) {
            definition.describe(contribution).ifPresent(data -> items.add(new ExtensionViews.Item(
                    contribution.contributor().value(), data)));
        }
        return new ExtensionViews.Described(pointId, items);
    }
}
