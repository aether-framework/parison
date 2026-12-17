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

import de.splatgames.parison.module.api.document.DocumentType;
import java.util.Objects;
import java.util.regex.Pattern;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * Names an export view of a document type: a record the type's module maps its documents to, so that other modules
 * can write files from it without knowing how the documents are stored.
 *
 * <p>A view is the stable contract between a module and the formats others contribute: the module keeps its stored
 * data free to change and declares the mapping with
 * {@link de.splatgames.parison.module.api.document.DocumentSpec#exportView(ExportViewRef, String, ExportViewMapper)};
 * another module writes a file format for the view with
 * {@link de.splatgames.parison.module.api.extension.IntegrationSpec#contributeViewFormat(ExportViewRef, String,
 * ViewFormat)}. The module publishes the reference as a constant of its API, like its document types.
 *
 * <h2>Versions</h2>
 * A view is versioned like a service: the reference carries the major version, the declaration the full version, and
 * a contributed format names the range of versions it was written for, such as {@code ^1}. Within a major the view only
 * grows: a later minor may add components, enum constants and permitted subtypes, never remove or change one, so a
 * format written against 1.0 runs unchanged on every 1.x. {@link ExportViewShape} writes down the shape of each minor
 * so a test of the module can prove that. A change that breaks it is a new major, with a new reference.
 *
 * <h2>Rules</h2>
 * <ul>
 *   <li>The name is 1 to {@value #MAX_NAME_LENGTH} characters, a lower-case letter followed by lower-case letters,
 *       digits and underscores, unique among the type's views, and stays the same across releases.</li>
 *   <li>The view is a public record; a change to it that breaks contributed formats needs a new major.</li>
 *   <li>The major is 1 or more.</li>
 * </ul>
 *
 * <p>Instances are immutable and thread-safe. Two references are equal when their type, name, major and view class
 * are.
 *
 * @param <T> the Java type of the document content
 * @param <V> the view record
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class ExportViewRef<T, V extends Record> {

    /**
     * The most characters of a view name.
     */
    public static final int MAX_NAME_LENGTH = 48;

    /**
     * The form of a view name.
     */
    @NotNull
    private static final Pattern NAME = Pattern.compile("[a-z][a-z0-9_]*");

    /**
     * The document type the view is of.
     */
    @NotNull
    private final DocumentType<T> type;

    /**
     * The view's name within the type.
     */
    @NotNull
    private final String name;

    /**
     * The view record.
     */
    @NotNull
    private final Class<V> view;

    /**
     * The view's major version.
     */
    private final int major;

    /**
     * Creates a reference from checked parts.
     *
     * @param type  the document type
     * @param name  the name
     * @param major the major version
     * @param view  the view record
     */
    private ExportViewRef(@NotNull final DocumentType<T> type,
                          @NotNull final String name,
                          final int major,
                          @NotNull final Class<V> view) {
        this.type = type;
        this.name = name;
        this.major = major;
        this.view = view;
    }

    /**
     * Returns a reference to major version 1 of a view of a document type.
     *
     * @param <T>  the Java type of the document content
     * @param <V>  the view record
     * @param type the document type
     * @param name the view's name within the type, for example {@code export}
     * @param view the view record
     * @return the reference
     * @throws NullPointerException     if an argument is {@code null}
     * @throws IllegalArgumentException if the name breaks the rules or the view is not a record
     */
    @NotNull
    @Contract("_, _, _ -> new")
    public static <T, V extends Record> ExportViewRef<T, V> of(@NotNull final DocumentType<T> type,
                                                              @NotNull final String name,
                                                              @NotNull final Class<V> view) {
        return of(type, name, 1, view);
    }

    /**
     * Returns a reference to one major version of a view of a document type.
     *
     * <p>A module that has to break its view publishes a new reference with the next major and usually a new record;
     * formats written for the old major keep naming the old reference and are refused once the module no longer
     * declares it.
     *
     * @param <T>   the Java type of the document content
     * @param <V>   the view record
     * @param type  the document type
     * @param name  the view's name within the type, for example {@code export}
     * @param major the major version, 1 or more
     * @param view  the view record
     * @return the reference
     * @throws NullPointerException     if an argument is {@code null}
     * @throws IllegalArgumentException if the name breaks the rules, the major is below 1 or the view is not a record
     */
    @NotNull
    @Contract("_, _, _, _ -> new")
    public static <T, V extends Record> ExportViewRef<T, V> of(@NotNull final DocumentType<T> type,
                                                              @NotNull final String name,
                                                              final int major,
                                                              @NotNull final Class<V> view) {
        Objects.requireNonNull(type, "type");
        Objects.requireNonNull(name, "name");
        Objects.requireNonNull(view, "view");
        if (name.length() > MAX_NAME_LENGTH || !NAME.matcher(name).matches()) {
            throw new IllegalArgumentException("Invalid export view name \"" + name + "\": use 1 to "
                    + MAX_NAME_LENGTH + " characters, a lower-case letter, then lower-case letters, digits and "
                    + "underscores");
        }
        if (major < 1) {
            throw new IllegalArgumentException("The export view " + name + " of " + type.id() + " has the major "
                    + major + "; a view's major is 1 or more");
        }
        if (!view.isRecord()) {
            throw new IllegalArgumentException("The export view " + name + " of " + type.id() + " is "
                    + view.getName() + ", which is not a record");
        }
        return new ExportViewRef<>(type, name, major, view);
    }

    /**
     * Returns the document type the view is of.
     *
     * @return the document type
     */
    @NotNull
    public DocumentType<T> type() {
        return this.type;
    }

    /**
     * Returns the view's name within the type.
     *
     * @return the name
     */
    @NotNull
    public String name() {
        return this.name;
    }

    /**
     * Returns the view's major version: every declaration of the view has a version in this major.
     *
     * @return the major, 1 or more
     */
    public int major() {
        return this.major;
    }

    /**
     * Returns the view record.
     *
     * @return the record class
     */
    @NotNull
    public Class<V> view() {
        return this.view;
    }

    /**
     * Returns the view's id, {@code <document type id>/<name>}, unique on a server; the same for every major.
     *
     * @return the id
     */
    @NotNull
    public String id() {
        return this.type.id() + "/" + this.name;
    }

    /**
     * Compares by type, name, major and view class.
     *
     * @param other the other object
     * @return whether both name the same view
     */
    @Override
    public boolean equals(@Nullable final Object other) {
        return other instanceof final ExportViewRef<?, ?> ref && this.type.equals(ref.type)
                && this.name.equals(ref.name) && this.major == ref.major && this.view.equals(ref.view);
    }

    /**
     * Returns a hash of type, name, major and view class.
     *
     * @return the hash
     */
    @Override
    public int hashCode() {
        return Objects.hash(this.type, this.name, this.major, this.view);
    }

    /**
     * Returns the view's id and major, {@code <id>@<major>}.
     *
     * @return the id
     */
    @NotNull
    @Override
    public String toString() {
        return this.id() + "@" + this.major;
    }
}
