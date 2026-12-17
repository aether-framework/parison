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
import de.splatgames.parison.module.api.prompt.ArgumentCompleter;
import de.splatgames.parison.module.api.prompt.PromptDefinition;
import de.splatgames.parison.module.api.prompt.PromptProvider;
import de.splatgames.parison.module.api.prompt.PromptRef;
import de.splatgames.parison.module.api.prompt.PromptSpec;
import java.lang.reflect.RecordComponent;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * Records the declaration of one prompt and checks it into a {@link PromptDefinition}.
 *
 * <p>The class is internal to Parison and not for modules. Instances are confined to the thread that runs
 * {@code define}.
 *
 * @param <A> the argument record
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ApiStatus.Internal
public final class DeclaredPrompt<A extends Record> implements PromptSpec<A> {

    /**
     * The prompt.
     */
    @NotNull
    private final PromptRef<A> ref;

    /**
     * Renders the prompt.
     */
    @NotNull
    private final PromptProvider<A> provider;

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
     * Every declared completer with its argument name, in order.
     */
    @NotNull
    private final List<Map.Entry<String, ArgumentCompleter>> completers = new ArrayList<>();

    /**
     * Creates the recorder.
     *
     * @param ref      the prompt
     * @param provider renders the prompt
     * @throws NullPointerException if an argument is {@code null}
     */
    public DeclaredPrompt(@NotNull final PromptRef<A> ref, @NotNull final PromptProvider<A> provider) {
        this.ref = Objects.requireNonNull(ref, "ref");
        this.provider = Objects.requireNonNull(provider, "provider");
    }

    /**
     * Returns the prompt.
     *
     * @return the reference
     */
    @NotNull
    public PromptRef<A> ref() {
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
    public PromptSpec<A> title(@NotNull final String title) {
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
    public PromptSpec<A> description(@NotNull final String description) {
        this.descriptions.add(Objects.requireNonNull(description, "description"));
        return this;
    }

    /**
     * Records a completer.
     *
     * @param argument  the argument's name
     * @param completer the completer
     * @return this recorder
     */
    @NotNull
    @Override
    public PromptSpec<A> complete(@NotNull final String argument, @NotNull final ArgumentCompleter completer) {
        this.completers.add(Map.entry(Objects.requireNonNull(argument, "argument"),
                Objects.requireNonNull(completer, "completer")));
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
    public PromptDefinition<A> check(@Nullable final ModuleId module, @NotNull final List<String> problems) {
        final int before = problems.size();
        final String what = "prompt " + this.ref.id();
        if (module != null && !this.ref.module().equals(module)) {
            problems.add("The " + what + " belongs to module " + this.ref.module() + ", not to " + module
                    + "; a module offers only its own prompts, created with PromptRef.of(" + module + ", ...)");
        }
        final String title = Declarations.title(Declarations.once(this.titles, "the title of " + what,
                ".title(\"Review strings\")", problems), what, problems);
        final String description = Declarations.description(Declarations.once(this.descriptions,
                "the description of " + what, ".description(\"What the prompt asks the model to do\")", problems),
                what, problems);
        ToolFields.checkArguments(this.ref.arguments(), "the arguments of " + what, problems);
        final List<String> names = new ArrayList<>();
        for (final RecordComponent component : this.ref.arguments().getRecordComponents()) {
            names.add(component.getName());
        }
        final Map<String, ArgumentCompleter> checked = new LinkedHashMap<>();
        for (final Map.Entry<String, ArgumentCompleter> completer : this.completers) {
            if (!names.contains(completer.getKey())) {
                problems.add("The " + what + " completes the argument " + completer.getKey() + ", which its "
                        + "argument record does not have; it has " + names);
            } else if (checked.put(completer.getKey(), completer.getValue()) != null) {
                problems.add("The " + what + " completes the argument " + completer.getKey() + " more than once");
            }
        }
        if (problems.size() > before || title == null || description == null) {
            return null;
        }
        return new PromptDefinition<>(this.ref, title, description, checked, this.provider);
    }
}
