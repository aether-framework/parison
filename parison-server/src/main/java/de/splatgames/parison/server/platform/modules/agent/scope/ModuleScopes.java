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
package de.splatgames.parison.server.platform.modules.agent.scope;

import de.splatgames.parison.module.api.ModuleDefinition;
import de.splatgames.parison.module.api.document.DocumentDefinition;
import de.splatgames.parison.module.api.document.ProjectLanguages;
import de.splatgames.parison.module.api.format.ProjectDocuments;
import de.splatgames.parison.module.api.scope.ScopeContext;
import de.splatgames.parison.module.api.scope.ScopeDefinition;
import de.splatgames.parison.module.api.scope.ScopeResolver;
import de.splatgames.parison.module.api.scope.ScopeTarget;
import de.splatgames.parison.module.api.scope.ScopeTouch;
import de.splatgames.parison.module.api.scope.ScopeValue;
import de.splatgames.parison.server.platform.modules.agent.ActiveDefinitions;
import de.splatgames.parison.server.platform.modules.agent.ModuleCall;
import de.splatgames.parison.server.workspace.project.permission.DocumentPlace;
import de.splatgames.parison.server.workspace.project.service.ProjectLanguageStore;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

/**
 * Lists the scopes the active modules declare and the values a project offers for them, and tells which scope values a
 * change to a module's document touches.
 *
 * <p>The answer of {@link #touched(DocumentPlace, ScopeTarget)} is what the permission model holds against the scope
 * rules of the actor who writes; see the package comment for how failures of module code count.
 *
 * <p>The service is stateless and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Service
public class ModuleScopes {

    /**
     * Logs failures of module code.
     */
    private static final Logger LOG = LoggerFactory.getLogger(ModuleScopes.class);

    /**
     * The definitions of the active modules.
     */
    @NotNull
    private final ActiveDefinitions definitions;

    /**
     * Reads a project's languages.
     */
    @NotNull
    private final Function<UUID, ProjectLanguages> languages;

    /**
     * Creates the service on the server's language store.
     *
     * @param definitions the definitions of the active modules
     * @param languages   the store of the projects' languages
     * @throws NullPointerException if an argument is {@code null}
     */
    @Autowired
    public ModuleScopes(@NotNull final ActiveDefinitions definitions, @NotNull final ProjectLanguageStore languages) {
        this(definitions, projectId -> Objects.requireNonNull(languages, "languages").read(projectId).languages());
    }

    /**
     * Creates the service.
     *
     * @param definitions the definitions of the active modules
     * @param languages   reads a project's languages
     * @throws NullPointerException if an argument is {@code null}
     */
    public ModuleScopes(@NotNull final ActiveDefinitions definitions,
                        @NotNull final Function<UUID, ProjectLanguages> languages) {
        this.definitions = Objects.requireNonNull(definitions, "definitions");
        this.languages = Objects.requireNonNull(languages, "languages");
    }

    /**
     * Lists the scopes every active module declares.
     *
     * @return the scopes, module by module in the registry's order, each module's in declaration order
     */
    @NotNull
    @Unmodifiable
    public List<ModuleScope> declared() {
        final List<ModuleScope> scopes = new ArrayList<>();
        for (final ModuleDefinition definition : this.definitions.active()) {
            for (final ScopeDefinition scope : definition.scopes()) {
                scopes.add(new ModuleScope(definition.id().value(), scope.ref().id(), scope.title()));
            }
        }
        return List.copyOf(scopes);
    }

    /**
     * Lists the scopes one module declares.
     *
     * @param moduleId the module
     * @return the scopes in declaration order; empty for a module that is not active
     * @throws NullPointerException if {@code moduleId} is {@code null}
     */
    @NotNull
    @Unmodifiable
    public List<ModuleScope> declared(@NotNull final String moduleId) {
        Objects.requireNonNull(moduleId, "moduleId");
        return this.declared().stream().filter(scope -> scope.moduleId().equals(moduleId)).toList();
    }

    /**
     * Finds one declared scope.
     *
     * @param moduleId the module
     * @param scopeId  the scope's id within the module
     * @return the scope, or empty if no active module declares it
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    public Optional<ModuleScope> find(@NotNull final String moduleId, @NotNull final String scopeId) {
        Objects.requireNonNull(scopeId, "scopeId");
        return this.declared(moduleId).stream().filter(scope -> scope.scopeId().equals(scopeId)).findFirst();
    }

    /**
     * Lists the values a project offers for a scope of the call's module, for the screen where an owner narrows a
     * person, a team or an agent.
     *
     * @param call    the call, opened for the scope's module by the person who sets the rules
     * @param scopeId the scope's id within the call's module
     * @return the values in the module's order, each id once; empty if the module does not declare the scope or its
     *         listing fails, which is logged against the module
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    @Unmodifiable
    public List<ScopeValue> values(@NotNull final ModuleCall call, @NotNull final String scopeId) {
        Objects.requireNonNull(call, "call");
        Objects.requireNonNull(scopeId, "scopeId");
        final Optional<ScopeDefinition> scope = this.definitions.find(call.module()).flatMap(module -> module.scopes()
                .stream().filter(candidate -> candidate.ref().id().equals(scopeId)).findFirst());
        if (scope.isEmpty()) {
            return List.of();
        }
        final List<ScopeValue> listed;
        try {
            listed = scope.get().values().values(new Context(call.project(),
                    this.languages.apply(call.projectId()), call.documents()));
        } catch (final RuntimeException | LinkageError error) {
            LOG.warn("Listing the values of scope {} failed; it offers none", scope.get().ref(), error);
            return List.of();
        }
        if (listed == null) {
            LOG.warn("Listing the values of scope {} returned null; it offers none", scope.get().ref());
            return List.of();
        }
        final Set<String> ids = new LinkedHashSet<>();
        final List<ScopeValue> values = new ArrayList<>();
        for (final ScopeValue value : listed) {
            if (value != null && ids.add(value.id())) {
                values.add(value);
            }
        }
        return List.copyOf(values);
    }

    /**
     * Tells which scope values one change to a module's document touches.
     *
     * @param place  where the document sits, with its module and type
     * @param target the place of the change within the document
     * @return the touch; {@link ScopeTouch#none()} for a type without a resolver or of a module that is not active;
     *         every scope of the module as a whole if the resolver fails, which is logged against the module
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    public ScopeTouch touched(@NotNull final DocumentPlace place, @NotNull final ScopeTarget target) {
        return this.touched(place, List.of(Objects.requireNonNull(target, "target")));
    }

    /**
     * Tells which scope values several changes to one module's document touch together.
     *
     * @param place   where the document sits, with its module and type
     * @param targets the places of the changes within the document
     * @return the touches of all changes combined, as {@link #touched(DocumentPlace, ScopeTarget)} answers each
     * @throws NullPointerException if an argument or a target is {@code null}
     */
    @NotNull
    public ScopeTouch touched(@NotNull final DocumentPlace place,
                              @NotNull final Collection<? extends ScopeTarget> targets) {
        Objects.requireNonNull(place, "place");
        Objects.requireNonNull(targets, "targets");
        final Optional<ModuleDefinition> module = this.definitions.find(place.moduleId());
        final Optional<DocumentDefinition<?>> type = module.flatMap(definition -> definition.documents().stream()
                .filter(candidate -> candidate.type().name().equals(place.typeName())).findFirst());
        final ScopeResolver resolver = type.map(DocumentDefinition::scopes).orElse(null);
        ScopeTouch touch = ScopeTouch.none();
        for (final ScopeTarget target : targets) {
            Objects.requireNonNull(target, "target");
            if (resolver == null) {
                continue;
            }
            ScopeTouch one;
            try {
                one = resolver.touched(target);
                if (one == null) {
                    LOG.warn("The scope resolver of {}:{} gave no answer for {}; the change counts as touching every "
                            + "scope of the module", place.moduleId(), place.typeName(), target);
                }
            } catch (final RuntimeException | LinkageError error) {
                LOG.warn("The scope resolver of {}:{} failed for {}; the change counts as touching every scope of "
                        + "the module", place.moduleId(), place.typeName(), target, error);
                one = null;
            }
            if (one == null) {
                one = new ScopeTouch(Map.of(), module.map(definition -> definition.scopes().stream()
                        .map(scope -> scope.ref().id()).collect(Collectors.toSet())).orElse(Set.of()));
            }
            touch = touch.plus(one);
        }
        return touch;
    }

    /**
     * The project a scope's values are listed for.
     *
     * @param project   the project's id
     * @param languages the project's languages
     * @param documents the module's own documents, as the person who sets the rules may read them
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record Context(@NotNull String project,
                           @NotNull ProjectLanguages languages,
                           @NotNull ProjectDocuments documents) implements ScopeContext {
    }
}
