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


package de.splatgames.parison.module.api.action.internal;

import de.splatgames.parison.module.api.ModuleId;
import de.splatgames.parison.module.api.action.ActionDefinition;
import de.splatgames.parison.module.api.action.ActionProvider;
import de.splatgames.parison.module.api.action.ActionRef;
import de.splatgames.parison.module.api.action.ActionSpec;
import de.splatgames.parison.module.api.action.DocumentText;
import de.splatgames.parison.module.api.action.NewDocument;
import de.splatgames.parison.module.api.action.TextSlots;
import de.splatgames.parison.module.api.action.TextWriter;
import de.splatgames.parison.module.api.document.DocumentType;
import de.splatgames.parison.module.api.scope.ScopeRef;
import de.splatgames.parison.module.api.tool.ToolIntent;
import de.splatgames.parison.module.api.tool.internal.Declarations;
import de.splatgames.parison.module.api.tool.internal.ToolFields;
import java.util.AbstractMap;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Function;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * Records the declaration of one action and checks it once {@code define} has returned.
 *
 * <p>Every method records what it is given and never throws for a wrong value; {@link #check} reports the problems.
 * Instances are confined to the thread that runs {@code define}.
 *
 * @param <I> the input record
 * @param <O> the output record
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ApiStatus.Internal
public final class DeclaredAction<I extends Record, O extends Record> implements ActionSpec<I, O> {

    /**
     * The action.
     */
    @NotNull
    private final ActionRef<I, O> ref;

    /**
     * The action's code.
     */
    @NotNull
    private final ActionProvider<I, O> provider;

    /**
     * Every declared title.
     */
    @NotNull
    private final List<String> titles = new ArrayList<>();

    /**
     * Every declared intent.
     */
    @NotNull
    private final List<ToolIntent> intents = new ArrayList<>();

    /**
     * The declared document types, in declaration order.
     */
    @NotNull
    private final List<DocumentType<?>> documents = new ArrayList<>();

    /**
     * The declared scopes, in declaration order.
     */
    @NotNull
    private final List<ScopeRef> scopes = new ArrayList<>();

    /**
     * How often the action was declared nested only.
     */
    private int nestedOnly;

    /**
     * The document types the action makes for the generic creation tool, with their input functions, in
     * declaration order; a type may repeat, which {@link #check} reports.
     */
    @NotNull
    private final List<Map.Entry<DocumentType<?>, Function<? super NewDocument, ? extends I>>> creates =
            new ArrayList<>();

    /**
     * The document types whose texts the action writes for the generic text tool, with their input functions, in
     * declaration order; a type may repeat, which {@link #check} reports.
     */
    @NotNull
    private final List<Map.Entry<DocumentType<?>, TextWriter<? extends I>>> texts =
            new ArrayList<>();

    /**
     * Creates a recorder.
     *
     * @param ref      the action
     * @param provider the action's code
     * @throws NullPointerException if an argument is {@code null}
     */
    public DeclaredAction(@NotNull final ActionRef<I, O> ref, @NotNull final ActionProvider<I, O> provider) {
        this.ref = Objects.requireNonNull(ref, "ref");
        this.provider = Objects.requireNonNull(provider, "provider");
    }

    /**
     * Returns the action.
     *
     * @return the reference
     */
    @NotNull
    public ActionRef<I, O> ref() {
        return this.ref;
    }

    /**
     * Records a title.
     *
     * @param title the title
     * @return this recorder
     */
    @NotNull
    @Override
    public ActionSpec<I, O> title(@NotNull final String title) {
        this.titles.add(Objects.requireNonNull(title, "title"));
        return this;
    }

    /**
     * Records an intent.
     *
     * @param intent the intent
     * @return this recorder
     */
    @NotNull
    @Override
    public ActionSpec<I, O> intent(@NotNull final ToolIntent intent) {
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
    public ActionSpec<I, O> documents(@NotNull final DocumentType<?>... types) {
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
    public ActionSpec<I, O> scope(@NotNull final ScopeRef scope) {
        this.scopes.add(Objects.requireNonNull(scope, "scope"));
        return this;
    }

    /**
     * Records that only actions and agent tools run the action.
     *
     * @return this recorder
     */
    @NotNull
    @Override
    public ActionSpec<I, O> nestedOnly() {
        this.nestedOnly++;
        return this;
    }

    /**
     * Records a document type the action makes.
     *
     * @param type  the document type
     * @param input turns an agent's request into the action's input
     * @return this recorder
     */
    @NotNull
    @Override
    public ActionSpec<I, O> creates(@NotNull final DocumentType<?> type,
                                    @NotNull final Function<? super NewDocument, ? extends I> input) {
        this.creates.add(new AbstractMap.SimpleImmutableEntry<>(Objects.requireNonNull(type, "type"),
                Objects.requireNonNull(input, "input")));
        return this;
    }

    /**
     * Records a document type whose texts the action writes.
     *
     * @param <T>   the content type of the documents
     * @param type  the document type
     * @param slots tells which text slots a document has
     * @param input turns one text into the action's input
     * @return this recorder
     */
    @NotNull
    @Override
    public <T> ActionSpec<I, O> writesTexts(@NotNull final DocumentType<T> type,
                                            @NotNull final TextSlots<? super T> slots,
                                            @NotNull final Function<? super DocumentText, ? extends I> input) {
        this.texts.add(new AbstractMap.SimpleImmutableEntry<>(Objects.requireNonNull(type, "type"),
                TextWriter.of(type, slots, input)));
        return this;
    }

    /**
     * Checks the declaration.
     *
     * @param module   the module's id, or {@code null} if it is missing
     * @param declared the scopes the module declares
     * @param problems receives the problems
     * @return the definition, or {@code null} if the declaration has problems
     */
    @Nullable
    public ActionDefinition<I, O> check(@Nullable final ModuleId module,
                                        @NotNull final Set<ScopeRef> declared,
                                        @NotNull final List<String> problems) {
        final int before = problems.size();
        final String what = "action " + this.ref.id();
        if (module != null && !this.ref.module().equals(module)) {
            problems.add("The " + what + " belongs to module " + this.ref.module() + ", not to " + module
                    + "; a module offers only its own actions, created with ActionRef.of(" + module + ", ...)");
        }
        final String title = Declarations.title(Declarations.once(this.titles, "the title of " + what,
                ".title(\"Rename export key\")", problems), what, problems);
        final ToolIntent intent = Declarations.once(this.intents, "the intent of " + what,
                ".intent(ToolIntent.CHANGE)", problems);
        ToolFields.checkDerivable(this.ref.input(), "the input of " + what, problems);
        ToolFields.checkDerivable(this.ref.output(), "the output of " + what, problems);
        for (final DocumentType<?> type : this.documents) {
            if (module != null && !type.module().equals(module)) {
                problems.add("The " + what + " names the document type " + type.id() + " of another module; an "
                        + "action changes only its own module's documents and reads others through services");
            }
        }
        for (final ScopeRef scope : this.scopes) {
            if (!declared.contains(scope)) {
                problems.add("The " + what + " names the scope " + scope + ", which the module does not declare; "
                        + "declare it with module.scope(" + scope.id() + ")");
            }
        }
        if (this.nestedOnly > 1) {
            problems.add("The " + what + " is declared nested only " + this.nestedOnly + " times; declare "
                    + ".nestedOnly() once");
        }
        final Map<DocumentType<?>, Function<? super NewDocument, ? extends I>> made = this.served(what, "creates",
                ToolIntent.ADD, intent, this.creates, problems);
        final Map<DocumentType<?>, TextWriter<? extends I>> written = this.served(what,
                "writesTexts", ToolIntent.CHANGE, intent, this.texts, problems);
        if (problems.size() > before || title == null || intent == null) {
            return null;
        }
        return new ActionDefinition<>(this.ref, title, intent, this.documents, this.scopes, this.provider,
                this.nestedOnly > 0, made, written);
    }

    /**
     * Checks the types an action serves a generic tool for: each is named in {@link #documents}, named once, and the
     * action's intent fits the tool.
     *
     * @param <F>      the input function's type
     * @param what     the action, as problems name it
     * @param method   the declaring method, as problems name it
     * @param needed   the intent the generic tool needs
     * @param intent   the action's declared intent, or {@code null} if it is missing
     * @param declared the declared types with their functions
     * @param problems receives the problems
     * @return the types with their functions
     */
    @NotNull
    private <F> Map<DocumentType<?>, F> served(@NotNull final String what,
                                               @NotNull final String method,
                                               @NotNull final ToolIntent needed,
                                               @Nullable final ToolIntent intent,
                                               @NotNull final List<Map.Entry<DocumentType<?>, F>> declared,
                                               @NotNull final List<String> problems) {
        final Map<DocumentType<?>, F> served = new LinkedHashMap<>();
        if (!declared.isEmpty() && intent != null && intent != needed) {
            problems.add("The " + what + " declares ." + method + "(...) but has the intent " + intent + "; declare "
                    + ".intent(ToolIntent." + needed + ")");
        }
        for (final Map.Entry<DocumentType<?>, F> entry : declared) {
            final DocumentType<?> type = entry.getKey();
            if (!this.documents.contains(type)) {
                problems.add("The " + what + " declares ." + method + "(" + type.id() + ", ...) but does not name "
                        + "that type in .documents(...); name it there too");
            }
            if (served.putIfAbsent(type, entry.getValue()) != null) {
                problems.add("The " + what + " declares ." + method + "(" + type.id() + ", ...) more than once; "
                        + "declare it once");
            }
        }
        return served;
    }
}
