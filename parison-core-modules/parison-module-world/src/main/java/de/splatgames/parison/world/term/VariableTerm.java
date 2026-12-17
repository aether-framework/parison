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

import de.splatgames.parison.module.api.field.Field;
import de.splatgames.parison.module.api.field.FieldSchema;
import de.splatgames.parison.module.api.field.FieldType;
import de.splatgames.parison.world.api.condition.Comparison;
import de.splatgames.parison.world.api.condition.Terms;
import de.splatgames.parison.world.api.condition.Verdict;
import de.splatgames.parison.world.api.declaration.VariableDeclaration;
import de.splatgames.parison.world.api.declaration.VariableRef;
import de.splatgames.parison.world.api.declaration.VariableType;
import de.splatgames.parison.world.api.declaration.VariableValue;
import de.splatgames.parison.world.api.extension.TermContext;
import de.splatgames.parison.world.api.settings.WorldSettings;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;
import tools.jackson.databind.JsonNode;

/**
 * The term {@code core.world/variable}: a declared variable compares to a value, in the situation or, if the
 * situation does not name it, by its start value.
 *
 * <p>The value has the variable's type; a text compares only by equality.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class VariableTerm extends BuiltInTerm {

    /**
     * Creates the term.
     */
    VariableTerm() {
        super("variable", Texts.of("Variable compares", "Variable vergleicht", "変数の比較"), FieldSchema.of(
                Field.of(Terms.VARIABLE_PARAM, Texts.of("Variable", "Variable", "変数"),
                        FieldType.custom("core.world/variable")).asMandatory(),
                Field.of(Terms.COMPARISON_PARAM, Texts.of("Comparison", "Vergleich", "比較"),
                        FieldType.choice(Arrays.stream(Comparison.values()).map(Comparison::wire)
                                .toArray(String[]::new))).asMandatory(),
                Field.of(Terms.VALUE_PARAM, Texts.of("Value", "Wert", "値"),
                        FieldType.custom("core.world/variable-value")).asMandatory()));
    }

    /**
     * Compares two values of the same type.
     *
     * @param left  the variable's value
     * @param right the value of the term
     * @return the order: negative, zero or positive; for texts zero if equal and one otherwise
     */
    static int order(@NotNull final VariableValue left, @NotNull final VariableValue right) {
        return switch (left) {
            case VariableValue.IntegerValue integer ->
                    Long.compare(integer.value(), ((VariableValue.IntegerValue) right).value());
            case VariableValue.DecimalValue decimal ->
                    Double.compare(decimal.value(), ((VariableValue.DecimalValue) right).value());
            case VariableValue.TextValue text -> text.value().equals(((VariableValue.TextValue) right).value()) ? 0 : 1;
        };
    }

    /**
     * Finds the faults: no variable named or one not declared, no comparison, a value of another type, an order on
     * a text.
     *
     * @param params   the parameters
     * @param settings the world settings
     * @return the faults
     */
    @NotNull
    @Unmodifiable
    @Override
    public List<String> problems(@NotNull final Map<String, JsonNode> params, @NotNull final WorldSettings settings) {
        final Optional<VariableRef> ref = TermParams.decode(VariableRef.CODEC, params, Terms.VARIABLE_PARAM);
        if (ref.isEmpty()) {
            return List.of("The term names no variable");
        }
        final Optional<VariableDeclaration> variable = settings.variable(ref.get().variable());
        if (variable.isEmpty()) {
            return List.of("The variable " + ref.get().variable() + " is not declared");
        }
        final Optional<Comparison> comparison = TermParams.text(params, Terms.COMPARISON_PARAM)
                .flatMap(Comparison::fromWire);
        if (comparison.isEmpty()) {
            return List.of("The term names no comparison");
        }
        final Optional<VariableValue> value = TermParams.decode(VariableValue.CODEC, params, Terms.VALUE_PARAM);
        if (value.isEmpty() || value.get().type() != variable.get().type()) {
            return List.of("The variable " + variable.get().key() + " compares to a "
                    + variable.get().type().name().toLowerCase(Locale.ROOT) + " value");
        }
        if (comparison.get().ordered() && variable.get().type() == VariableType.TEXT) {
            return List.of("The text variable " + variable.get().key() + " compares only by equality");
        }
        return List.of();
    }

    /**
     * Decides the comparison.
     *
     * @param context the situation, the settings and the parameters
     * @return the verdict
     */
    @NotNull
    @Override
    Verdict decide(@NotNull final TermContext context) {
        final String id = TermParams.decode(VariableRef.CODEC, context.params(), Terms.VARIABLE_PARAM).orElseThrow()
                .variable();
        final VariableDeclaration variable = context.settings().variable(id).orElseThrow();
        final Comparison comparison = TermParams.text(context.params(), Terms.COMPARISON_PARAM)
                .flatMap(Comparison::fromWire).orElseThrow();
        final VariableValue value = TermParams.decode(VariableValue.CODEC, context.params(), Terms.VALUE_PARAM)
                .orElseThrow();
        final Optional<VariableValue> known = context.variable(id);
        if (known.isEmpty()) {
            return Verdict.unknown(Texts.of("What " + variable.key() + " is now is not known",
                    "Welchen Wert " + variable.key() + " jetzt hat, ist nicht bekannt",
                    variable.key() + " の今の値はわかりません"));
        }
        final VariableValue now = known.get();
        final String sentence = variable.key() + " = " + show(now) + ", " + comparison.wire() + " " + show(value);
        return Verdict.of(comparison.test(order(now, value)),
                Texts.of(sentence + ": holds", sentence + ": trifft zu", sentence + ": 成立"),
                Texts.of(sentence + ": does not hold", sentence + ": trifft nicht zu", sentence + ": 不成立"));
    }

    /**
     * Writes a value for a sentence.
     *
     * @param value the value
     * @return the number, or the text in quotes
     */
    @NotNull
    private static String show(@NotNull final VariableValue value) {
        return switch (value) {
            case VariableValue.IntegerValue integer -> Long.toString(integer.value());
            case VariableValue.DecimalValue decimal -> Double.toString(decimal.value());
            case VariableValue.TextValue text -> "\"" + text.value() + "\"";
        };
    }
}
