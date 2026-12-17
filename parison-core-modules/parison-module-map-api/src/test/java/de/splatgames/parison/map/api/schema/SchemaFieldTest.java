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

package de.splatgames.parison.map.api.schema;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.Optional;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.function.Executable;

/**
 * Tests of the rules {@link SchemaField.Builder#build()} enforces.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class SchemaFieldTest {

    @Test
    @DisplayName("attributes set for a type they do not apply to are refused, naming the field")
    void refusesAttributesOutOfScope() {
        refused(() -> SchemaField.builder("a", ValueType.TEXT).unit(Unit.PIXELS).build(), "units, ranges");
        refused(() -> SchemaField.builder("a", ValueType.BOOL).range(0, 1).build(), "units, ranges");
        refused(() -> SchemaField.builder("a", ValueType.INT).pattern("x").build(), "patterns");
        refused(() -> SchemaField.builder("a", ValueType.TEXT).values("x").build(), "values, flags");
        refused(() -> SchemaField.builder("a", ValueType.TEXT).storage(EnumStorage.INT).build(), "values, flags");
        refused(() -> SchemaField.builder("a", ValueType.TEXT).members(PropertySchema.EMPTY).build(), "members");
        refused(() -> SchemaField.builder("a", ValueType.TEXT).item(SchemaField.builder("", ValueType.TEXT).build())
                .build(), "item");
        refused(() -> SchemaField.builder("a", ValueType.TEXT).arity(2).build(), "arity");
        refused(() -> SchemaField.builder("a", ValueType.TEXT).reference("x/y").build(), "reference kind");
        refused(() -> SchemaField.builder("a", ValueType.MAP).kinds("x:y").build(), "object kinds");
        refused(() -> SchemaField.builder("a", ValueType.TEXT).propertyType("T").build(), "property type");
        refused(() -> SchemaField.builder("a", ValueType.LIST).item(SchemaField.builder("", ValueType.TEXT).build())
                .codec(ValueCodec.of("x", text -> Optional.empty())).build(), "no codec");
    }

    @Test
    @DisplayName("what a type needs must be there, and numbers, patterns and enum values must be sound")
    void refusesMalformedAttributes() {
        refused(() -> SchemaField.builder("a", ValueType.ENUM).build(), "at least one value");
        refused(() -> SchemaField.builder("a", ValueType.ENUM).values("x", "x").build(), "named twice");
        refused(() -> SchemaField.builder("a", ValueType.ENUM).values("a,b").build(), "no comma");
        refused(() -> SchemaField.builder("a", ValueType.ENUM).values(" ").build(), "not blank");
        refused(() -> SchemaField.builder("a", ValueType.CLASS).build(), "members");
        refused(() -> SchemaField.builder("a", ValueType.LIST).build(), "item");
        refused(() -> SchemaField.builder("a", ValueType.VECTOR).arity(5).build(), "2 to 4");
        refused(() -> SchemaField.builder("a", ValueType.VECTOR).build(), "2 to 4");
        refused(() -> SchemaField.builder("a", ValueType.REFERENCE).build(), "reference kind");
        refused(() -> SchemaField.builder("a", ValueType.INT).range(3, 2).build(), "exceeds");
        refused(() -> SchemaField.builder("a", ValueType.INT).step(0).build(), "greater than 0");
        refused(() -> SchemaField.builder("a", ValueType.FLOAT).max(Double.NaN).build(), "finite");
        refused(() -> SchemaField.builder("a", ValueType.TEXT).maxLength(0).build(), "at least 1");
        refused(() -> SchemaField.builder("a", ValueType.TEXT).pattern("(").build(), "does not compile");
        refused(() -> SchemaField.builder("a\u0007", ValueType.TEXT).build(), "control characters");
        refused(() -> SchemaField.builder("a".repeat(129), ValueType.TEXT).build(), "at most 128");
        refused(() -> SchemaField.builder("a", ValueType.INT).range(0, 5).defaultValue("9").build(),
                "default \"9\"");
        refused(() -> SchemaField.builder("a", ValueType.ENUM).values(java.util.stream.IntStream.range(0, 32)
                .mapToObj(index -> "v" + index).toArray(String[]::new)).flags().storage(EnumStorage.INT).build(),
                "at most 31");
    }

    @Test
    @DisplayName("a field at the limits is accepted")
    void acceptsLimits() {
        assertThat(SchemaField.builder("a".repeat(128), ValueType.TEXT).maxLength(1).build().maxLength())
                .hasValue(1);
        assertThat(SchemaField.builder("a", ValueType.VECTOR).arity(4).build().arity()).isEqualTo(4);
        assertThat(SchemaField.builder("a", ValueType.INT).range(2, 2).defaultValue("2").build().defaultValue())
                .contains("2");
        assertThat(SchemaField.builder("a", ValueType.TEXT).build().toString()).isEqualTo("SchemaField[a text]");
    }

    @Test
    @DisplayName("null arguments are rejected")
    void rejectsNull() {
        assertThatThrownBy(() -> SchemaField.builder(null, ValueType.TEXT)).isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> SchemaField.builder("a", null)).isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> SchemaField.builder("a", ValueType.TEXT).label(null))
                .isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> ValueCodec.of(" ", text -> Optional.empty()))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> ValueCodec.of("x", text -> null).check("a"))
                .isInstanceOf(NullPointerException.class);
    }

    @Test
    @DisplayName("JSON names of types, units and storages read back")
    void jsonNames() {
        for (final ValueType type : ValueType.values()) {
            assertThat(ValueType.ofJsonName(type.jsonName())).contains(type);
        }
        for (final Unit unit : Unit.values()) {
            assertThat(Unit.ofJsonName(unit.jsonName())).contains(unit);
        }
        for (final EnumStorage storage : EnumStorage.values()) {
            assertThat(EnumStorage.ofJsonName(storage.jsonName())).contains(storage);
        }
        assertThat(ValueType.ofJsonName("integer")).isEmpty();
        assertThat(Unit.ofJsonName("meters")).isEmpty();
        assertThat(EnumStorage.ofJsonName("long")).isEmpty();
    }

    /**
     * Asserts that building fails with an {@link IllegalArgumentException} or a {@link NullPointerException} whose
     * message contains a text.
     *
     * @param build the build
     * @param text  the text the message contains
     */
    private static void refused(@NotNull final Executable build, @NotNull final String text) {
        assertThatThrownBy(build::execute).isInstanceOfAny(IllegalArgumentException.class,
                NullPointerException.class).hasMessageContaining(text);
    }
}
