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

package de.splatgames.parison.module.api.format;

import de.splatgames.parison.module.api.LocalizedText;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.regex.Pattern;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;

/**
 * Why a format cannot write a document, in words the person who exports reads, and which format to choose instead.
 *
 * <p>A format that cannot write some documents of its type says so with a refusal instead of failing: from
 * {@link DocumentFormat#refusal(Object)} before the export, where the content alone tells, and by throwing a
 * {@link FormatRefusedException} from {@link DocumentFormat#write(Object, FormatContext)} where only writing finds
 * out. Parison shows the reason beside the format in the export settings before anyone exports, and in the result of
 * the export that left the format's files out; the export itself completes.
 * {@snippet lang=java id=formatRefusal :
 * @NotNull
 * @Override
 * public Optional<FormatRefusal> refusal(@NotNull final SpawnMap content) {
 *     for (final Spawn spawn : content.spawns()) {
 *         if (spawn.id().contains(" ")) {
 *             return Optional.of(FormatRefusal.of(
 *                     "A spawn list separates its columns by spaces, so it cannot hold an id with a space.",
 *                     Map.of("de", "Eine Spawn-Liste trennt ihre Spalten durch Leerzeichen, darum kann sie keine "
 *                                     + "ID mit Leerzeichen enthalten.",
 *                             "ja", "スポーンリストは列を空白で区切るため、空白を含む ID は書けません。")));
 *         }
 *     }
 *     return Optional.empty();
 * }
 * }
 *
 * <h2>Contract</h2>
 * <ul>
 *   <li>The {@link #reason() reason} follows the rules of {@link LocalizedText}: one line of at most
 *       {@value LocalizedText#MAX_LENGTH} characters per language. It says what about the document the format cannot
 *       write, in the person's terms ("this map is isometric"), never a class name or a stack trace.</li>
 *   <li>{@link #instead() instead} names another format of the same document type, by its
 *       {@linkplain DocumentFormat#name() name}, that writes the document; Parison offers it by its display name. A
 *       name the type does not offer is ignored.</li>
 * </ul>
 *
 * <p>Instances are immutable and thread-safe. Two refusals are equal when their reasons and alternatives are equal.
 *
 * @param reason  why the format cannot write the document
 * @param instead the name of a format of the same type that writes it, or empty if the refusal names none
 * @author Erik Pförtner
 * @since 0.1.0
 * @see DocumentFormat#refusal(Object)
 * @see FormatRefusedException
 */
public record FormatRefusal(@NotNull LocalizedText reason, @NotNull Optional<String> instead) {

    /**
     * What a format name looks like: the segment rules of a module id.
     */
    @NotNull
    private static final Pattern NAME = Pattern.compile("[a-z][a-z0-9]*(-[a-z0-9]+)*");

    /**
     * The longest format name {@link #instead()} may hold.
     */
    private static final int MAX_NAME = 64;

    /**
     * Validates the components.
     *
     * @throws NullPointerException if a component is {@code null}
     * @throws IllegalArgumentException if {@code instead} holds no valid format name
     */
    @SuppressWarnings("RequireJavadocComplete")
    public FormatRefusal {
        Objects.requireNonNull(reason, "reason");
        Objects.requireNonNull(instead, "instead");
        instead.ifPresent(FormatRefusal::requireName);
    }

    /**
     * Returns a refusal that names no other format.
     *
     * @param reason why the format cannot write the document
     * @return the refusal
     * @throws NullPointerException if {@code reason} is {@code null}
     */
    @NotNull
    @Contract("_ -> new")
    public static FormatRefusal of(@NotNull final LocalizedText reason) {
        return new FormatRefusal(reason, Optional.empty());
    }

    /**
     * Returns a refusal with its reason in the module's own language and in others, by language tag.
     *
     * @param reason       why the format cannot write the document, in the module's own language
     * @param translations the reason in other languages, by BCP 47 language tag
     * @return the refusal
     * @throws NullPointerException if an argument, a tag or a translation is {@code null}
     * @throws IllegalArgumentException if a text or a tag breaks the rules of {@link LocalizedText}
     */
    @NotNull
    @Contract("_, _ -> new")
    public static FormatRefusal of(@NotNull final String reason, @NotNull final Map<String, String> translations) {
        return of(LocalizedText.of(reason, translations));
    }

    /**
     * Returns this refusal naming a format to choose instead.
     *
     * @param format the name of a format of the same document type that writes the document, such as {@code tmx}
     * @return a refusal with the same reason
     * @throws NullPointerException if {@code format} is {@code null}
     * @throws IllegalArgumentException if {@code format} is no valid format name
     */
    @NotNull
    @Contract("_ -> new")
    public FormatRefusal instead(@NotNull final String format) {
        return new FormatRefusal(this.reason, Optional.of(format));
    }

    /**
     * Checks a format name.
     *
     * @param format the name
     * @throws NullPointerException if {@code format} is {@code null}
     * @throws IllegalArgumentException if it is no valid format name
     */
    private static void requireName(@NotNull final String format) {
        Objects.requireNonNull(format, "format");
        if (format.length() > MAX_NAME || !NAME.matcher(format).matches()) {
            throw new IllegalArgumentException("\"" + format + "\" is no format name; name a format of the same "
                    + "type, such as tmx");
        }
    }
}
