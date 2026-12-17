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

package de.splatgames.parison.server.identity.agent.grant;

import de.splatgames.parison.server.workspace.project.permission.Action;
import java.util.Collections;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.TreeMap;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;

/**
 * What a connection may do in one module of one project.
 *
 * <p>The record is canonical: types and scope values are sorted and held once, actions in their declaration order, and
 * scopes sorted by id.
 *
 * @param types   the names of the module's document types the connection reaches; empty for all of them
 * @param actions the actions the connection may take; an action not listed is refused
 * @param scopes  the values per module scope the connection may change, by scope id; a scope not listed is not
 *                narrowed
 * @param suggest whether the module's edits become suggestions when the connection's mode is
 *                {@link AgentMode#SUGGEST_PER_AREA}; ignored in the other modes
 * @author Erik Pförtner
 * @since 0.1.0
 * @see ProjectGrant
 */
public record ModuleGrant(@NotNull @Unmodifiable List<String> types,
                          @NotNull @Unmodifiable List<Action> actions,
                          @NotNull @Unmodifiable Map<String, List<String>> scopes,
                          boolean suggest) {

    /**
     * Validates the components and brings them into canonical form.
     *
     * @throws NullPointerException if a component, an element, a key or a value is {@code null}
     */
    @SuppressWarnings("RequireJavadocComplete")
    public ModuleGrant {
        types = GrantIds.names(types, "type");
        final EnumSet<Action> allowed = EnumSet.noneOf(Action.class);
        for (final Action action : Objects.requireNonNull(actions, "actions")) {
            allowed.add(Objects.requireNonNull(action, "action"));
        }
        actions = List.copyOf(allowed);
        final TreeMap<String, List<String>> sorted = new TreeMap<>();
        Objects.requireNonNull(scopes, "scopes").forEach((scope, values) ->
                sorted.put(Objects.requireNonNull(scope, "scope"), GrantIds.names(values, "scope value")));
        scopes = Collections.unmodifiableMap(sorted);
    }

    /**
     * Tells whether the grant reaches a document type of the module.
     *
     * @param typeName the type's name inside the module
     * @return {@code true} if {@link #types()} is empty or lists it
     * @throws NullPointerException if {@code typeName} is {@code null}
     */
    public boolean reaches(@NotNull final String typeName) {
        Objects.requireNonNull(typeName, "typeName");
        return this.types.isEmpty() || this.types.contains(typeName);
    }

    /**
     * Tells whether the grant allows an action.
     *
     * @param action the action
     * @return {@code true} if {@link #actions()} lists it
     * @throws NullPointerException if {@code action} is {@code null}
     */
    public boolean allows(@NotNull final Action action) {
        return this.actions.contains(Objects.requireNonNull(action, "action"));
    }
}
