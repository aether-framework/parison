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
package de.splatgames.parison.module.api.scope;

import de.splatgames.parison.module.api.ModuleId;
import de.splatgames.parison.module.api.ModuleSpec;
import java.util.Objects;
import java.util.regex.Pattern;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;

/**
 * Names a scope of a module: a dimension along which a project narrows who may change what, such as the language of a
 * translation.
 *
 * <p>A project owner can allow a person, a team or an agent to change only some values of a scope, for example only
 * Japanese. The module declares the scope with {@link ModuleSpec#scope(ScopeRef)}, says which values a project offers
 * with {@link ScopeSpec#values(ScopeValues)}, and tells for every change which values it touches with a
 * {@link ScopeResolver} on each document type:
 * {@snippet lang=java id=declareScopeRef :
 * public static final ScopeRef LANGUAGE = ScopeRef.of(GlossaryModule.ID, "language");
 * }
 *
 * <p>Scopes narrow changes only; whoever may read a document reads all of it. A person or agent without a rule on a
 * scope may change every value of it, as far as their role allows. Owners and administrators are never narrowed.
 *
 * <p>Instances are immutable and thread-safe.
 *
 * @param module the module that declares the scope
 * @param id     the scope's id within the module: 1 to {@value #MAX_ID_LENGTH} lower-case letters {@code a-z},
 *               digits and single inner hyphens, starting with a letter
 * @author Erik Pförtner
 * @since 0.1.0
 * @see ScopeResolver
 */
public record ScopeRef(@NotNull ModuleId module, @NotNull String id) {

    /**
     * The most characters of a scope's id.
     */
    public static final int MAX_ID_LENGTH = 32;

    /**
     * The form of a scope's id.
     */
    @NotNull
    private static final Pattern ID = Pattern.compile("[a-z](?:-?[a-z0-9])*");

    /**
     * Validates the components.
     *
     * @throws NullPointerException     if a component is {@code null}
     * @throws IllegalArgumentException if {@code id} breaks the rules
     */
    @SuppressWarnings("RequireJavadocComplete")
    public ScopeRef {
        Objects.requireNonNull(module, "module");
        Objects.requireNonNull(id, "id");
        if (id.length() > MAX_ID_LENGTH || !ID.matcher(id).matches()) {
            throw new IllegalArgumentException("Invalid scope id \"" + id + "\": use 1 to " + MAX_ID_LENGTH
                    + " lower-case letters a-z, digits and single inner hyphens, starting with a letter, for example "
                    + "language");
        }
    }

    /**
     * Returns the reference of a module's scope.
     *
     * @param module the module that declares the scope
     * @param id     the scope's id within the module, for example {@code language}
     * @return the reference
     * @throws NullPointerException     if an argument is {@code null}
     * @throws IllegalArgumentException if {@code id} breaks the rules
     */
    @NotNull
    @Contract("_, _ -> new")
    public static ScopeRef of(@NotNull final ModuleId module, @NotNull final String id) {
        return new ScopeRef(module, id);
    }

    /**
     * Returns the module id and the scope id.
     *
     * @return for example {@code core.translation/language}
     */
    @NotNull
    @Override
    public String toString() {
        return this.module.value() + "/" + this.id;
    }
}
