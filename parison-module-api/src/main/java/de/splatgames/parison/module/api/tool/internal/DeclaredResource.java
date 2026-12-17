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
import de.splatgames.parison.module.api.resource.ResourceDefinition;
import de.splatgames.parison.module.api.resource.ResourceProvider;
import de.splatgames.parison.module.api.resource.ResourceRef;
import de.splatgames.parison.module.api.resource.ResourceSpec;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * Records the declaration of one kind of resource and checks it into a {@link ResourceDefinition}.
 *
 * <p>The class is internal to Parison and not for modules. Instances are confined to the thread that runs
 * {@code define}.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ApiStatus.Internal
public final class DeclaredResource implements ResourceSpec {

    /**
     * The resources' reference.
     */
    @NotNull
    private final ResourceRef ref;

    /**
     * Lists and reads the resources.
     */
    @NotNull
    private final ResourceProvider provider;

    /**
     * Every declared title.
     */
    @NotNull
    private final List<String> titles = new ArrayList<>();

    /**
     * Every declared description.
     */
    @NotNull
    private final List<String> descriptions = new ArrayList<>();

    /**
     * Creates the recorder.
     *
     * @param ref      the resources' reference
     * @param provider lists and reads the resources
     * @throws NullPointerException if an argument is {@code null}
     */
    public DeclaredResource(@NotNull final ResourceRef ref, @NotNull final ResourceProvider provider) {
        this.ref = Objects.requireNonNull(ref, "ref");
        this.provider = Objects.requireNonNull(provider, "provider");
    }

    /**
     * Returns the resources' reference.
     *
     * @return the reference
     */
    @NotNull
    public ResourceRef ref() {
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
    public ResourceSpec title(@NotNull final String title) {
        this.titles.add(Objects.requireNonNull(title, "title"));
        return this;
    }

    /**
     * Records the description.
     *
     * @param description the description
     * @return this recorder
     */
    @NotNull
    @Override
    public ResourceSpec description(@NotNull final String description) {
        this.descriptions.add(Objects.requireNonNull(description, "description"));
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
    public ResourceDefinition check(@Nullable final ModuleId module, @NotNull final List<String> problems) {
        final int before = problems.size();
        final String what = "resource " + this.ref.id();
        if (module != null && !this.ref.module().equals(module)) {
            problems.add("The " + what + " belongs to module " + this.ref.module() + ", not to " + module
                    + "; a module offers only its own resources, created with ResourceRef.of(" + module + ", ...)");
        }
        if (this.ref.variables().contains("project")) {
            problems.add("The template " + this.ref.uriTemplate() + " of " + what + " has the variable project, "
                    + "which the server's address template already uses for the project; name it after what it "
                    + "picks, for example {table}");
        }
        final String title = Declarations.title(Declarations.once(this.titles, "the title of " + what,
                ".title(\"Table as CSV\")", problems), what, problems);
        final String description = Declarations.description(Declarations.once(this.descriptions,
                "the description of " + what, ".description(\"What the resources hold\")", problems), what,
                problems);
        if (problems.size() > before || title == null || description == null) {
            return null;
        }
        return new ResourceDefinition(this.ref, title, description, this.provider);
    }
}
