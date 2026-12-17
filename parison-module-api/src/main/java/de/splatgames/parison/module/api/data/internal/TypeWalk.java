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

package de.splatgames.parison.module.api.data.internal;

import de.splatgames.aether.datafixers.api.codec.Codec;
import de.splatgames.parison.module.api.tool.ToolField;
import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.lang.reflect.ParameterizedType;
import java.lang.reflect.RecordComponent;
import java.lang.reflect.Type;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import tools.jackson.databind.JsonNode;

/**
 * Walks a record class once and returns its {@link Shape}: the one inspection of a record that both its codec and its
 * JSON Schema are built from.
 *
 * <h2>What the walk accepts</h2>
 * Booleans, numbers and strings (primitives, wrappers, {@link String}), enums, {@code List<T>}, {@code Map<String, T>},
 * {@code Optional<T>} as a record component, other records (records that contain themselves included), and any type
 * that declares a {@code public static final Codec CODEC}. Everything else, wildcards, type variables and arrays
 * included, is refused with an {@link IllegalArgumentException} that names the component.
 *
 * <h2>Bounds</h2>
 * A component annotated with {@link ToolField} gets its bounds: {@code min} and {@code max} on a number or on a list or
 * map of numbers, {@code maxLength} on a text or a list or map of texts, {@code maxItems} on a list or a map. A bound
 * on a value it cannot apply to is refused, so a declaration never promises a check that does not happen.
 *
 * <p>A walk is confined to one thread; the shapes it returns are immutable and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ApiStatus.Internal
public final class TypeWalk {

    /**
     * The name of the field that supplies a hand-written codec for a type.
     */
    @NotNull
    public static final String CODEC_FIELD = "CODEC";

    /**
     * The name of the field that supplies the JSON Schema of a type with a hand-written codec.
     */
    @NotNull
    public static final String SCHEMA_FIELD = "SCHEMA";

    /**
     * The lookup that reaches the constructors and accessors.
     */
    @NotNull
    private final MethodHandles.Lookup lookup;

    /**
     * The shape of every record walked or being walked.
     */
    @NotNull
    private final Map<Class<?>, RecordShape> records = new HashMap<>();

    /**
     * Whether {@link ToolField} bounds are read and checked.
     */
    private final boolean withBounds;

    /**
     * Creates a walk with the given lookup.
     *
     * @param lookup     the lookup that reaches the constructors and accessors
     * @param withBounds whether {@link ToolField} bounds are read and checked
     */
    private TypeWalk(@NotNull final MethodHandles.Lookup lookup, final boolean withBounds) {
        this.lookup = lookup;
        this.withBounds = withBounds;
    }

    /**
     * Walks a record class.
     *
     * @param lookup the lookup that reaches the canonical constructor and the accessors of {@code type} and of every
     *               record it contains
     * @param type   the record class
     * @return the record's shape
     * @throws NullPointerException     if an argument is {@code null}
     * @throws IllegalArgumentException if {@code type} is not a record, or it or a record it contains has a component
     *                                  of an unsupported type, a bound that cannot apply, or is not accessible to
     *                                  {@code lookup}; the message names the record and the component
     */
    @NotNull
    public static RecordShape walk(@NotNull final MethodHandles.Lookup lookup, @NotNull final Class<?> type) {
        return walk(lookup, type, true);
    }

    /**
     * Walks a record class, with or without its {@link ToolField} bounds.
     *
     * <p>Stored documents are walked without bounds: their codecs read what earlier versions wrote, whatever a field
     * declares now.
     *
     * @param lookup     the lookup that reaches the canonical constructor and the accessors
     * @param type       the record class
     * @param withBounds whether bounds are read and checked; without, every component has {@link Bounds#NONE}
     * @return the record's shape
     * @throws NullPointerException     if {@code lookup} or {@code type} is {@code null}
     * @throws IllegalArgumentException as {@link #walk(MethodHandles.Lookup, Class)}, a bound only when
     *                                  {@code withBounds}
     */
    @NotNull
    public static RecordShape walk(@NotNull final MethodHandles.Lookup lookup, @NotNull final Class<?> type,
                                   final boolean withBounds) {
        Objects.requireNonNull(lookup, "lookup");
        Objects.requireNonNull(type, "type");
        if (!type.isRecord()) {
            throw new IllegalArgumentException(type.getName() + " is not a record");
        }
        return new TypeWalk(lookup, withBounds).record(type);
    }

    /**
     * Returns the shape of a record class, walking it on first use.
     *
     * @param type the record class
     * @return the shape; its components are still unset while {@code type} itself is being walked
     */
    @NotNull
    private RecordShape record(@NotNull final Class<?> type) {
        final RecordShape known = this.records.get(type);
        if (known != null) {
            return known;
        }
        final RecordShape shape = new RecordShape(type);
        this.records.put(type, shape);
        final RecordComponent[] components = type.getRecordComponents();
        final List<RecordShape.Component> fields = new ArrayList<>(components.length);
        final Class<?>[] parameterTypes = new Class<?>[components.length];
        for (int index = 0; index < components.length; index++) {
            final RecordComponent component = components[index];
            parameterTypes[index] = component.getType();
            fields.add(this.component(type, component));
        }
        final MethodHandle constructor;
        try {
            constructor = this.lookup.findConstructor(type, MethodType.methodType(void.class, parameterTypes));
        } catch (final NoSuchMethodException | IllegalAccessException exception) {
            throw new IllegalArgumentException("Cannot reach the canonical constructor of " + type.getName()
                    + "; make the record public or derive it with a lookup that can access it", exception);
        }
        shape.complete(fields, constructor);
        return shape;
    }

    /**
     * Walks one record component.
     *
     * @param owner     the record that declares the component
     * @param component the component
     * @return the component's shape and bounds
     * @throws IllegalArgumentException if the component type is unsupported, a bound cannot apply, or the accessor is
     *                                  not accessible
     */
    @NotNull
    private RecordShape.Component component(@NotNull final Class<?> owner, @NotNull final RecordComponent component) {
        final MethodHandle accessor;
        try {
            accessor = this.lookup.unreflect(component.getAccessor());
        } catch (final IllegalAccessException exception) {
            throw new IllegalArgumentException("Cannot reach the accessor of component '" + component.getName()
                    + "' of " + owner.getName(), exception);
        }
        final Type type = component.getGenericType();
        final String where = "component '" + component.getName() + "' of " + owner.getName();
        final Class<?> raw = rawClass(type, where);
        final RecordShape.FieldKind kind;
        final Shape shape;
        if (raw == Optional.class) {
            kind = RecordShape.FieldKind.OPTIONAL;
            shape = this.shapeOf(typeArgument(type, 0, where), where);
        } else {
            if (raw == List.class) {
                kind = RecordShape.FieldKind.LIST;
            } else if (raw == Map.class) {
                kind = RecordShape.FieldKind.MAP;
            } else {
                kind = RecordShape.FieldKind.REQUIRED;
            }
            shape = this.shapeOf(type, where);
        }
        final ToolField field = component.getAnnotation(ToolField.class);
        if (field == null || !this.withBounds) {
            return new RecordShape.Component(component.getName(), accessor, kind, shape, Bounds.NONE, null, null);
        }
        return new RecordShape.Component(component.getName(), accessor, kind, shape, bounds(field, shape, where),
                field.value(), field.example().isEmpty() ? null : field.example());
    }

    /**
     * Returns the shape of a type.
     *
     * @param type  the generic type
     * @param where the component, for error messages
     * @return the shape
     * @throws IllegalArgumentException if the type is unsupported
     */
    @NotNull
    private Shape shapeOf(@NotNull final Type type, @NotNull final String where) {
        final Class<?> raw = rawClass(type, where);
        final RecordShape inProgress = this.records.get(raw);
        if (inProgress != null) {
            return inProgress;
        }
        final Shape.Declared declared = this.declared(raw);
        if (declared != null) {
            return declared;
        }
        final Shape.ScalarKind scalar = Shape.ScalarKind.of(raw);
        if (scalar != null) {
            return new Shape.Scalar(scalar);
        }
        if (raw.isEnum()) {
            return new Shape.EnumValues(raw, Arrays.stream(raw.getEnumConstants())
                    .map(constant -> ((Enum<?>) constant).name())
                    .toList());
        }
        if (raw == List.class) {
            return new Shape.ListOf(this.shapeOf(typeArgument(type, 0, where), where));
        }
        if (raw == Map.class) {
            if (typeArgument(type, 0, where) != String.class) {
                throw new IllegalArgumentException("Unsupported map key type in " + where
                        + ": only Map<String, T> is supported");
            }
            return new Shape.MapOf(this.shapeOf(typeArgument(type, 1, where), where));
        }
        if (raw.isRecord()) {
            return this.record(raw);
        }
        throw new IllegalArgumentException("Unsupported type " + type.getTypeName() + " in " + where
                + "; use a supported type or give the type a public static final Codec field named CODEC");
    }

    /**
     * Returns the codec, and the schema if any, a type declares in its {@code CODEC} and {@code SCHEMA} fields.
     *
     * @param type the class to inspect
     * @return the declared shape, or {@code null} if the class declares no codec
     * @throws IllegalArgumentException if a field exists but cannot be read or holds {@code null}
     */
    @Nullable
    private Shape.Declared declared(@NotNull final Class<?> type) {
        final Codec<?> codec = (Codec<?>) this.constant(type, CODEC_FIELD, Codec.class);
        if (codec == null) {
            return null;
        }
        final JsonNode schema = (JsonNode) this.constant(type, SCHEMA_FIELD, JsonNode.class);
        return new Shape.Declared(type, codec, schema == null ? null : schema.deepCopy());
    }

    /**
     * Reads a {@code public static final} constant a type declares itself.
     *
     * @param type     the class to inspect
     * @param name     the field name
     * @param required the type the field must have
     * @return the value, or {@code null} if the class declares no such field
     * @throws IllegalArgumentException if the field exists but cannot be read or holds {@code null}
     */
    @Nullable
    private Object constant(@NotNull final Class<?> type,
                            @NotNull final String name,
                            @NotNull final Class<?> required) {
        final Field field;
        try {
            field = type.getField(name);
        } catch (final NoSuchFieldException exception) {
            return null;
        }
        final int modifiers = field.getModifiers();
        if (field.getDeclaringClass() != type || !Modifier.isStatic(modifiers) || !Modifier.isFinal(modifiers)
                || !required.isAssignableFrom(field.getType())) {
            return null;
        }
        final Object value;
        try {
            value = this.lookup.findStaticGetter(type, name, field.getType()).invoke();
        } catch (final NoSuchFieldException | IllegalAccessException exception) {
            throw new IllegalArgumentException("Cannot read " + type.getName() + "." + name
                    + "; make the type public or derive with a lookup that can access it", exception);
        } catch (final Throwable throwable) {
            if (throwable instanceof final Error error) {
                throw error;
            }
            throw new IllegalArgumentException("Initializing " + type.getName() + " failed", throwable);
        }
        if (value == null) {
            throw new IllegalArgumentException(type.getName() + "." + name + " is null; a record that "
                    + "derives its own codec must not be reached while its " + name + " constant is being initialized");
        }
        return value;
    }

    /**
     * Returns the bounds a field declares, after checking that each applies to the value.
     *
     * @param field the annotation
     * @param shape the shape of the value
     * @param where the component, for error messages
     * @return the bounds
     * @throws IllegalArgumentException if a bound cannot apply to the value, or the bounds contradict each other
     */
    @NotNull
    private static Bounds bounds(@NotNull final ToolField field, @NotNull final Shape shape,
                                 @NotNull final String where) {
        final boolean collection = shape instanceof Shape.ListOf || shape instanceof Shape.MapOf;
        final Shape element = switch (shape) {
            case final Shape.ListOf list -> list.element();
            case final Shape.MapOf map -> map.value();
            default -> shape;
        };
        final boolean numeric = element instanceof final Shape.Scalar scalar && scalar.kind().numeric();
        final boolean text = element instanceof final Shape.Scalar scalar && scalar.kind() == Shape.ScalarKind.STRING;
        final BigDecimal min = field.min() == Long.MIN_VALUE ? null : BigDecimal.valueOf(field.min());
        final BigDecimal max = field.max() == Long.MAX_VALUE ? null : BigDecimal.valueOf(field.max());
        if ((min != null || max != null) && !numeric) {
            throw new IllegalArgumentException("The @ToolField min and max of " + where + " bound numbers; the value "
                    + "is not a number or a list or map of numbers");
        }
        if (min != null && max != null && min.compareTo(max) > 0) {
            throw new IllegalArgumentException("The @ToolField min of " + where + " is above its max");
        }
        if (field.maxLength() < ToolField.UNBOUNDED || field.maxItems() < ToolField.UNBOUNDED) {
            throw new IllegalArgumentException("The @ToolField maxLength and maxItems of " + where + " are 0 or more, "
                    + "or ToolField.UNBOUNDED");
        }
        if (field.maxLength() != ToolField.UNBOUNDED && !text) {
            throw new IllegalArgumentException("The @ToolField maxLength of " + where + " bounds texts; the value is "
                    + "not a String or a list or map of strings");
        }
        if (field.maxItems() != ToolField.UNBOUNDED && !collection) {
            throw new IllegalArgumentException("The @ToolField maxItems of " + where + " bounds lists and maps; the "
                    + "value is neither");
        }
        return new Bounds(min, max, field.maxLength(), field.maxItems());
    }

    /**
     * Returns the class of a component type.
     *
     * @param type  the generic type
     * @param where the component, for error messages
     * @return the class, or the raw class of a parameterized type
     * @throws IllegalArgumentException for wildcards, type variables and arrays
     */
    @NotNull
    @Contract(pure = true)
    private static Class<?> rawClass(@NotNull final Type type, @NotNull final String where) {
        if (type instanceof final Class<?> clazz) {
            if (clazz.isArray()) {
                throw new IllegalArgumentException("Unsupported array type " + clazz.getTypeName() + " in " + where
                        + "; use a List");
            }
            return clazz;
        }
        if (type instanceof final ParameterizedType parameterized
                && parameterized.getRawType() instanceof final Class<?> clazz) {
            return clazz;
        }
        throw new IllegalArgumentException("Unsupported type " + type.getTypeName() + " in " + where
                + "; wildcards, type variables and arrays cannot be derived");
    }

    /**
     * Returns one type argument of a parameterized type.
     *
     * @param type  the parameterized type, such as {@code List<String>}
     * @param index the position of the argument
     * @param where the component, for error messages
     * @return the type argument
     * @throws IllegalArgumentException if {@code type} is a raw type
     */
    @NotNull
    @Contract(pure = true)
    private static Type typeArgument(@NotNull final Type type, final int index, @NotNull final String where) {
        if (type instanceof final ParameterizedType parameterized) {
            return parameterized.getActualTypeArguments()[index];
        }
        throw new IllegalArgumentException("Raw type " + type.getTypeName() + " in " + where
                + "; give its type arguments");
    }
}
