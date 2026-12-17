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
package de.splatgames.parison.dialog.play;

import de.splatgames.aether.datafixers.api.codec.Codec;
import de.splatgames.parison.module.api.LocalizedText;
import de.splatgames.parison.module.api.data.JsonNodeOps;
import de.splatgames.parison.module.api.reference.DocumentRef;
import de.splatgames.parison.world.api.condition.Condition;
import de.splatgames.parison.world.api.condition.Explanation;
import de.splatgames.parison.world.api.condition.Subject;
import de.splatgames.parison.world.api.condition.Terms;
import de.splatgames.parison.world.api.condition.Truth;
import de.splatgames.parison.world.api.declaration.FlagRef;
import de.splatgames.parison.world.api.declaration.VariableRef;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.function.Predicate;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import tools.jackson.databind.JsonNode;

/**
 * The worlds a person may not read while playing: their flags and variables count as unknown.
 *
 * <p>A condition on such a flag or variable cannot be decided, so the person decides the way, as for any condition
 * that cannot be decided; what the world holds is never told, neither by the way taken nor by the reasons nor by what
 * is true where the play stops. Changes to them are made as usual, since what they change is not shown either.
 *
 * <p>The flags and variables where the play stops are named by their id alone, without their world, so they are told
 * only while every world the play met may be read and at least one was met: a world the person may read, a world of
 * what they set to be true, or a world a condition asks or a change changes.
 *
 * <p>Asks once for each world; instances are not thread-safe and live for one play.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class HiddenWorld {

    /**
     * The term a hidden flag or variable is asked as; no module provides it, so it is unknown.
     */
    static final String TERM = "core.dialog/hidden";

    /**
     * What a condition on something hidden says.
     */
    private static final LocalizedText REASON = LocalizedText.of(
            "Comes from a world you may not open, so it is unknown here",
            Map.of("de", "Kommt aus einer Welt, die du nicht öffnen darfst, und ist hier darum unbekannt",
                    "ja", "開けないワールドのものなので、ここでは分かりません"));

    /**
     * Whether the person may read a document.
     */
    @NotNull
    private final Predicate<DocumentRef> seen;

    /**
     * What was answered for each world.
     */
    @NotNull
    private final Map<DocumentRef, Boolean> asked = new HashMap<>();

    /**
     * The flags the play met, in the order it met them.
     */
    @NotNull
    private final Set<FlagRef> flags = new LinkedHashSet<>();

    /**
     * The variables the play met, in the order it met them.
     */
    @NotNull
    private final Set<VariableRef> variables = new LinkedHashSet<>();

    /**
     * Whether every world is read, whatever was asked.
     */
    private final boolean everything;

    /**
     * Creates the hidden worlds of a person.
     *
     * @param seen tells whether the person may read a document; asked once for each
     * @throws NullPointerException if {@code seen} is {@code null}
     */
    HiddenWorld(@NotNull final Predicate<DocumentRef> seen) {
        this(seen, false);
    }

    /**
     * Creates hidden worlds.
     *
     * @param seen       tells whether the person may read a document
     * @param everything whether the state is told even when no world was met
     */
    private HiddenWorld(@NotNull final Predicate<DocumentRef> seen, final boolean everything) {
        this.seen = Objects.requireNonNull(seen, "seen");
        this.everything = everything;
    }

    /**
     * Returns hidden worlds for a person who may read every world.
     *
     * @return the hidden worlds, none
     */
    @NotNull
    static HiddenWorld none() {
        return new HiddenWorld(document -> true, true);
    }

    /**
     * Tells whether a world is hidden.
     *
     * @param world the world's document
     * @return whether the person may not read it
     */
    boolean hides(@NotNull final DocumentRef world) {
        return !this.asked.computeIfAbsent(world, this.seen::test);
    }

    /**
     * Tells whether the flags and variables where the play stops are hidden.
     *
     * @return whether a world the play met is hidden or no world was met
     */
    boolean hidesState() {
        return !this.everything && (this.asked.isEmpty() || this.asked.containsValue(false));
    }

    /**
     * Tells whether a flag is hidden, and counts it as met.
     *
     * @param flag the flag
     * @return whether its world is hidden
     */
    boolean hides(@NotNull final FlagRef flag) {
        this.flags.add(flag);
        return this.hides(flag.world());
    }

    /**
     * Tells whether a variable is hidden, and counts it as met.
     *
     * @param variable the variable
     * @return whether its world is hidden
     */
    boolean hides(@NotNull final VariableRef variable) {
        this.variables.add(variable);
        return this.hides(variable.world());
    }

    /**
     * Returns the flags the play met that may be told.
     *
     * @return the flags, none while {@link #hidesState()}
     */
    @NotNull
    List<FlagRef> toldFlags() {
        return this.hidesState() ? List.of() : this.flags.stream().filter(flag -> !this.hides(flag.world())).toList();
    }

    /**
     * Returns the variables the play met that may be told.
     *
     * @return the variables, none while {@link #hidesState()}
     */
    @NotNull
    List<VariableRef> toldVariables() {
        return this.hidesState() ? List.of()
                : this.variables.stream().filter(variable -> !this.hides(variable.world())).toList();
    }

    /**
     * Returns a condition in which every term on a hidden flag or variable is one that cannot be decided.
     *
     * @param condition the condition
     * @return the condition to ask; the same one when nothing in it is hidden
     */
    @NotNull
    Condition hide(@NotNull final Condition condition) {
        return switch (condition) {
            case Condition.All(var parts) -> {
                final List<Condition> hidden = parts.stream().map(this::hide).toList();
                yield same(parts, hidden) ? condition : new Condition.All(hidden);
            }
            case Condition.Any(var parts) -> {
                final List<Condition> hidden = parts.stream().map(this::hide).toList();
                yield same(parts, hidden) ? condition : new Condition.Any(hidden);
            }
            case Condition.Not(var part) -> {
                final Condition hidden = this.hide(part);
                yield hidden.equals(part) ? condition : new Condition.Not(hidden);
            }
            case Condition.Term term -> this.hidesTerm(term) ? new Condition.Term(TERM, Subject.HERE, Map.of()) : term;
        };
    }

    /**
     * Returns the explanation of a condition from {@link #hide(Condition)} with the words of a hidden term.
     *
     * @param answer what the world answered
     * @return the explanation to tell
     */
    @NotNull
    Explanation told(@NotNull final Explanation answer) {
        if (answer.term().filter(TERM::equals).isPresent()) {
            return new Explanation(Truth.UNKNOWN, REASON, answer.term(), List.of());
        }
        if (answer.parts().isEmpty()) {
            return answer;
        }
        final List<Explanation> parts = answer.parts().stream().map(this::told).toList();
        return new Explanation(answer.truth(), answer.reason(), answer.term(), parts);
    }

    /**
     * Tells whether a term asks a hidden flag or variable.
     *
     * @param term the term
     * @return whether it does; a term that cannot be read is not
     */
    private boolean hidesTerm(@NotNull final Condition.Term term) {
        if (Terms.FLAG.equals(term.term())) {
            return read(term.params().get(Terms.FLAG_PARAM), FlagRef.CODEC).filter(this::hides).isPresent();
        }
        if (Terms.VARIABLE.equals(term.term())) {
            return read(term.params().get(Terms.VARIABLE_PARAM), VariableRef.CODEC).filter(this::hides).isPresent();
        }
        return false;
    }

    /**
     * Reads a parameter.
     *
     * @param param the parameter, or {@code null} when it is missing
     * @param codec how it is read
     * @param <A>   what it is
     * @return what it is, or empty when it is missing or cannot be read
     */
    @NotNull
    private static <A> Optional<A> read(@Nullable final JsonNode param,
                                        @NotNull final Codec<A> codec) {
        return param == null ? Optional.empty() : codec.parse(JsonNodeOps.INSTANCE, param).result();
    }

    /**
     * Tells whether hiding changed none of the parts.
     *
     * @param parts  the parts
     * @param hidden the parts after hiding
     * @return whether every part is the same
     */
    private static boolean same(@NotNull final List<Condition> parts, @NotNull final List<Condition> hidden) {
        for (int index = 0; index < parts.size(); index++) {
            if (!parts.get(index).equals(hidden.get(index))) {
                return false;
            }
        }
        return true;
    }

    /**
     * Describes the object for debugging.
     *
     * @return the worlds asked so far
     */
    @NotNull
    @Override
    public String toString() {
        return "HiddenWorld" + this.asked;
    }
}
