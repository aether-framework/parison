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

import de.splatgames.parison.map.api.form.FileForm;
import de.splatgames.parison.map.api.form.JsonValue;
import de.splatgames.parison.map.api.property.ProjectTypes;
import de.splatgames.parison.map.api.property.Property;
import de.splatgames.parison.map.api.property.PropertyType;
import de.splatgames.parison.map.api.property.TypeMember;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

/**
 * Tests of {@link PropertySchema#of(ProjectTypes, String)}: a project's Tiled classes as schemas.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class ProjectTypeSchemasTest {

    /**
     * The types of a small project: an enum stored as names, flags stored as numbers, a light class, a spot class
     * that uses all of them, and a class that contains itself.
     */
    @NotNull
    private static final ProjectTypes TYPES = new ProjectTypes(List.of(
            enumType(1, "Facing", "string", false, "down", "up"),
            enumType(2, "Seasons", "int", true, "spring", "summer", "fall"),
            classType(3, "Light", member("intensity", "float", null, JsonValue.number("1.5"))),
            classType(4, "Spot",
                    member("name", "string", null, JsonValue.string("camp")),
                    member("count", "int", null, JsonValue.number("2")),
                    member("open", "bool", null, JsonValue.bool(true)),
                    member("tint", "color", null, JsonValue.string("")),
                    member("sprite", "file", null, JsonValue.string("")),
                    member("door", "object", null, JsonValue.number("0")),
                    member("face", "string", "Facing", JsonValue.string("sideways")),
                    member("seasons", "int", "Seasons", JsonValue.number("5")),
                    member("light", "class", "Light", JsonValue.object(List.of())),
                    member("tags", "list", null, JsonValue.array(List.of())),
                    member("other", "unknown-type", null, JsonValue.string("x"))),
            classType(5, "Loop", member("next", "class", "Loop", JsonValue.object(List.of())))),
            List.of(), Optional.empty(), FileForm.JSON);

    @Test
    @DisplayName("a class's members become typed fields with their values as defaults")
    void convertsMembers() {
        final PropertySchema spot = PropertySchema.of(TYPES, "Spot").orElseThrow();

        assertThat(spot.closed()).isFalse();
        assertThat(spot.fields()).extracting(field -> field.name() + ":" + field.type().jsonName()).containsExactly(
                "name:text", "count:int", "open:bool", "tint:color", "sprite:file", "door:object", "face:enum",
                "seasons:enum", "light:class", "tags:list", "other:text");
        assertThat(spot.field("name").orElseThrow().defaultValue()).contains("camp");
        assertThat(spot.field("count").orElseThrow().defaultValue()).contains("2");
        assertThat(spot.field("open").orElseThrow().defaultValue()).contains("true");
        assertThat(spot.field("tint").orElseThrow().defaultValue()).isEmpty();
    }

    @Test
    @DisplayName("enum members take the enum's values, flags and storage, and lose a default it does not name")
    void convertsEnums() {
        final PropertySchema spot = PropertySchema.of(TYPES, "Spot").orElseThrow();

        final SchemaField face = spot.field("face").orElseThrow();
        assertThat(face.values()).containsExactly("down", "up");
        assertThat(face.storage()).isEqualTo(EnumStorage.STRING);
        assertThat(face.propertyType()).contains("Facing");
        assertThat(face.defaultValue()).isEmpty();
        final SchemaField seasons = spot.field("seasons").orElseThrow();
        assertThat(seasons.flags()).isTrue();
        assertThat(seasons.storage()).isEqualTo(EnumStorage.INT);
        assertThat(seasons.defaultValue()).contains("5");
        assertThat(seasons.tiledType()).isEqualTo("int");
    }

    @Test
    @DisplayName("class members nest, and a class that contains itself ends in an empty schema")
    void nestsClasses() {
        final SchemaField light = PropertySchema.of(TYPES, "Spot").orElseThrow().field("light").orElseThrow();

        assertThat(light.propertyType()).contains("Light");
        assertThat(light.members().orElseThrow().field("intensity").orElseThrow().defaultValue()).contains("1.5");
        final PropertySchema loop = PropertySchema.of(TYPES, "Loop").orElseThrow();
        assertThat(loop.field("next").orElseThrow().members().orElseThrow().fields()).isEmpty();
    }

    @Test
    @Timeout(value = 10, threadMode = Timeout.ThreadMode.SEPARATE_THREAD)
    @DisplayName("classes that nest without a cycle but would expand past the field budget answer no schema")
    void boundsExpansion() {
        final List<PropertyType> doubling = new ArrayList<>();
        for (int level = 0; level < 30; level++) {
            doubling.add(classType(level + 1, "C" + level,
                    member("a", "class", "C" + (level + 1), JsonValue.object(List.of())),
                    member("b", "class", "C" + (level + 1), JsonValue.object(List.of()))));
        }
        doubling.add(classType(31, "C30", member("leaf", "int", null, JsonValue.number("1"))));
        final ProjectTypes types = new ProjectTypes(doubling, List.of(), Optional.empty(), FileForm.JSON);

        assertThat(PropertySchema.of(types, "C0")).as("2^31 fields").isEmpty();
        assertThat(PropertySchema.of(types, "C20").orElseThrow().field("a").orElseThrow().members().orElseThrow()
                .field("b")).as("3,070 fields fit").isPresent();
        final List<PropertyType> chain = new ArrayList<>();
        for (int level = 0; level < 100; level++) {
            chain.add(classType(level + 1, "D" + level, member("next", "class", "D" + (level + 1),
                    JsonValue.object(List.of()))));
        }
        assertThat(PropertySchema.of(new ProjectTypes(chain, List.of(), Optional.empty(), FileForm.JSON), "D0"))
                .as("nested deeper than the depth budget").isEmpty();
    }

    @Test
    @DisplayName("an enum or an unknown name is no class, and a schema of a class checks its properties")
    void findsOnlyClasses() {
        assertThat(PropertySchema.of(TYPES, "Facing")).isEmpty();
        assertThat(PropertySchema.of(TYPES, "Nothing")).isEmpty();
        assertThat(PropertySchema.of(TYPES, "Spot").orElseThrow().check(List.of(Property.of("count", "int", "x"))))
                .extracting(SchemaProblem::code).containsExactly("integer");
        assertThatThrownBy(() -> PropertySchema.of(null, "Spot")).isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> PropertySchema.of(TYPES, null)).isInstanceOf(NullPointerException.class);
    }

    /**
     * Makes an enum type.
     *
     * @param id      the type's id
     * @param name    the type's name
     * @param storage {@code string} or {@code int}
     * @param flags   whether it holds flags
     * @param values  the values
     * @return the type
     */
    @NotNull
    private static PropertyType enumType(final int id,
                                         @NotNull final String name,
                                         @NotNull final String storage,
                                         final boolean flags,
                                         @NotNull final String... values) {
        return new PropertyType(id, name, "enum", Optional.empty(), Optional.empty(), List.of(), List.of(),
                Optional.of(storage), List.of(values), Optional.of(flags), List.of(), Optional.empty());
    }

    /**
     * Makes a class type.
     *
     * @param id      the type's id
     * @param name    the type's name
     * @param members the members
     * @return the type
     */
    @NotNull
    private static PropertyType classType(final int id,
                                          @NotNull final String name,
                                          @NotNull final TypeMember... members) {
        return new PropertyType(id, name, "class", Optional.empty(), Optional.empty(), List.of("object"),
                List.of(members), Optional.empty(), List.of(), Optional.empty(), List.of(), Optional.empty());
    }

    /**
     * Makes a member.
     *
     * @param name         the member's name
     * @param type         its Tiled type
     * @param propertyType the custom type it names, or {@code null}
     * @param value        its value
     * @return the member
     */
    @NotNull
    private static TypeMember member(@NotNull final String name,
                                     @NotNull final String type,
                                     @Nullable final String propertyType,
                                     @NotNull final JsonValue value) {
        return new TypeMember(name, type, Optional.ofNullable(propertyType), value, List.of(), Optional.empty());
    }
}
