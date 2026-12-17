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

package de.splatgames.parison.server.workspace.project.enabling;

import de.splatgames.parison.module.api.ModuleDefinition;
import de.splatgames.parison.module.api.ModuleDependency;
import de.splatgames.parison.module.api.ModuleId;
import de.splatgames.parison.server.common.web.ApiException;
import de.splatgames.parison.server.content.document.persistence.DocumentEntity;
import de.splatgames.parison.server.content.document.service.DocumentService;
import de.splatgames.parison.server.identity.account.persistence.UserEntity;
import de.splatgames.parison.server.platform.modules.loading.InstalledModule;
import de.splatgames.parison.server.platform.modules.loading.ModuleRegistry;
import de.splatgames.parison.server.workspace.project.service.ProjectRole;
import de.splatgames.parison.server.workspace.project.service.ProjectService;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Turns a module on in a project together with what comes along, and says beforehand what that is.
 *
 * <p>A module goes on only after the modules it requires, so every required module the project does not use yet
 * goes on with it, each after the modules it needs in turn. Once the modules are on, the project gets the one
 * document of every type they hold once and it has neither in its tree nor in its trash. Nothing of this happens
 * unannounced: {@link #plan(UUID, String, UUID, UserEntity)} describes it, and
 * {@link #enable(UUID, String, UUID, UserEntity)}, called on the same state of the project, does exactly what the
 * plan described, in one transaction, so a refused step leaves nothing behind.
 *
 * <p>Instances are thread-safe; each call runs in its own transaction.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see EnablePlan
 */
@Service
public class ModuleEnabling {

    /**
     * The project rules, which turn each module on.
     */
    @NotNull
    private final ProjectService projects;

    /**
     * The documents, which plan and create the documents held once.
     */
    @NotNull
    private final DocumentService documents;

    /**
     * The loaded modules, for what each requires.
     */
    @NotNull
    private final ModuleRegistry registry;

    /**
     * Creates the service.
     *
     * @param projects  the project rules
     * @param documents the documents
     * @param registry  the loaded modules
     */
    public ModuleEnabling(@NotNull final ProjectService projects,
                          @NotNull final DocumentService documents,
                          @NotNull final ModuleRegistry registry) {
        this.projects = Objects.requireNonNull(projects, "projects");
        this.documents = Objects.requireNonNull(documents, "documents");
        this.registry = Objects.requireNonNull(registry, "registry");
    }

    /**
     * Describes what turning a module on in a project would do, without doing it.
     *
     * @param projectId the project
     * @param moduleId  the module id text
     * @param folderId  the folder created documents would go into, or {@code null} for the top of the project
     * @param user      the acting user, at least {@code ADMIN}
     * @return the plan; with no modules and no documents if the project uses the module already
     * @throws ApiException with status 403/404 per the project and folder access rules, 422 if the module id is
     *                      malformed, the module or one it requires is not installed and active, or a created
     *                      document would break the path limits
     */
    @NotNull
    @Transactional(readOnly = true)
    public EnablePlan plan(@NotNull final UUID projectId,
                           @NotNull final String moduleId,
                           @Nullable final UUID folderId,
                           @NotNull final UserEntity user) {
        final List<EnablePlan.Step> steps = this.steps(projectId, moduleId, user);
        return new EnablePlan(moduleId, steps, this.documents.plannedOnes(projectId,
                steps.stream().map(EnablePlan.Step::module).toList(), folderId, user));
    }

    /**
     * Turns a module on in a project with the modules it needs, and creates the documents held once, as
     * {@link #plan(UUID, String, UUID, UserEntity)} describes it.
     *
     * @param projectId the project
     * @param moduleId  the module id text
     * @param folderId  the folder created documents go into, or {@code null} for the top of the project
     * @param user      the acting user, at least {@code ADMIN}
     * @return what happened: the modules turned on, in order, and the documents created
     * @throws ApiException with the statuses of {@link #plan(UUID, String, UUID, UserEntity)}
     */
    @NotNull
    @Transactional
    public Enabled enable(@NotNull final UUID projectId,
                          @NotNull final String moduleId,
                          @Nullable final UUID folderId,
                          @NotNull final UserEntity user) {
        final List<EnablePlan.Step> steps = this.steps(projectId, moduleId, user);
        final List<String> ids = steps.stream().map(EnablePlan.Step::module).toList();
        for (final String id : ids) {
            this.projects.enable(projectId, id, user);
        }
        return new Enabled(moduleId, steps, this.documents.createOnesOf(projectId, ids, folderId, user));
    }

    /**
     * Returns the modules that go on when the person turns a module on, each after the modules it needs.
     *
     * @param projectId the project
     * @param moduleId  the module id text
     * @param user      the acting user
     * @return the steps, the module itself last; empty if the project uses it already
     * @throws ApiException with status 403/404 per the access rules, 422 if a module is malformed or not active
     */
    @NotNull
    private List<EnablePlan.Step> steps(@NotNull final UUID projectId,
                                        @NotNull final String moduleId,
                                        @NotNull final UserEntity user) {
        this.projects.require(projectId, user, ProjectRole.ADMIN);
        final ModuleDefinition target = this.active(moduleId, null);
        final List<EnablePlan.Step> steps = new ArrayList<>();
        this.visit(projectId, target, null, new HashSet<>(), steps);
        return steps;
    }

    /**
     * Adds a module and, before it, every module it requires that the project does not use and that is not added
     * yet, depth first in declaration order.
     *
     * @param projectId the project
     * @param module    the module
     * @param neededBy  the module that requires it, or {@code null} for the module the person turns on
     * @param seen      the ids of the modules visited already
     * @param steps     receives the steps
     * @throws ApiException with status 422 if a required module is not active
     */
    private void visit(@NotNull final UUID projectId,
                       @NotNull final ModuleDefinition module,
                       @Nullable final ModuleDefinition neededBy,
                       @NotNull final Set<String> seen,
                       @NotNull final List<EnablePlan.Step> steps) {
        final String id = module.id().value();
        if (!seen.add(id) || this.projects.uses(projectId, id)) {
            return;
        }
        for (final ModuleDependency dependency : module.dependencies()) {
            if (!dependency.optional()) {
                this.visit(projectId, this.active(dependency.module().value(), module), module, seen, steps);
            }
        }
        steps.add(new EnablePlan.Step(id, neededBy == null ? null : neededBy.id().value(),
                neededBy == null ? null : neededBy.dependencyReason(module.id()).orElse(null)));
    }

    /**
     * Returns the definition of an active module.
     *
     * @param moduleId the module id text
     * @param neededBy the module that requires it, or {@code null} for the module the person turns on
     * @return the definition
     * @throws ApiException with status 422 if the id is malformed or the module is not installed and active
     */
    @NotNull
    private ModuleDefinition active(@NotNull final String moduleId, @Nullable final ModuleDefinition neededBy) {
        if (!ModuleId.isValid(moduleId)) {
            throw ApiException.invalid("\"" + moduleId + "\" is not a valid module id");
        }
        final ModuleDefinition definition = this.registry.find(ModuleId.of(moduleId))
                .map(InstalledModule::definition).orElse(null);
        if (definition == null) {
            throw ApiException.invalid(neededBy == null
                    ? "The module " + moduleId + " is not installed on this server or failed to load"
                    : "The module " + neededBy.id() + " needs " + moduleId + ", which is not installed on this "
                            + "server or failed to load");
        }
        return definition;
    }

    /**
     * What turning a module on did.
     *
     * <p>Instances are immutable and thread-safe.
     *
     * @param module    the id of the module the person turned on
     * @param modules   the modules turned on, in order, the module itself last; empty if it was on already
     * @param documents the documents created, in the order of the plan
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record Enabled(@NotNull String module,
                          @NotNull @Unmodifiable List<EnablePlan.Step> modules,
                          @NotNull @Unmodifiable List<DocumentEntity> documents) {

        /**
         * Copies the parts.
         *
         * @throws NullPointerException if a part or an element is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Enabled {
            Objects.requireNonNull(module, "module");
            modules = List.copyOf(modules);
            documents = List.copyOf(documents);
        }
    }
}
