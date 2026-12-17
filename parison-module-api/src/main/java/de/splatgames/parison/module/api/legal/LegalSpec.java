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

package de.splatgames.parison.module.api.legal;

import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;

/**
 * Declares a module's license, copyright and third-party notices; the entry is
 * {@link de.splatgames.parison.module.api.ModuleSpec#legal()}.
 *
 * <p>Every call is optional, and a value declared twice is refused where it is declared, with a message that names it.
 * The values follow the rules of {@link ModuleLegal}:
 * {@snippet lang=java id=declareLegal :
 * spec.legal()
 *         .license("Apache-2.0")
 *         .copyright("2026 Example Software and Contributors")
 *         .licenseText("META-INF/LICENSE")
 *         .thirdParty("Some Lib", "1.4", "MIT", "META-INF/parison/legal/some-lib.txt")
 *         .trademark("Quest is a trademark of Example Software")
 *         .notice("Quest files are plain JSON.")
 *         .notice("de", "Quest-Dateien sind einfaches JSON.");
 * }
 * The build checks that every resource named here exists in the module's jar. The server only displays the values: its
 * legal pages list them for everyone, also without signing in, and link each license text to a page that shows the file
 * as it is written. A text is plain text in UTF-8 of at most 2 MiB; a larger file is not shown.
 *
 * <p>Instances are confined to the thread that runs the declaration.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see ModuleLegal
 */
public interface LegalSpec {

    /**
     * Declares the module's license.
     *
     * @param license an SPDX identifier or expression, for example {@code Apache-2.0}
     * @return this specification
     * @throws NullPointerException if {@code license} is {@code null}
     * @throws IllegalArgumentException if the license is not an SPDX identifier or expression, or is declared twice
     */
    @NotNull
    @Contract("_ -> this")
    LegalSpec license(@NotNull final String license);

    /**
     * Declares the copyright line.
     *
     * @param copyright for example {@code 2026 Example Software and Contributors}; not blank, one line
     * @return this specification
     * @throws NullPointerException if {@code copyright} is {@code null}
     * @throws IllegalArgumentException if the line is blank, too long or declared twice
     */
    @NotNull
    @Contract("_ -> this")
    LegalSpec copyright(@NotNull final String copyright);

    /**
     * Declares the jar resource that holds the module's license text.
     *
     * @param resource a relative resource path, for example {@code META-INF/LICENSE}
     * @return this specification
     * @throws NullPointerException if {@code resource} is {@code null}
     * @throws IllegalArgumentException if the path is not a relative resource path or is declared twice
     */
    @NotNull
    @Contract("_ -> this")
    LegalSpec licenseText(@NotNull final String resource);

    /**
     * Declares a third-party component the module bundles; may be called repeatedly.
     *
     * @param name     the component's name
     * @param version  the component's version
     * @param license  the component's license as an SPDX identifier or expression
     * @param resource the jar resource that holds the license text
     * @return this specification
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalArgumentException if a value breaks the rules of {@link ModuleLegal}
     */
    @NotNull
    @Contract("_, _, _, _ -> this")
    LegalSpec thirdParty(@NotNull final String name,
                         @NotNull final String version,
                         @NotNull final String license,
                         @NotNull final String resource);

    /**
     * Declares a trademark line; may be called repeatedly.
     *
     * @param trademark for example {@code Quest is a trademark of Example Software}; not blank, one line
     * @return this specification
     * @throws NullPointerException if {@code trademark} is {@code null}
     * @throws IllegalArgumentException if the line is blank or too long
     */
    @NotNull
    @Contract("_ -> this")
    LegalSpec trademark(@NotNull final String trademark);

    /**
     * Declares a free-text notice in the module's own language.
     *
     * @param notice the text; not blank, at most {@value ModuleLegal#MAX_NOTICE_LENGTH} characters, may contain line
     *               breaks
     * @return this specification
     * @throws NullPointerException if {@code notice} is {@code null}
     * @throws IllegalArgumentException if the text is blank, too long or declared twice
     */
    @NotNull
    @Contract("_ -> this")
    LegalSpec notice(@NotNull final String notice);

    /**
     * Declares the notice in one language.
     *
     * @param languageTag the BCP 47 language tag, for example {@code de}
     * @param notice      the text under the rules of {@link #notice(String)}
     * @return this specification
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalArgumentException if the tag is malformed or declared twice, or the text breaks the rules
     */
    @NotNull
    @Contract("_, _ -> this")
    LegalSpec notice(@NotNull final String languageTag, @NotNull final String notice);
}
