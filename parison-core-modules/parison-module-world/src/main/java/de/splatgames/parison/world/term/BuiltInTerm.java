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

package de.splatgames.parison.world.term;

import de.splatgames.parison.module.api.LocalizedText;
import de.splatgames.parison.module.api.field.FieldSchema;
import de.splatgames.parison.world.api.condition.Verdict;
import de.splatgames.parison.world.api.extension.ConditionTerm;
import de.splatgames.parison.world.api.extension.TermContext;
import de.splatgames.parison.world.api.settings.WorldSettings;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;
import tools.jackson.databind.JsonNode;

/**
 * A term of the world itself: it checks its parameters first and decides only terms whose parameters are sound, so
 * a broken parameter is always unknown, never false.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
abstract class BuiltInTerm implements ConditionTerm {

    /**
     * The term's name.
     */
    @NotNull
    private final String name;

    /**
     * What people read for the term.
     */
    @NotNull
    private final LocalizedText title;

    /**
     * The parameters' schema.
     */
    @NotNull
    private final FieldSchema parameters;

    /**
     * Creates a term.
     *
     * @param name       the term's name
     * @param title      what people read
     * @param parameters the parameters' schema
     */
    BuiltInTerm(@NotNull final String name, @NotNull final LocalizedText title,
                @NotNull final FieldSchema parameters) {
        this.name = Objects.requireNonNull(name, "name");
        this.title = Objects.requireNonNull(title, "title");
        this.parameters = Objects.requireNonNull(parameters, "parameters");
    }

    /**
     * Returns the term's name.
     *
     * @return the name
     */
    @NotNull
    @Override
    public final String name() {
        return this.name;
    }

    /**
     * Returns what people read for the term.
     *
     * @return the title
     */
    @NotNull
    @Override
    public final LocalizedText title() {
        return this.title;
    }

    /**
     * Returns the parameters' schema.
     *
     * @return the schema
     */
    @NotNull
    @Override
    public final FieldSchema parameters() {
        return this.parameters;
    }

    /**
     * Decides the term, or answers unknown with the first fault of its parameters.
     *
     * @param context the situation, the subject and the parameters
     * @return the verdict
     */
    @NotNull
    @Override
    public final Verdict evaluate(@NotNull final TermContext context) {
        final List<String> problems = this.problems(context.params(), context.settings());
        if (!problems.isEmpty()) {
            final String problem = problems.getFirst();
            return Verdict.unknown(Texts.of("Cannot be decided: " + problem, "Nicht entscheidbar: " + problem,
                    "判定できません: " + problem));
        }
        return this.decide(context);
    }

    /**
     * Finds the faults of the parameters.
     *
     * @param params   the parameters
     * @param settings the world settings
     * @return the faults, empty if none
     */
    @NotNull
    @Unmodifiable
    @Override
    public abstract List<String> problems(@NotNull final Map<String, JsonNode> params,
                                          @NotNull final WorldSettings settings);

    /**
     * Decides a term whose parameters are sound.
     *
     * @param context the situation, the subject and the parameters
     * @return the verdict
     */
    @NotNull
    abstract Verdict decide(@NotNull final TermContext context);
}
