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

import de.splatgames.parison.module.api.version.SemanticVersion;
import java.util.Objects;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;

/**
 * The declaration of an export view on a document type, as
 * {@link de.splatgames.parison.module.api.document.DocumentDefinition#exportViews()} lists it.
 *
 * <p>The version says which minor of the view the module offers. Within the reference's major the view only grows, so
 * a contributed format written for an earlier minor of the same major runs on this one; one written for a later minor
 * is refused, with the versions named.
 *
 * <p>Instances are immutable and thread-safe as far as the mapper is.
 *
 * @param <T>     the Java type of the document content
 * @param <V>     the view record
 * @param ref     the view
 * @param version the version the module offers the view in; its major is the reference's, and it is no pre-release
 * @param mapper  maps a document to the view
 * @author Erik Pförtner
 * @since 0.1.0
 */
public record ExportViewDefinition<T, V extends Record>(@NotNull ExportViewRef<T, V> ref,
                                                        @NotNull SemanticVersion version,
                                                        @NotNull ExportViewMapper<? super T, ? extends V> mapper) {

    /**
     * Validates the components.
     *
     * @throws NullPointerException     if a component is {@code null}
     * @throws IllegalArgumentException if the version is outside the reference's major or a pre-release
     */
    @SuppressWarnings("RequireJavadocComplete")
    public ExportViewDefinition {
        Objects.requireNonNull(ref, "ref");
        Objects.requireNonNull(version, "version");
        Objects.requireNonNull(mapper, "mapper");
        if (version.major() != ref.major()) {
            throw new IllegalArgumentException("The export view " + ref.id() + " is declared in version " + version
                    + "; its version starts with its major, " + ref.major());
        }
        if (version.isPreRelease()) {
            throw new IllegalArgumentException("The export view " + ref.id() + " is declared in the pre-release "
                    + version + "; a view's version is a release, such as 1.2");
        }
    }

    /**
     * Returns the declaration of a view in a version written as text, as a module's code writes it.
     *
     * <p>The patch may be left out: {@code "1.2"} is version 1.2.0. A test that hands a mapper to code under test uses
     * this to build the declaration the server would.
     *
     * @param <T>     the Java type of the document content
     * @param <V>     the view record
     * @param ref     the view
     * @param version the version, {@code MAJOR.MINOR} or {@code MAJOR.MINOR.PATCH}, in the reference's major
     * @param mapper  maps a document to the view
     * @return the declaration
     * @throws NullPointerException     if an argument is {@code null}
     * @throws IllegalArgumentException if the version is no version, outside the reference's major or a pre-release
     */
    @NotNull
    @Contract("_, _, _ -> new")
    public static <T, V extends Record> ExportViewDefinition<T, V> of(
            @NotNull final ExportViewRef<T, V> ref,
            @NotNull final String version,
            @NotNull final ExportViewMapper<? super T, ? extends V> mapper) {
        Objects.requireNonNull(version, "version");
        final long dots = version.chars().filter(character -> character == '.').count();
        if (dots == 0) {
            throw new IllegalArgumentException("\"" + version + "\" is not a view version; write MAJOR.MINOR, for "
                    + "example 1.0");
        }
        return new ExportViewDefinition<>(ref, SemanticVersion.parse(dots == 1 ? version + ".0" : version), mapper);
    }
}
