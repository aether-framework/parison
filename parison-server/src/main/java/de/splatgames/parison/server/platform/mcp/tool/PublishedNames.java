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

package de.splatgames.parison.server.platform.mcp.tool;

import java.util.Objects;
import java.util.Optional;
import java.util.regex.Pattern;
import org.jetbrains.annotations.NotNull;

/**
 * Turns a tool's id into the name agents call it by, and back.
 *
 * <p>A module's tool has the id {@code <module>.<name>}, such as {@code core.translation.strings_read}. Clients pass
 * tool names to language models whose tool names allow only {@code [A-Za-z0-9_-]} and at most 64 characters, so a
 * dot cannot be published. The published name joins the module id's segments with {@code _} and puts {@code __}
 * between the module and the tool:
 * <ul>
 *   <li>{@code core.translation.strings_read} becomes {@code translation__strings_read}: a module of the
 *       {@code core} namespace with exactly two segments drops the namespace, because every module shipped with
 *       Parison has it;</li>
 *   <li>{@code acme.shelf.notes_change} becomes {@code acme_shelf__notes_change};</li>
 *   <li>{@code core.tiled-export.write} becomes {@code tiled-export__write}: hyphens stay.</li>
 * </ul>
 * A core tool, one no module declares, has an id without a dot and is published as it is.
 *
 * <h2>Contract</h2>
 * <ul>
 *   <li>The mapping is one to one: a module id's segments never contain {@code _}, a module id has at least two
 *       segments, and a tool name starts with a letter, so the first {@code __} of a published name is always the
 *       border between module and tool, and a module part without {@code _} is always a two-segment {@code core}
 *       module. {@link #id(String)} inverts {@link #publish(String)} for every published name.</li>
 *   <li>A core tool's id may not contain {@code __}, so it never reads as a module's tool.</li>
 *   <li>A name longer than {@value #MAX_LENGTH} characters is not published: {@link #publish(String)} answers
 *       empty, and the registry leaves the tool out.</li>
 * </ul>
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see ToolRegistry
 */
public final class PublishedNames {

    /**
     * The most characters of a published name.
     */
    public static final int MAX_LENGTH = 64;

    /**
     * The namespace whose two-segment modules drop it.
     */
    @NotNull
    private static final String CORE = "core";

    /**
     * The border between the module part and the tool part.
     */
    @NotNull
    private static final String BORDER = "__";

    /**
     * A tool name: a lower-case letter, then lower-case letters, digits and underscores.
     */
    @NotNull
    private static final Pattern TOOL = Pattern.compile("[a-z][a-z0-9_]*");

    /**
     * A module id segment: lower-case letters and digits with single hyphens inside.
     */
    @NotNull
    private static final Pattern SEGMENT = Pattern.compile("[a-z][a-z0-9]*(?:-[a-z0-9]+)*");

    /**
     * Not instantiable.
     */
    private PublishedNames() {
    }

    /**
     * Returns the name a tool is published under.
     *
     * @param id the tool's id: {@code <module>.<name>} for a module's tool, a name without a dot for a core tool
     * @return the published name, or empty if the id is malformed or its published name would be longer than
     *         {@value #MAX_LENGTH} characters
     * @throws NullPointerException if {@code id} is {@code null}
     */
    @NotNull
    public static Optional<String> publish(@NotNull final String id) {
        Objects.requireNonNull(id, "id");
        final int dot = id.lastIndexOf('.');
        if (dot < 0) {
            return core(id);
        }
        final String tool = id.substring(dot + 1);
        final String[] segments = id.substring(0, dot).split("\\.", -1);
        if (!TOOL.matcher(tool).matches() || segments.length < 2) {
            return Optional.empty();
        }
        for (final String segment : segments) {
            if (!SEGMENT.matcher(segment).matches()) {
                return Optional.empty();
            }
        }
        final String module = segments.length == 2 && CORE.equals(segments[0])
                ? segments[1] : String.join("_", segments);
        return fits(module + BORDER + tool);
    }

    /**
     * Returns the id of the tool a published name stands for.
     *
     * @param published the published name
     * @return the tool's id, or empty if the name is not one {@link #publish(String)} produces
     * @throws NullPointerException if {@code published} is {@code null}
     */
    @NotNull
    public static Optional<String> id(@NotNull final String published) {
        Objects.requireNonNull(published, "published");
        final int border = published.indexOf(BORDER);
        if (border < 0) {
            return core(published);
        }
        final String module = published.substring(0, border);
        final String tool = published.substring(border + BORDER.length());
        final String id = (module.indexOf('_') < 0 ? CORE + "." + module : module.replace('_', '.')) + "." + tool;
        return publish(id).filter(published::equals).map(ignored -> id);
    }

    /**
     * Checks a core tool's name, which is published as it is.
     *
     * @param name the name
     * @return the name, or empty if it is malformed, contains {@code __} or is too long
     */
    @NotNull
    private static Optional<String> core(@NotNull final String name) {
        return TOOL.matcher(name).matches() && !name.contains(BORDER) ? fits(name) : Optional.empty();
    }

    /**
     * Keeps a name that is short enough.
     *
     * @param name the name
     * @return the name, or empty if it is longer than {@value #MAX_LENGTH} characters
     */
    @NotNull
    private static Optional<String> fits(@NotNull final String name) {
        return name.length() <= MAX_LENGTH ? Optional.of(name) : Optional.empty();
    }
}
