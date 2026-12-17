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
import de.splatgames.parison.module.api.document.DocumentType;
import de.splatgames.parison.module.api.scope.ScopeRef;
import de.splatgames.parison.module.api.tool.ToolDefinition;
import de.splatgames.parison.module.api.tool.ToolIntent;
import de.splatgames.parison.module.api.tool.ToolProvider;
import de.splatgames.parison.module.api.tool.ToolRef;
import de.splatgames.parison.module.api.tool.ToolSpec;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * Records the declaration of one tool and checks it into a {@link ToolDefinition}.
 *
 * <p>The class is internal to Parison and not for modules. Instances are confined to the thread that runs
 * {@code define}.
 *
 * @param <I> the input record
 * @param <O> the output record
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ApiStatus.Internal
public final class DeclaredTool<I extends Record, O extends Record> implements ToolSpec<I, O> {

    /**
     * The tool.
     */
    @NotNull
    private final ToolRef<I, O> ref;

    /**
     * The tool's code.
     */
    @NotNull
    private final ToolProvider<I, O> provider;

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
     * Every declared intent.
     */
    @NotNull
    private final List<ToolIntent> intents = new ArrayList<>();

    /**
     * The declared document types, in order, each once.
     */
    @NotNull
    private final Set<DocumentType<?>> documents = new LinkedHashSet<>();

    /**
     * The declared scopes, in order, each once.
     */
    @NotNull
    private final Set<ScopeRef> scopes = new LinkedHashSet<>();

    /**
     * Whether a repeated call changes nothing more.
     */
    private boolean idempotent;

    /**
     * Creates the recorder.
     *
     * @param ref      the tool
     * @param provider the tool's code
     * @throws NullPointerException if an argument is {@code null}
     */
    public DeclaredTool(@NotNull final ToolRef<I, O> ref, @NotNull final ToolProvider<I, O> provider) {
        this.ref = Objects.requireNonNull(ref, "ref");
        this.provider = Objects.requireNonNull(provider, "provider");
    }

    /**
     * Returns the tool.
     *
     * @return the reference
     */
    @NotNull
    public ToolRef<I, O> ref() {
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
    public ToolSpec<I, O> title(@NotNull final String title) {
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
    public ToolSpec<I, O> description(@NotNull final String description) {
        this.descriptions.add(Objects.requireNonNull(description, "description"));
        return this;
    }

    /**
     * Records the intent.
     *
     * @param intent the intent
     * @return this recorder
     */
    @NotNull
    @Override
    public ToolSpec<I, O> intent(@NotNull final ToolIntent intent) {
        this.intents.add(Objects.requireNonNull(intent, "intent"));
        return this;
    }

    /**
     * Records document types.
     *
     * @param types the document types
     * @return this recorder
     */
    @NotNull
    @Override
    public ToolSpec<I, O> documents(@NotNull final DocumentType<?>... types) {
        for (final DocumentType<?> type : Objects.requireNonNull(types, "types")) {
            this.documents.add(Objects.requireNonNull(type, "type"));
        }
        return this;
    }

    /**
     * Records a scope.
     *
     * @param scope the scope
     * @return this recorder
     */
    @NotNull
    @Override
    public ToolSpec<I, O> scope(@NotNull final ScopeRef scope) {
        this.scopes.add(Objects.requireNonNull(scope, "scope"));
        return this;
    }

    /**
     * Records whether a repeated call changes nothing more.
     *
     * @param idempotent whether a repeated call changes nothing more
     * @return this recorder
     */
    @NotNull
    @Override
    public ToolSpec<I, O> idempotent(final boolean idempotent) {
        this.idempotent = idempotent;
        return this;
    }

    /**
     * Checks the declaration.
     *
     * @param module   the module's id, or {@code null} if it is missing
     * @param scopes   the scopes the module declares
     * @param problems receives the problems
     * @return the definition, or {@code null} if the declaration has problems
     */
    @Nullable
    public ToolDefinition<I, O> check(@Nullable final ModuleId module,
                                      @NotNull final Set<ScopeRef> scopes,
                                      @NotNull final List<String> problems) {
        final int before = problems.size();
        final String what = "tool " + this.ref.id();
        if (module != null && !this.ref.module().equals(module)) {
            problems.add("The " + what + " belongs to module " + this.ref.module() + ", not to " + module
                    + "; a module offers only its own tools, created with ToolRef.of(" + module + ", ...)");
        }
        final String title = Declarations.title(Declarations.once(this.titles, "the title of " + what,
                ".title(\"Set translations\")", problems), what, problems);
        final String description = Declarations.description(Declarations.once(this.descriptions,
                "the description of " + what, ".description(\"What the tool does and when to use it\")", problems),
                what, problems);
        final ToolIntent intent = Declarations.once(this.intents, "the intent of " + what,
                ".intent(ToolIntent.READ)", problems);
        ToolFields.checkDescribed(this.ref.input(), "the input of " + what, problems);
        ToolFields.checkDerivable(this.ref.input(), "the input of " + what, problems);
        ToolFields.checkDerivable(this.ref.output(), "the output of " + what, problems);
        for (final DocumentType<?> type : this.documents) {
            if (module != null && !type.module().equals(module)) {
                problems.add("The " + what + " names the document type " + type.id() + " of another module; a tool "
                        + "changes only its own module's documents and reads others through services");
            }
        }
        for (final ScopeRef scope : this.scopes) {
            if (!scopes.contains(scope)) {
                problems.add("The " + what + " names the scope " + scope + ", which the module does not declare; "
                        + "declare it with module.scope(" + scope.id() + ")");
            }
        }
        if (problems.size() > before || title == null || description == null || intent == null) {
            return null;
        }
        return new ToolDefinition<>(this.ref, title, description, intent, List.copyOf(this.documents),
                List.copyOf(this.scopes), this.idempotent, this.provider);
    }
}
