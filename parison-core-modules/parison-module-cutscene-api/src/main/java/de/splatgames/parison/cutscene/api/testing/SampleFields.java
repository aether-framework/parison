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

package de.splatgames.parison.cutscene.api.testing;

import de.splatgames.parison.cutscene.api.scene.Spot;
import de.splatgames.parison.cutscene.api.step.CutsceneFields;
import de.splatgames.parison.cutscene.api.step.StepKind;
import de.splatgames.parison.module.api.data.JsonNodeOps;
import de.splatgames.parison.module.api.field.Field;
import de.splatgames.parison.module.api.field.FieldType;
import de.splatgames.parison.module.api.payload.ContributedPayload;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.stream.Stream;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.JsonNodeFactory;
import tools.jackson.databind.node.ObjectNode;

/**
 * Changes one field of a step at a time.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class SampleFields {

    /**
     * Makes JSON values.
     */
    @NotNull
    private static final JsonNodeFactory JSON = JsonNodeFactory.instance;

    /**
     * Not instantiable.
     */
    private SampleFields() {
    }

    /**
     * Returns the fields of a form that an export has to write.
     *
     * @param kind the kind of step
     * @return the fields in order, each field of a group for itself
     */
    @NotNull
    @Unmodifiable
    static List<Place> of(@NotNull final StepKind kind) {
        return places(List.of(), kind.fields().resolved()).toList();
    }

    /**
     * Returns the fields below a place.
     *
     * @param above  the ids of the groups around the fields
     * @param fields the fields
     * @return the places
     */
    @NotNull
    private static Stream<Place> places(@NotNull final List<String> above, @NotNull final List<Field> fields) {
        return fields.stream().filter(Field::includedInExport).flatMap(field -> {
            final List<String> path = Stream.concat(above.stream(), Stream.of(field.id())).toList();
            return field.type().kind() == FieldType.Kind.GROUP ? places(path, field.type().fields())
                    : Stream.of(new Place(path, field));
        });
    }

    /**
     * Returns other values for a field, the likely ones first. Some may not fit the form or the record.
     *
     * @param field the field
     * @param value the value, or a missing node
     * @return the other values; none for a type only its module knows
     */
    @NotNull
    private static List<JsonNode> others(@NotNull final Field field, @NotNull final JsonNode value) {
        final FieldType type = field.type();
        return switch (type.kind()) {
            case TEXT, MULTILINE -> {
                final String text = value.isString() ? value.stringValue() : "";
                yield texts(text + "2", "sample", text.substring(0, Math.max(0, text.length() - 1)));
            }
            case INT -> {
                final long number = value.isNumber() ? value.longValue() : (long) field.min().orElse(0);
                yield Stream.of(number + 1, number - 1, 2 * number + 100).<JsonNode>map(SampleFields::whole).toList();
            }
            case FLOAT -> {
                final double number = value.isNumber() ? value.doubleValue() : field.min().orElse(0);
                yield List.of(JSON.numberNode(number + 1), JSON.numberNode(number - 1),
                        JSON.numberNode(number + 0.25), JSON.numberNode(number - 0.25),
                        JSON.numberNode(2 * number + 100));
            }
            case BOOL -> List.of(JSON.booleanNode(true), JSON.booleanNode(false));
            case COLOR -> texts("#a0c4ff", "#203040");
            case CHOICE -> texts(type.options().toArray(String[]::new));
            case FLAGS -> type.options().stream().<JsonNode>map(option -> toggled(value, option)).toList();
            case LIST -> shorterAndLonger(value);
            case FILE -> objects("asset");
            case REFERENCE -> objects("document");
            case CUSTOM -> custom(type);
            case GROUP -> List.of();
        };
    }

    /**
     * Returns a whole number as a record is written: a small one as an {@code int}, which never equals a {@code long}.
     *
     * @param number the number
     * @return its node
     */
    @NotNull
    private static JsonNode whole(final long number) {
        return number == (int) number ? JSON.numberNode((int) number) : JSON.numberNode(number);
    }

    /**
     * Returns text values.
     *
     * @param texts the texts
     * @return the values
     */
    @NotNull
    private static List<JsonNode> texts(@NotNull final String... texts) {
        return Stream.of(texts).<JsonNode>map(JSON::stringNode).toList();
    }

    /**
     * Returns values that name something by its id.
     *
     * @param name the name of the id
     * @return the values
     */
    @NotNull
    private static List<JsonNode> objects(@NotNull final String name) {
        return Stream.of("6", "7").<JsonNode>map(last -> JSON.objectNode()
                .put(name, "01890000-0000-7000-8000-00000000000" + last)).toList();
    }

    /**
     * Returns a list of options with one more or one less.
     *
     * @param value  the list, or a missing node
     * @param option the option
     * @return the other list
     */
    @NotNull
    private static ArrayNode toggled(@NotNull final JsonNode value, @NotNull final String option) {
        final ArrayNode chosen = JSON.arrayNode();
        boolean there = false;
        for (final JsonNode entry : value) {
            if (entry.equals(JSON.stringNode(option))) {
                there = true;
            } else {
                chosen.add(entry);
            }
        }
        return there ? chosen : chosen.add(option);
    }

    /**
     * Returns a list without its last entry, and with its first one twice.
     *
     * @param value the list, or a missing node
     * @return the other lists; none for an empty list
     */
    @NotNull
    private static List<JsonNode> shorterAndLonger(@NotNull final JsonNode value) {
        if (value.isEmpty()) {
            return List.of();
        }
        final ArrayNode shorter = JSON.arrayNode();
        final ArrayNode longer = JSON.arrayNode();
        for (int entry = 0; entry < value.size(); entry++) {
            longer.add(value.get(entry));
            if (entry < value.size() - 1) {
                shorter.add(value.get(entry));
            }
        }
        return List.of(shorter, longer.add(value.get(0)));
    }

    /**
     * Returns values of the types Parison brings for scenes.
     *
     * @param type the type
     * @return the values; none for a type of another module
     */
    @NotNull
    private static List<JsonNode> custom(@NotNull final FieldType type) {
        if (type.equals(CutsceneFields.CAST_MEMBER)) {
            return texts("mira", "tom", "player");
        }
        if (type.equals(CutsceneFields.SPOT)) {
            return Stream.of(Spot.cell(SampleScene.MAP, 4, 5), Spot.cell(SampleScene.MAP, 6, 2))
                    .map(spot -> Spot.CODEC.encodeStart(JsonNodeOps.INSTANCE, spot)
                            .getOrThrow(IllegalStateException::new)).toList();
        }
        return List.of();
    }

    /**
     * A field of a form, or of a group in it.
     *
     * @param path  the ids of the groups around the field and its own
     * @param field the field
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record Place(@NotNull @Unmodifiable List<String> path, @NotNull Field field) {

        /**
         * Returns the value of a step here.
         *
         * @param step the step
         * @return the value, or a missing node
         */
        @NotNull
        JsonNode in(@NotNull final ContributedPayload step) {
            JsonNode value = step.data();
            for (final String name : this.path) {
                value = value.path(name);
            }
            return value;
        }

        /**
         * Returns steps that differ from one only here.
         *
         * @param step the step
         * @return the steps; some may not be readable
         */
        @NotNull
        @Unmodifiable
        List<ContributedPayload> changed(@NotNull final ContributedPayload step) {
            final JsonNode value = this.in(step);
            final List<ContributedPayload> steps = new ArrayList<>();
            for (final JsonNode other : others(this.field, value)) {
                if (!other.equals(value)) {
                    this.with(step.data(), other).ifPresent(data -> steps.add(
                            new ContributedPayload(step.type(), step.version(), data)));
                }
            }
            return List.copyOf(steps);
        }

        /**
         * Returns data with another value here.
         *
         * @param data  the data
         * @param other the value
         * @return a copy, or empty if a group around the field is no object
         */
        @NotNull
        private Optional<JsonNode> with(@NotNull final JsonNode data, @NotNull final JsonNode other) {
            final JsonNode copy = data.deepCopy();
            JsonNode group = copy;
            for (final String name : this.path.subList(0, this.path.size() - 1)) {
                group = group.path(name);
            }
            if (!(group instanceof final ObjectNode object)) {
                return Optional.empty();
            }
            object.set(this.path.getLast(), other);
            return Optional.of(copy);
        }

        /**
         * Returns the name, for messages.
         *
         * @return the ids with dots between them
         */
        @NotNull
        @Override
        public String toString() {
            return String.join(".", this.path);
        }
    }
}
