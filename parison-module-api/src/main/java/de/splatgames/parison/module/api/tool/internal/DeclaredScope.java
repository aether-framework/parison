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
package de.splatgames.parison.module.api.tool.internal;

import de.splatgames.parison.module.api.ModuleId;
import de.splatgames.parison.module.api.scope.ScopeDefinition;
import de.splatgames.parison.module.api.scope.ScopeRef;
import de.splatgames.parison.module.api.scope.ScopeSpec;
import de.splatgames.parison.module.api.scope.ScopeValues;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * Records the declaration of one scope and checks it into a {@link ScopeDefinition}.
 *
 * <p>The class is internal to Parison and not for modules. Instances are confined to the thread that runs
 * {@code define}.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ApiStatus.Internal
public final class DeclaredScope implements ScopeSpec {

    /**
     * The scope.
     */
    @NotNull
    private final ScopeRef ref;

    /**
     * Every declared title.
     */
    @NotNull
    private final List<String> titles = new ArrayList<>();

    /**
     * Every declared list of values.
     */
    @NotNull
    private final List<ScopeValues> values = new ArrayList<>();

    /**
     * Creates the recorder.
     *
     * @param ref the scope
     * @throws NullPointerException if {@code ref} is {@code null}
     */
    public DeclaredScope(@NotNull final ScopeRef ref) {
        this.ref = Objects.requireNonNull(ref, "ref");
    }

    /**
     * Returns the scope.
     *
     * @return the reference
     */
    @NotNull
    public ScopeRef ref() {
        return this.ref;
    }

    /**
     * Records the title.
     *
     * @param title the title
     * @return this recorder
     */
    @NotNull
    @Override
    public ScopeSpec title(@NotNull final String title) {
        this.titles.add(Objects.requireNonNull(title, "title"));
        return this;
    }

    /**
     * Records the values.
     *
     * @param values lists the values
     * @return this recorder
     */
    @NotNull
    @Override
    public ScopeSpec values(@NotNull final ScopeValues values) {
        this.values.add(Objects.requireNonNull(values, "values"));
        return this;
    }

    /**
     * Checks the declaration.
     *
     * @param module   the module's id, or {@code null} if it is missing
     * @param problems receives the problems
     * @return the definition, or {@code null} if the declaration has problems
     */
    @Nullable
    public ScopeDefinition check(@Nullable final ModuleId module, @NotNull final List<String> problems) {
        final int before = problems.size();
        final String what = "scope " + this.ref;
        if (module != null && !this.ref.module().equals(module)) {
            problems.add("The " + what + " belongs to module " + this.ref.module() + ", not to " + module
                    + "; a module declares only its own scopes, created with ScopeRef.of(" + module + ", ...)");
        }
        final String title = Declarations.title(Declarations.once(this.titles, "the title of " + what,
                ".title(\"Language\")", problems), what, problems);
        final ScopeValues checked = Declarations.once(this.values, "the values of " + what,
                ".values(context -> ...)", problems);
        if (problems.size() > before || title == null || checked == null) {
            return null;
        }
        return new ScopeDefinition(this.ref, title, checked);
    }
}
