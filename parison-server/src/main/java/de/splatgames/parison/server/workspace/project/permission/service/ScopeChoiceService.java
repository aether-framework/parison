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


package de.splatgames.parison.server.workspace.project.permission.service;

import de.splatgames.parison.module.api.ModuleId;
import de.splatgames.parison.module.api.scope.ScopeValue;
import de.splatgames.parison.server.common.actor.Actor;
import de.splatgames.parison.server.common.web.ApiException;
import de.splatgames.parison.server.identity.account.persistence.UserEntity;
import de.splatgames.parison.server.platform.modules.agent.ModuleCall;
import de.splatgames.parison.server.platform.modules.agent.ModuleCalls;
import de.splatgames.parison.server.platform.modules.agent.scope.ModuleScope;
import de.splatgames.parison.server.platform.modules.agent.scope.ModuleScopes;
import de.splatgames.parison.server.workspace.project.permission.DocumentPlace;
import de.splatgames.parison.server.workspace.project.permission.EffectiveAccess;
import de.splatgames.parison.server.workspace.project.permission.Permissions;
import de.splatgames.parison.server.workspace.project.permission.ScopeTouch;
import de.splatgames.parison.server.workspace.project.service.ProjectRole;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Service;

/**
 * Lists the scopes the modules of a project declare and the values the project offers for each, for the screens
 * where those who manage a project's members narrow a person or a team to some values, and of the values a person may
 * give an agent of theirs.
 *
 * <p>Only someone whose role in the project is at least ADMIN gets the {@linkplain #list(UUID, UserEntity) whole
 * listing}, which an agent never has (its role is capped at editing); everyone who reaches the project gets the
 * {@linkplain #grantable(UUID, Actor) values they may change themselves}, to narrow their own agents.
 *
 * <p>Only modules turned on in the project and active on the server are listed: a module that is
 * off offers no scope and no value. The values come from each module's own listing, called for the person who asks,
 * so a module sees only what that person may read; a listing that fails offers no value and is logged against its
 * module.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Service
public class ScopeChoiceService {

    /**
     * The document a check of the person's scope rules names; scope rules hold for a module, not a document.
     */
    @NotNull
    private static final UUID ANY_DOCUMENT = new UUID(0, 0);

    /**
     * The type a check of the person's scope rules names; scope rules hold for a module, not a type.
     */
    @NotNull
    private static final String ANY_TYPE = "*";

    /**
     * Checks the role of whoever asks.
     */
    @NotNull
    private final RuleService rules;

    /**
     * Computes what the person asking may do.
     */
    @NotNull
    private final Permissions permissions;

    /**
     * Opens calls to module code, looked up when used.
     */
    @NotNull
    private final ObjectProvider<ModuleCalls> calls;

    /**
     * Lists declared scopes and their values, looked up when used.
     */
    @NotNull
    private final ObjectProvider<ModuleScopes> scopes;

    /**
     * Creates the service.
     *
     * @param rules       checks the role of whoever asks
     * @param permissions computes what the person asking may do
     * @param calls       opens calls to module code
     * @param scopes      lists declared scopes and their values
     * @throws NullPointerException if an argument is {@code null}
     */
    public ScopeChoiceService(@NotNull final RuleService rules,
                              @NotNull final Permissions permissions,
                              @NotNull final ObjectProvider<ModuleCalls> calls,
                              @NotNull final ObjectProvider<ModuleScopes> scopes) {
        this.rules = Objects.requireNonNull(rules, "rules");
        this.permissions = Objects.requireNonNull(permissions, "permissions");
        this.calls = Objects.requireNonNull(calls, "calls");
        this.scopes = Objects.requireNonNull(scopes, "scopes");
    }

    /**
     * Lists a project's scopes and their values.
     *
     * @param projectId the project
     * @param asker     who asks
     * @return the scopes, module by module in the order the project turned them on, each module's in declared
     *         order; empty without modules that declare scopes
     * @throws NullPointerException if an argument is {@code null}
     * @throws de.splatgames.parison.server.common.web.ApiException with status 404 if the asker cannot reach the
     *                                                              project, 403 if their role is below ADMIN
     */
    @NotNull
    @Unmodifiable
    public List<ScopeChoice> list(@NotNull final UUID projectId, @NotNull final UserEntity asker) {
        Objects.requireNonNull(projectId, "projectId");
        Objects.requireNonNull(asker, "asker");
        this.rules.requireRole(projectId, asker, ProjectRole.ADMIN);
        return this.listed(projectId, asker, (access, module, scope, value) -> true);
    }

    /**
     * Lists the scope values a person may give an agent of theirs in a project: the values they may change
     * themselves.
     *
     * <p>Anyone who reaches the project gets the listing, so a person who does not manage the project can still
     * limit their own agent, say to the languages they translate. A value the person may not change is left out, as
     * is a module they may not change at all: an agent never gets more than its person has, so such a value would
     * narrow nothing. Someone exempt from the rules gets every value.
     *
     * @param projectId the project
     * @param asker     who asks, in person
     * @return the scopes with the values the person may change, in the order of {@link #list(UUID, UserEntity)};
     *         a scope none of whose values the person may change is left out
     * @throws NullPointerException if an argument is {@code null}
     * @throws de.splatgames.parison.server.common.web.ApiException with status 403 if an agent asks, 404 if the
     *                                                              asker cannot reach the project
     */
    @NotNull
    @Unmodifiable
    public List<ScopeChoice> grantable(@NotNull final UUID projectId, @NotNull final Actor asker) {
        Objects.requireNonNull(projectId, "projectId");
        Objects.requireNonNull(asker, "asker");
        if (asker.agent() != null) {
            throw ApiException.forbidden("An agent cannot narrow agents; "
                    + "its person does that");
        }
        this.rules.requireRole(projectId, asker.person(), ProjectRole.VIEWER);
        final List<ScopeChoice> listed = new ArrayList<>();
        for (final ScopeChoice choice : this.listed(projectId, asker.person(), (access, module, scope, value) ->
                access.mayTouch(new DocumentPlace(projectId, ANY_DOCUMENT, module, ANY_TYPE, null),
                        new ScopeTouch(module, Map.of(scope, Set.of(value.id())))))) {
            if (!choice.values().isEmpty()) {
                listed.add(choice);
            }
        }
        return List.copyOf(listed);
    }

    /**
     * Lists a project's scopes with the values a filter keeps.
     *
     * @param projectId the project
     * @param asker     who asks; the modules are called for this person
     * @param keep      keeps a value
     * @return the scopes, each with the values kept
     */
    @NotNull
    @Unmodifiable
    private List<ScopeChoice> listed(@NotNull final UUID projectId,
                                     @NotNull final UserEntity asker,
                                     @NotNull final ValueFilter keep) {
        final ModuleCalls opener = this.calls.getIfAvailable();
        final ModuleScopes declared = this.scopes.getIfAvailable();
        if (opener == null || declared == null) {
            return List.of();
        }
        final Actor actor = Actor.of(asker);
        final EffectiveAccess access = this.permissions.of(projectId, actor);
        final List<ScopeChoice> listed = new ArrayList<>();
        for (final ModuleId module : opener.visibleModules(access, actor, projectId)) {
            final List<ModuleScope> moduleScopes = declared.declared(module.value());
            if (moduleScopes.isEmpty()) {
                continue;
            }
            try (ModuleCall call = opener.open(access, actor, projectId, module)) {
                for (final ModuleScope scope : moduleScopes) {
                    listed.add(new ScopeChoice(scope.moduleId(), scope.scopeId(), scope.title(),
                            declared.values(call, scope.scopeId()).stream().filter(value -> keep.keeps(access,
                                    scope.moduleId(), scope.scopeId(), value)).toList()));
                }
            }
        }
        return List.copyOf(listed);
    }

    /**
     * Keeps or drops one value of a listing.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @FunctionalInterface
    private interface ValueFilter {

        /**
         * Tells whether to keep a value.
         *
         * @param access what the person may do in the project
         * @param module the module that declares the scope
         * @param scope  the scope
         * @param value  the value
         * @return {@code true} to list it
         */
        boolean keeps(@NotNull final EffectiveAccess access,
                      @NotNull final String module,
                      @NotNull final String scope,
                      @NotNull final ScopeValue value);
    }

    /**
     * A scope with the values the project offers.
     *
     * @param moduleId the module
     * @param scopeId  the scope within the module
     * @param title    the scope's name people see
     * @param values   the values, in the module's order
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record ScopeChoice(@NotNull String moduleId,
                              @NotNull String scopeId,
                              @NotNull String title,
                              @NotNull @Unmodifiable List<ScopeValue> values) {

        /**
         * Checks and copies the parts.
         *
         * @param moduleId the module
         * @param scopeId  the scope within the module
         * @param title    the scope's name people see
         * @param values   the values, in the module's order
         * @throws NullPointerException if an argument is {@code null}
         */
        public ScopeChoice {
            Objects.requireNonNull(moduleId, "moduleId");
            Objects.requireNonNull(scopeId, "scopeId");
            Objects.requireNonNull(title, "title");
            values = List.copyOf(values);
        }
    }
}
