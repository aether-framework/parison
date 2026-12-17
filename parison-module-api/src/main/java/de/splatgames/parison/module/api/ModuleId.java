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

package de.splatgames.parison.module.api;

import de.splatgames.aether.datafixers.api.codec.Codec;
import de.splatgames.aether.datafixers.api.codec.Codecs;
import de.splatgames.aether.datafixers.api.result.DataResult;
import de.splatgames.parison.module.api.internal.IdSyntax;
import java.util.Objects;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * Identifies one Parison module, such as {@code acme.quests} or {@code acme.xliff-export}.
 *
 * <p>A module id is the namespace of everything the module declares: its document types, permissions, formats and
 * web routes are all addressed below it. It appears in project archives, in the module manifest and in URLs, so it is
 * restricted to a small, stable alphabet and never changes once a module is published.
 *
 * <h2>Syntax</h2>
 * An id consists of at least two segments separated by a single dot. The first segment is the <em>namespace</em> of
 * the author or organization, the remaining segments name the module inside it. Each segment:
 * <ul>
 *   <li>starts with a lower-case ASCII letter {@code a-z};</li>
 *   <li>continues with lower-case ASCII letters and digits {@code 0-9};</li>
 *   <li>may contain single hyphens between letters or digits, but neither starts nor ends with one.</li>
 * </ul>
 * The whole id is at most {@value #MAX_LENGTH} characters long. Upper-case letters, underscores, consecutive dots or
 * hyphens and non-ASCII characters are rejected rather than normalized, so two spellings never name the same module.
 * The namespace {@code core} is used by the modules that ship with Parison.
 *
 * <h2>Equality and thread safety</h2>
 * Two ids are equal when their values are equal; comparison is case-sensitive, which is exact because only one
 * spelling is valid. Instances are immutable and thread-safe.
 *
 * @param value the validated id text, for example {@code acme.quests}
 * @author Erik Pförtner
 * @since 0.1.0
 */
public record ModuleId(@NotNull String value) {

    /**
     * The maximum number of characters of a module id.
     */
    public static final int MAX_LENGTH = 64;

    /**
     * Encodes an id as its text, for example {@code "acme.quests"}; decoding reports the first syntax violation.
     */
    public static final Codec<ModuleId> CODEC = Codecs.STRING.flatXmap(
            text -> {
                final String problem = findProblem(text);
                return problem == null
                        ? DataResult.success(new ModuleId(text))
                        : DataResult.error("Invalid module id \"" + text + "\": " + problem);
            },
            id -> DataResult.success(id.value()));

    /**
     * Validates the id text.
     *
     * @throws NullPointerException if {@code value} is {@code null}
     * @throws IllegalArgumentException if {@code value} violates the syntax described on the type; the message names
     *                                  the first violation and its character position
     */
    @SuppressWarnings("RequireJavadocComplete")
    public ModuleId {
        Objects.requireNonNull(value, "value");
        final String problem = findProblem(value);
        if (problem != null) {
            throw new IllegalArgumentException("Invalid module id \"" + value + "\": " + problem);
        }
    }

    /**
     * Returns the module id with the given text.
     *
     * @param value the id text, for example {@code acme.quests}
     * @return the module id
     * @throws NullPointerException if {@code value} is {@code null}
     * @throws IllegalArgumentException if {@code value} violates the syntax described on {@link ModuleId}
     */
    @NotNull
    @Contract("_ -> new")
    public static ModuleId of(@NotNull final String value) {
        return new ModuleId(value);
    }

    /**
     * Tells whether the given text is a valid module id.
     *
     * @param value the text to check
     * @return {@code true} if {@link #of(String)} would accept {@code value}, {@code false} otherwise, including for
     *         {@code null}
     */
    @Contract(value = "null -> false", pure = true)
    public static boolean isValid(@Nullable final String value) {
        return value != null && findProblem(value) == null;
    }

    /**
     * Returns the namespace, the first segment of the id.
     *
     * @return the namespace, for example {@code acme} for {@code acme.quests}
     */
    @NotNull
    @Contract(pure = true)
    public String namespace() {
        return this.value.substring(0, this.value.indexOf('.'));
    }

    /**
     * Returns the module name inside its namespace: every segment after the first, joined by dots.
     *
     * @return the name, for example {@code quests} for {@code acme.quests} and {@code maps.export} for
     *         {@code acme.maps.export}
     */
    @NotNull
    @Contract(pure = true)
    public String name() {
        return this.value.substring(this.value.indexOf('.') + 1);
    }

    /**
     * Returns the id text.
     *
     * @return the same text as {@link #value()}
     */
    @NotNull
    @Override
    public String toString() {
        return this.value;
    }

    /**
     * Finds the first syntax violation in the given text.
     *
     * <p>The check is a single left-to-right pass instead of a regular expression, so the message can name the exact
     * position of the first offending character.
     *
     * @param value the text to check
     * @return a description of the first violation, or {@code null} if the text is a valid id
     */
    @Nullable
    private static String findProblem(@NotNull final String value) {
        if (value.isEmpty()) {
            return "the id is empty";
        }
        if (value.length() > MAX_LENGTH) {
            return "the id is " + value.length() + " characters long, the maximum is " + MAX_LENGTH;
        }
        return IdSyntax.problem(value);
    }
}
