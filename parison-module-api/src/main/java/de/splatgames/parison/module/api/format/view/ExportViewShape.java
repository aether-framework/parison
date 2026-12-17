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

package de.splatgames.parison.module.api.format.view;

import java.lang.reflect.GenericArrayType;
import java.lang.reflect.ParameterizedType;
import java.lang.reflect.RecordComponent;
import java.lang.reflect.Type;
import java.lang.reflect.WildcardType;
import java.util.ArrayDeque;
import java.util.Collections;
import java.util.Deque;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.SortedSet;
import java.util.TreeSet;
import java.util.regex.Pattern;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/**
 * The shape of an export view written down as text: every component of every record the view reaches, every enum
 * constant and every permitted subtype, so that a module can keep the shape of each minor of its view and prove in a
 * test that a later minor only grew.
 *
 * <p>A view's contract is that a format written against version 1.0 runs unchanged on every later 1.x. The compiler
 * cannot see that across releases; a golden file per minor can. The module writes the shape of a minor once, when it
 * releases the minor, keeps the file in its test resources and never edits it again; every build compares the view as
 * it is now with each kept file:
 *
 * <pre>{@code
 * @Test
 * void faceViewOnlyGrows() throws IOException {
 *     final ExportViewShape now = ExportViewShape.of(Face.class);
 *     for (final String minor : List.of("face-1.0.txt", "face-1.1.txt")) {
 *         final ExportViewShape kept = ExportViewShape.parse(Files.readString(Path.of("src/test/resources/views",
 *                 minor)));
 *         assertThat(now.lostSince(kept)).as(minor).isEmpty();
 *     }
 * }
 * }</pre>
 *
 * <h2>Lines</h2>
 * One line per fact, sorted, each in one of four forms; {@code #} starts a comment line and blank lines are ignored:
 * <ul>
 *   <li>{@code view <class>}: the view record.</li>
 *   <li>{@code record <class> <component>: <type>}: a component of a reachable record, with its full generic type as
 *       {@link Type#getTypeName()} writes it, for example {@code java.util.List<com.acme.Item>}.</li>
 *   <li>{@code enum <class> <constant>}: a constant of a reachable enum.</li>
 *   <li>{@code sealed <class> <permitted class>}: a permitted subtype of a reachable sealed type.</li>
 * </ul>
 * Class names are binary names, with {@code $} for nested types. Records, enums and sealed types are reachable from the
 * view through component types, their type arguments and permitted subtypes; types of the {@code java} and
 * {@code javax} packages are named but not looked into.
 *
 * <h2>What growing means</h2>
 * A later shape lost nothing if it holds every line of the earlier one. Adding a component, a constant or a permitted
 * subtype adds lines; removing, renaming or retyping a component, removing a constant or renaming a type removes one,
 * which {@link #lostSince(ExportViewShape)} names. Because constants and subtypes may be added, a format that switches
 * over a view's enum or sealed type keeps a default branch.
 *
 * <p>Instances are immutable and thread-safe. Two shapes are equal when their lines are.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class ExportViewShape {

    /**
     * The form of one shape line.
     */
    @NotNull
    private static final Pattern LINE = Pattern.compile("view \\S+|record \\S+ [\\p{L}_$][\\p{L}\\p{N}_$]*: \\S.*"
            + "|enum \\S+ \\S+|sealed \\S+ \\S+");

    /**
     * The lines, sorted.
     */
    @NotNull
    @Unmodifiable
    private final SortedSet<String> lines;

    /**
     * Creates a shape from checked lines.
     *
     * @param lines the lines
     */
    private ExportViewShape(@NotNull final SortedSet<String> lines) {
        this.lines = Collections.unmodifiableSortedSet(lines);
    }

    /**
     * Describes a view record as it is now.
     *
     * @param view the view record
     * @return its shape
     * @throws NullPointerException     if {@code view} is {@code null}
     * @throws IllegalArgumentException if {@code view} is not a record
     */
    @NotNull
    @Contract("_ -> new")
    public static ExportViewShape of(@NotNull final Class<? extends Record> view) {
        Objects.requireNonNull(view, "view");
        if (!view.isRecord()) {
            throw new IllegalArgumentException(view.getName() + " is not a record; an export view is a record");
        }
        final SortedSet<String> lines = new TreeSet<>();
        lines.add("view " + view.getName());
        final Set<Class<?>> seen = new HashSet<>();
        final Deque<Class<?>> open = new ArrayDeque<>();
        open.add(view);
        while (!open.isEmpty()) {
            final Class<?> type = open.removeFirst();
            if (!seen.add(type)) {
                continue;
            }
            if (type.isRecord()) {
                for (final RecordComponent component : type.getRecordComponents()) {
                    final Type generic = component.getGenericType();
                    lines.add("record " + type.getName() + " " + component.getName() + ": " + generic.getTypeName());
                    reach(generic, open);
                }
            } else if (type.isEnum()) {
                for (final Object constant : type.getEnumConstants()) {
                    lines.add("enum " + type.getName() + " " + ((Enum<?>) constant).name());
                }
            }
            final Class<?>[] permitted = type.getPermittedSubclasses();
            if (permitted != null && !type.isEnum()) {
                for (final Class<?> subtype : permitted) {
                    lines.add("sealed " + type.getName() + " " + subtype.getName());
                    reach(subtype, open);
                }
            }
        }
        return new ExportViewShape(lines);
    }

    /**
     * Reads a shape written by {@link #text()}, such as a kept golden file.
     *
     * @param text the text
     * @return the shape
     * @throws NullPointerException     if {@code text} is {@code null}
     * @throws IllegalArgumentException if a line is no shape line, naming it, or the text names no view
     */
    @NotNull
    @Contract("_ -> new")
    public static ExportViewShape parse(@NotNull final String text) {
        Objects.requireNonNull(text, "text");
        final SortedSet<String> lines = new TreeSet<>();
        final List<String> raw = text.lines().toList();
        for (int index = 0; index < raw.size(); index++) {
            final String line = raw.get(index).strip();
            if (line.isEmpty() || line.startsWith("#")) {
                continue;
            }
            if (!LINE.matcher(line).matches()) {
                throw new IllegalArgumentException("The export view shape has on line " + (index + 1) + " \"" + line
                        + "\", which is none of view, record, enum or sealed");
            }
            lines.add(line);
        }
        if (lines.stream().noneMatch(line -> line.startsWith("view "))) {
            throw new IllegalArgumentException("The export view shape names no view; its text needs a line "
                    + "\"view <class>\"");
        }
        return new ExportViewShape(lines);
    }

    /**
     * Returns the lines, sorted and without duplicates.
     *
     * @return the lines
     */
    @NotNull
    @Unmodifiable
    public List<String> lines() {
        return List.copyOf(this.lines);
    }

    /**
     * Returns the text to keep as a golden file: the lines, each ended by a line feed.
     *
     * @return the text
     */
    @NotNull
    public String text() {
        final StringBuilder text = new StringBuilder();
        this.lines.forEach(line -> text.append(line).append('\n'));
        return text.toString();
    }

    /**
     * Returns what this shape lost against an earlier one: every line of the earlier shape this one lacks.
     *
     * <p>Empty means this shape only grew, so a format written against the earlier one runs on this one.
     *
     * @param earlier the shape of an earlier minor
     * @return the lost lines, sorted; empty if nothing was lost
     * @throws NullPointerException if {@code earlier} is {@code null}
     */
    @NotNull
    @Unmodifiable
    public List<String> lostSince(@NotNull final ExportViewShape earlier) {
        Objects.requireNonNull(earlier, "earlier");
        return earlier.lines.stream().filter(line -> !this.lines.contains(line)).toList();
    }

    /**
     * Compares by lines.
     *
     * @param other the other object
     * @return whether both have the same lines
     */
    @Override
    public boolean equals(@Nullable final Object other) {
        return other instanceof final ExportViewShape shape && this.lines.equals(shape.lines);
    }

    /**
     * Returns a hash of the lines.
     *
     * @return the hash
     */
    @Override
    public int hashCode() {
        return this.lines.hashCode();
    }

    /**
     * Returns the text of the shape.
     *
     * @return the text
     */
    @NotNull
    @Override
    public String toString() {
        return this.text();
    }

    /**
     * Queues every record, enum and sealed type a type names, outside the JDK.
     *
     * @param type the type, possibly generic
     * @param open the queue of types still to describe
     */
    private static void reach(@NotNull final Type type, @NotNull final Deque<Class<?>> open) {
        switch (type) {
            case final Class<?> plain when plain.isArray() -> reach(plain.getComponentType(), open);
            case final Class<?> plain -> {
                final String name = plain.getName();
                if (!plain.isPrimitive() && !name.startsWith("java.") && !name.startsWith("javax.")
                        && (plain.isRecord() || plain.isEnum() || plain.isSealed())) {
                    open.add(plain);
                }
            }
            case final ParameterizedType parameterized -> {
                reach(parameterized.getRawType(), open);
                for (final Type argument : parameterized.getActualTypeArguments()) {
                    reach(argument, open);
                }
            }
            case final GenericArrayType array -> reach(array.getGenericComponentType(), open);
            case final WildcardType wildcard -> {
                for (final Type bound : wildcard.getUpperBounds()) {
                    reach(bound, open);
                }
                for (final Type bound : wildcard.getLowerBounds()) {
                    reach(bound, open);
                }
            }
            default -> {
            }
        }
    }
}
