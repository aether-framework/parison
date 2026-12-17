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

package de.splatgames.parison.world.api.extension;

import de.splatgames.parison.map.api.LocationRef;
import de.splatgames.parison.module.api.reference.DocumentRef;
import de.splatgames.parison.module.api.service.Services;
import de.splatgames.parison.world.api.condition.ConditionScope;
import de.splatgames.parison.world.api.condition.Subject;
import de.splatgames.parison.world.api.declaration.FlagDeclaration;
import de.splatgames.parison.world.api.declaration.VariableDeclaration;
import de.splatgames.parison.world.api.declaration.VariableValue;
import de.splatgames.parison.world.api.effect.FactKey;
import de.splatgames.parison.world.api.effect.FactValue;
import de.splatgames.parison.world.api.effect.WorldMoment;
import de.splatgames.parison.world.api.settings.WorldSettings;
import de.splatgames.parison.world.api.situation.Situation;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;
import tools.jackson.databind.JsonNode;

/**
 * What a {@link ConditionTerm} decides on: the situation, the project's world settings, the term's subject and
 * parameters, and the scope that knows who and where.
 *
 * <p>The helpers answer the common questions with the rules every term should follow: a flag or variable the
 * situation does not name has its declared start value; one that is not declared is empty, so the term answers
 * unknown.
 *
 * <p>A term that decides on project data, such as what another module keeps on a character, reads it through
 * {@link #services()}: the services answer for the project the condition is asked in and for the person who asks.
 * A test builds a context with {@link #of(Situation, WorldSettings, Subject, Map, ConditionScope)}, or with
 * {@link #of(Situation, WorldSettings, Subject, Map, ConditionScope, Services)} for a term that reads services.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ApiStatus.NonExtendable
public interface TermContext {

    /**
     * Returns the situation.
     *
     * @return the situation
     */
    @NotNull
    Situation situation();

    /**
     * Returns the project's world settings.
     *
     * @return the settings
     */
    @NotNull
    WorldSettings settings();

    /**
     * Returns the subject the condition names.
     *
     * @return the subject
     */
    @NotNull
    Subject subject();

    /**
     * Returns the term's parameters.
     *
     * @return the parameters by name
     */
    @NotNull
    @Unmodifiable
    Map<String, JsonNode> params();

    /**
     * Returns who and where the condition is asked for.
     *
     * @return the scope
     */
    @NotNull
    ConditionScope scope();

    /**
     * Returns the services of the modules enabled in the project, for a term that decides on project data.
     *
     * <p>The services answer for the project the condition is asked in and for the person who asks, as
     * {@link de.splatgames.parison.module.api.check.CheckContext#services()} does for a check. A term asks for a
     * service each time it is evaluated and never keeps it; a service that is missing makes the answer unknown, never
     * false:
     *
     * <pre>{@code
     * Optional<Characters> characters = context.services().find(NpcApi.CHARACTERS);
     * Optional<Shop> shop = context.subjectCharacter().map(CharacterRef::new).flatMap(character -> characters
     *         .flatMap(found -> found.aspect(character, SHOP, ShopData.CURRENT, Shop.CODEC)));
     * if (shop.isEmpty()) {
     *     return Verdict.unknown(Texts.of("The shop is not known", ...));
     * }
     * }</pre>
     *
     * <p>The default answers none, as a context made for a test without services does.
     *
     * @return the services
     * @since 0.1.0
     */
    @NotNull
    default Services services() {
        return Services.none();
    }

    /**
     * Returns one parameter.
     *
     * @param name the parameter's name
     * @return its value, or empty
     * @throws NullPointerException if {@code name} is {@code null}
     */
    @NotNull
    default Optional<JsonNode> param(@NotNull final String name) {
        return Optional.ofNullable(this.params().get(Objects.requireNonNull(name, "name")));
    }

    /**
     * Returns the character the subject names, if any.
     *
     * @return the character, or empty for the place, the player, or {@link Subject#THIS} without a character
     */
    @NotNull
    default Optional<DocumentRef> subjectCharacter() {
        return this.scope().character(this.subject());
    }

    /**
     * Returns where the subject is, if the scope knows it.
     *
     * @return the location, or empty
     */
    @NotNull
    default Optional<LocationRef> subjectLocation() {
        return this.scope().locationOf(this.subject());
    }

    /**
     * Returns a flag's value: the situation's, else its start value.
     *
     * @param id the flag's stable id
     * @return the value, or empty if no such flag is declared
     * @throws NullPointerException if {@code id} is {@code null}
     */
    @NotNull
    default Optional<Boolean> flag(@NotNull final String id) {
        Objects.requireNonNull(id, "id");
        for (final FlagDeclaration flag : this.settings().flags()) {
            if (flag.id().equals(id)) {
                return Optional.of(this.situation().flags().getOrDefault(id, flag.start()));
            }
        }
        return Optional.empty();
    }

    /**
     * Returns a variable's value: the situation's if it has the declared type, else its start value.
     *
     * @param id the variable's stable id
     * @return the value, or empty if no such variable is declared or a change left its value unknown
     * @throws NullPointerException if {@code id} is {@code null}
     */
    @NotNull
    default Optional<VariableValue> variable(@NotNull final String id) {
        Objects.requireNonNull(id, "id");
        for (final VariableDeclaration variable : this.settings().variables()) {
            if (variable.id().equals(id)) {
                final VariableValue value = this.situation().variables().get(id);
                return Optional.of(value != null && value.type() == variable.type() ? value : variable.start());
            }
        }
        return Optional.empty();
    }

    /**
     * Returns what is known about a fact of a module, such as how many carrots the player holds.
     *
     * <p>Most conditions are asked where nobody knows any fact, so a term answers with the
     * {@link de.splatgames.parison.world.api.condition.Truth} that {@link FactValue#atLeast(long)} and
     * {@link FactValue#is(de.splatgames.parison.world.api.declaration.VariableValue)} return, and never takes "not
     * known" for "no".
     *
     * @param key the fact
     * @return what is known; by default that it is {@linkplain FactValue#notKnown(FactKey) not known}
     * @throws NullPointerException if {@code key} is {@code null}
     * @since 0.1.0
     */
    @NotNull
    default FactValue fact(@NotNull final FactKey key) {
        return FactValue.notKnown(key);
    }

    /**
     * Returns the chosen value of a situation input.
     *
     * @param input the input's id, {@code <module id>/<name>}
     * @return the chosen value, or empty if the situation does not name it
     * @throws NullPointerException if {@code input} is {@code null}
     */
    @NotNull
    default Optional<String> input(@NotNull final String input) {
        return Optional.ofNullable(this.situation().inputs().get(Objects.requireNonNull(input, "input")));
    }

    /**
     * Returns a context, for evaluating a term directly, as a test does.
     *
     * @param situation the situation
     * @param settings  the world settings
     * @param subject   the subject
     * @param params    the parameters
     * @param scope     the scope
     * @return the context
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    @Contract("_, _, _, _, _ -> new")
    static TermContext of(@NotNull final Situation situation,
                          @NotNull final WorldSettings settings,
                          @NotNull final Subject subject,
                          @NotNull final Map<String, JsonNode> params,
                          @NotNull final ConditionScope scope) {
        return new HeldTermContext(situation, settings, subject, Map.copyOf(params), scope, Services.none(),
                Optional.empty());
    }

    /**
     * Returns a context with services, for evaluating a term that reads project data directly, as a test does.
     *
     * <pre>{@code
     * TermContext context = TermContext.of(situation, WorldSettings.EMPTY, Subject.THIS, Map.of(),
     *         ConditionScope.of(mira), Services.of(call, List.of(fakeCharacters)));
     * }</pre>
     *
     * @param situation the situation
     * @param settings  the world settings
     * @param subject   the subject
     * @param params    the parameters
     * @param scope     the scope
     * @param services  the services {@link #services()} answers with
     * @return the context
     * @throws NullPointerException if an argument is {@code null}
     * @since 0.1.0
     */
    @NotNull
    @Contract("_, _, _, _, _, _ -> new")
    static TermContext of(@NotNull final Situation situation,
                          @NotNull final WorldSettings settings,
                          @NotNull final Subject subject,
                          @NotNull final Map<String, JsonNode> params,
                          @NotNull final ConditionScope scope,
                          @NotNull final Services services) {
        return new HeldTermContext(situation, settings, subject, Map.copyOf(params), scope,
                Objects.requireNonNull(services, "services"), Optional.empty());
    }

    /**
     * Returns a context at a moment, whose facts {@link #fact(FactKey)} answers with.
     *
     * @param moment   the moment
     * @param settings the world settings
     * @param subject  the subject
     * @param params   the parameters
     * @param scope    the scope
     * @param services the services {@link #services()} answers with
     * @return the context
     * @throws NullPointerException if an argument is {@code null}
     * @since 0.1.0
     */
    @NotNull
    @Contract("_, _, _, _, _, _ -> new")
    static TermContext of(@NotNull final WorldMoment moment,
                          @NotNull final WorldSettings settings,
                          @NotNull final Subject subject,
                          @NotNull final Map<String, JsonNode> params,
                          @NotNull final ConditionScope scope,
                          @NotNull final Services services) {
        return new HeldTermContext(Objects.requireNonNull(moment, "moment").situation(), settings, subject,
                Map.copyOf(params), scope, services, Optional.of(moment));
    }
}
