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

package de.splatgames.parison.cutscene.api.step;

import de.splatgames.parison.cutscene.api.scene.Spot;
import de.splatgames.parison.module.api.field.Field;
import de.splatgames.parison.module.api.field.FieldSchema;
import de.splatgames.parison.module.api.field.FieldType;
import java.lang.reflect.ParameterizedType;
import java.lang.reflect.RecordComponent;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeSet;
import java.util.stream.Collectors;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;

/**
 * Compares a record with the form that fills it in.
 *
 * <p>Instances are immutable and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class RecordForm {

    /**
     * What an {@code int} field can fill in.
     */
    @NotNull
    @Unmodifiable
    private static final Set<Class<?>> WHOLE = Set.of(int.class, long.class, short.class, byte.class, Integer.class,
            Long.class, Short.class, Byte.class);

    /**
     * What a {@code float} field can fill in.
     */
    @NotNull
    @Unmodifiable
    private static final Set<Class<?>> REAL = Set.of(double.class, float.class, Double.class, Float.class);

    /**
     * The record.
     */
    @NotNull
    private final Class<?> record;

    /**
     * Its components by the names they are stored under.
     */
    @NotNull
    @Unmodifiable
    private final Map<String, RecordComponent> components;

    /**
     * Creates a comparison.
     *
     * @param record the record
     */
    RecordForm(@NotNull final Class<?> record) {
        this.record = record;
        final Map<String, RecordComponent> named = new LinkedHashMap<>();
        for (final RecordComponent component : record.getRecordComponents()) {
            named.put(StoredNames.of(component.getName()), component);
        }
        this.components = named;
    }

    /**
     * Returns what has to be stored, or the record cannot be read.
     *
     * @return the stored names
     */
    @NotNull
    @Unmodifiable
    Set<String> needed() {
        return this.components.entrySet().stream().filter(entry -> !mayMiss(entry.getValue()))
                .map(Map.Entry::getKey).collect(Collectors.toUnmodifiableSet());
    }

    /**
     * Compares the record with a form.
     *
     * @param schema the form
     * @return the first mistake and what to do, or empty if they fit
     */
    @NotNull
    Optional<String> problem(@NotNull final FieldSchema schema) {
        final List<String> ids = schema.fields().stream().map(Field::id).toList();
        for (final Map.Entry<String, RecordComponent> component : this.components.entrySet()) {
            if (!mayMiss(component.getValue()) && !ids.contains(component.getKey())) {
                return Optional.of(this.named(component.getValue()) + " has no field \"" + component.getKey()
                        + "\" in the form, so nobody can fill it in. Add the field, or make it an Optional.");
            }
        }
        for (final Field field : schema.resolved()) {
            final RecordComponent component = this.components.get(field.id());
            if (component == null) {
                return Optional.of("The field \"" + field.id() + "\" is no component of the record "
                        + this.record.getSimpleName() + ", so what people enter would be lost. "
                        + has(this.components.keySet()));
            }
            final String holds = expected(field.type(), held(component));
            if (!holds.isEmpty()) {
                return Optional.of(this.named(component) + " is a " + held(component).getSimpleName() + ", but its"
                        + " field holds " + field.type().kind() + ". Make it " + holds + ", or change the field.");
            }
            if (!mayMiss(component) && !field.mandatory() && field.defaultValue().isEmpty()) {
                return Optional.of("People can leave the field \"" + field.id() + "\" empty, but "
                        + this.named(component) + " cannot be. Add asMandatory() or withDefault(...) to the field, or"
                        + " make it an Optional.");
            }
        }
        return Optional.empty();
    }

    /**
     * Names what is there, for a message.
     *
     * @param names the names
     * @return the sentence
     */
    @NotNull
    static String has(@NotNull final Collection<String> names) {
        return names.isEmpty() ? "There are none." : "There are: " + String.join(", ", new TreeSet<>(names)) + ".";
    }

    /**
     * Names a component, for a message.
     *
     * @param component the component
     * @return its name and the record
     */
    @NotNull
    private String named(@NotNull final RecordComponent component) {
        return "\"" + component.getName() + "\" of the record " + this.record.getSimpleName();
    }

    /**
     * Tells whether a record can be read without a component.
     *
     * @param component the component
     * @return {@code true} for an {@code Optional}, a list and a map
     */
    private static boolean mayMiss(@NotNull final RecordComponent component) {
        final Class<?> type = component.getType();
        return type == Optional.class || type == List.class || type == Map.class;
    }

    /**
     * Returns what a component holds.
     *
     * @param component the component
     * @return its type, or what is in its {@code Optional}
     */
    @NotNull
    private static Class<?> held(@NotNull final RecordComponent component) {
        if (component.getType() == Optional.class
                && component.getGenericType() instanceof final ParameterizedType optional) {
            return switch (optional.getActualTypeArguments()[0]) {
                case final Class<?> type -> type;
                case final ParameterizedType generic when generic.getRawType() instanceof final Class<?> raw -> raw;
                default -> Object.class;
            };
        }
        return component.getType();
    }

    /**
     * Compares the type of a field with that of a component.
     *
     * @param type the type of the field
     * @param held what the component holds
     * @return what it should hold instead, or an empty text if they fit or nobody knows
     */
    @NotNull
    private static String expected(@NotNull final FieldType type, @NotNull final Class<?> held) {
        if (type.equals(CutsceneFields.SPOT)) {
            return held == Spot.class ? "" : "a Spot";
        }
        if (StoredNames.bringsCodec(held)) {
            return "";
        }
        if (type.equals(CutsceneFields.CAST_MEMBER)) {
            return held == String.class ? "" : "a String";
        }
        return switch (type.kind()) {
            case TEXT, MULTILINE, COLOR -> held == String.class ? "" : "a String";
            case CHOICE -> held == String.class || held.isEnum() ? "" : "a String or an enum";
            case INT -> WHOLE.contains(held) || REAL.contains(held) ? "" : "an int";
            case FLOAT -> REAL.contains(held) ? "" : "a double";
            case BOOL -> held == boolean.class || held == Boolean.class ? "" : "a boolean";
            case FLAGS, LIST -> held == List.class ? "" : "a List";
            case GROUP -> held.isRecord() || held == Map.class ? "" : "a record";
            case FILE, REFERENCE, CUSTOM -> "";
        };
    }
}
