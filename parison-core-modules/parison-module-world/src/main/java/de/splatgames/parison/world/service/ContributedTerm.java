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

package de.splatgames.parison.world.service;

import de.splatgames.parison.module.api.LocalizedText;
import de.splatgames.parison.module.api.extension.Contributed;
import de.splatgames.parison.module.api.field.FieldSchema;
import de.splatgames.parison.world.api.condition.Verdict;
import de.splatgames.parison.world.api.extension.ConditionTerm;
import de.splatgames.parison.world.api.extension.TermContext;
import de.splatgames.parison.world.api.settings.WorldSettings;
import de.splatgames.parison.world.term.Texts;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;
import tools.jackson.databind.JsonNode;

/**
 * A term another module contributes, called so that its failures are reported against that module and contained:
 * a term that throws or answers {@code null} is unknown, its parameters are taken as none, its faults as none.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class ContributedTerm implements ConditionTerm {

    /**
     * The contribution.
     */
    @NotNull
    private final Contributed<ConditionTerm> contribution;

    /**
     * The term's name, read once.
     */
    @NotNull
    private final String name;

    /**
     * Creates the wrapper.
     *
     * @param contribution the contribution
     * @param name         the term's name, already read through the contribution
     */
    ContributedTerm(@NotNull final Contributed<ConditionTerm> contribution, @NotNull final String name) {
        this.contribution = Objects.requireNonNull(contribution, "contribution");
        this.name = Objects.requireNonNull(name, "name");
    }

    /**
     * Returns the term's name.
     *
     * @return the name
     */
    @NotNull
    @Override
    public String name() {
        return this.name;
    }

    /**
     * Returns the term's title, or its name if the term fails to say.
     *
     * @return the title
     */
    @NotNull
    @Override
    public LocalizedText title() {
        return this.contribution.call(ConditionTerm::title).orElseGet(() -> LocalizedText.of(this.name));
    }

    /**
     * Returns the term's parameters, or none if the term fails to say.
     *
     * @return the schema
     */
    @NotNull
    @Override
    public FieldSchema parameters() {
        return this.contribution.call(ConditionTerm::parameters).orElseGet(FieldSchema::of);
    }

    /**
     * Decides the term, or answers unknown if it fails.
     *
     * @param context the situation, the subject and the parameters
     * @return the verdict
     */
    @NotNull
    @Override
    public Verdict evaluate(@NotNull final TermContext context) {
        return this.contribution.call(term -> term.evaluate(context)).orElseGet(() -> Verdict.unknown(Texts.of(
                "The term " + this.name + " of " + this.contribution.contributor().value() + " failed",
                "Die Bedingung " + this.name + " von " + this.contribution.contributor().value()
                        + " ist fehlgeschlagen",
                this.contribution.contributor().value() + " の条件 " + this.name + " が失敗しました")));
    }

    /**
     * Finds the faults of the parameters, or none if the term fails to say.
     *
     * @param params   the parameters
     * @param settings the world settings
     * @return the faults
     */
    @NotNull
    @Unmodifiable
    @Override
    public List<String> problems(@NotNull final Map<String, JsonNode> params, @NotNull final WorldSettings settings) {
        return this.contribution.call(term -> term.problems(params, settings)).map(List::copyOf).orElse(List.of());
    }
}
