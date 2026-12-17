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
package de.splatgames.parison.module.api.resource;

import de.splatgames.parison.module.api.ModuleId;
import java.net.URI;
import java.net.URISyntaxException;
import java.util.Objects;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;

/**
 * The address of a resource an agent's client can read from Parison.
 *
 * <p>Every resource lives in a project. Parison serves two forms:
 * <ul>
 *   <li>{@code parison://projects/<project>/documents/<document>}: a document as JSON, for every document the caller
 *       may read, whatever its module;</li>
 *   <li>{@code parison://projects/<project>/modules/<module>/<path>}: a resource a module offers, the path matching
 *       one of its {@linkplain ResourceRef templates}.</li>
 * </ul>
 * Reading any of them checks the caller's rights as a tool's read does.
 *
 * <p>Instances are immutable and thread-safe.
 *
 * @param value the address, an absolute URI with the scheme {@code parison}
 * @author Erik Pförtner
 * @since 0.1.0
 */
public record ResourceUri(@NotNull String value) {

    /**
     * The scheme of every resource address.
     */
    @NotNull
    public static final String SCHEME = "parison";

    /**
     * The start of every resource address.
     */
    @NotNull
    private static final Pattern FORM = Pattern.compile("parison://projects/([^/?#]+)/(documents|modules)/([^?#]+)");

    /**
     * Validates the address.
     *
     * @throws NullPointerException     if {@code value} is {@code null}
     * @throws IllegalArgumentException if the text is not a URI of one of the two forms
     */
    @SuppressWarnings("RequireJavadocComplete")
    public ResourceUri {
        Objects.requireNonNull(value, "value");
        if (!FORM.matcher(value).matches()) {
            throw new IllegalArgumentException("\"" + value + "\" is not a Parison resource address; it reads "
                    + "parison://projects/<project>/documents/<document> or "
                    + "parison://projects/<project>/modules/<module>/<path>");
        }
        try {
            new URI(value);
        } catch (final URISyntaxException exception) {
            throw new IllegalArgumentException("\"" + value + "\" is not a valid URI: " + exception.getMessage(),
                    exception);
        }
    }

    /**
     * Returns the address of a document.
     *
     * @param project  the project's id
     * @param document the document's id
     * @return the address
     * @throws NullPointerException     if an argument is {@code null}
     * @throws IllegalArgumentException if an id contains a character a URI path segment cannot hold
     */
    @NotNull
    @Contract("_, _ -> new")
    public static ResourceUri document(@NotNull final String project, @NotNull final String document) {
        Objects.requireNonNull(project, "project");
        Objects.requireNonNull(document, "document");
        return new ResourceUri(SCHEME + "://projects/" + project + "/documents/" + document);
    }

    /**
     * Returns the address of a module's resource.
     *
     * @param project the project's id
     * @param module  the module
     * @param path    the path below the module, matching one of its templates, without a leading {@code /}
     * @return the address
     * @throws NullPointerException     if an argument is {@code null}
     * @throws IllegalArgumentException if the result is not a valid address
     */
    @NotNull
    @Contract("_, _, _ -> new")
    public static ResourceUri module(@NotNull final String project,
                                     @NotNull final ModuleId module,
                                     @NotNull final String path) {
        Objects.requireNonNull(project, "project");
        Objects.requireNonNull(module, "module");
        Objects.requireNonNull(path, "path");
        return new ResourceUri(SCHEME + "://projects/" + project + "/modules/" + module.value() + "/" + path);
    }

    /**
     * Returns the project the resource lives in.
     *
     * @return the project's id, as the address writes it
     */
    @NotNull
    public String project() {
        return this.part(1);
    }

    /**
     * Returns the document of a document's address.
     *
     * @return the document's id, as the address writes it, or empty for a module's resource
     */
    @NotNull
    public Optional<String> document() {
        return "documents".equals(this.part(2)) ? Optional.of(this.part(3)) : Optional.empty();
    }

    /**
     * Returns the module of a module's resource.
     *
     * @return the module's id, as the address writes it, or empty for a document's address
     */
    @NotNull
    public Optional<String> module() {
        if (!"modules".equals(this.part(2))) {
            return Optional.empty();
        }
        final String rest = this.part(3);
        final int slash = rest.indexOf('/');
        return Optional.of(slash < 0 ? rest : rest.substring(0, slash));
    }

    /**
     * Returns the path of a module's resource below the module, the part its templates match.
     *
     * @return the path in URI form, without a leading {@code /}, possibly empty; or empty for a document's address
     */
    @NotNull
    public Optional<String> modulePath() {
        if (!"modules".equals(this.part(2))) {
            return Optional.empty();
        }
        final String rest = this.part(3);
        final int slash = rest.indexOf('/');
        return Optional.of(slash < 0 ? "" : rest.substring(slash + 1));
    }

    /**
     * Returns the address.
     *
     * @return the address as text
     */
    @NotNull
    @Override
    public String toString() {
        return this.value;
    }

    /**
     * Returns one group of the address's form.
     *
     * @param group the group: 1 the project, 2 the kind, 3 the rest
     * @return the group's text
     */
    @NotNull
    private String part(final int group) {
        final Matcher matcher = FORM.matcher(this.value);
        if (!matcher.matches()) {
            throw new IllegalStateException("A checked address no longer matches its form: " + this.value);
        }
        return matcher.group(group);
    }
}
