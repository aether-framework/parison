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

import java.util.Objects;
import java.util.Optional;
import org.jetbrains.annotations.NotNull;

/**
 * A third-party component a module bundles, with its license and the jar resource that holds the license text.
 *
 * <p>The values follow the rules of {@link ModuleLegal}: the name and version are not blank, have at most
 * {@value ModuleLegal#MAX_NAME_LENGTH} characters and contain no control character, the license is an SPDX
 * identifier or expression, and the text is the path of a resource inside the module's jar.
 *
 * @param name    the component's name, for example {@code Some Lib}
 * @param version the component's version, for example {@code 1.4}
 * @param license the component's license as an SPDX identifier or expression, for example {@code MIT}
 * @param text    the path of the resource that holds the license text, or empty if the module ships none
 * @author Erik Pförtner
 * @since 0.1.0
 * @see LegalSpec#thirdParty(String, String, String, String)
 */
public record ThirdPartyNotice(@NotNull String name,
                               @NotNull String version,
                               @NotNull String license,
                               @NotNull Optional<String> text) {

    /**
     * Validates the components.
     *
     * @throws NullPointerException if a component is {@code null}
     * @throws IllegalArgumentException if a value breaks the rules of {@link ModuleLegal}; the message names it
     */
    @SuppressWarnings("RequireJavadocComplete")
    public ThirdPartyNotice {
        Objects.requireNonNull(name, "name");
        Objects.requireNonNull(version, "version");
        Objects.requireNonNull(license, "license");
        Objects.requireNonNull(text, "text");
        ModuleLegal.checkLine("The name of a third-party component", name, ModuleLegal.MAX_NAME_LENGTH);
        ModuleLegal.checkLine("The version of the third-party component " + name, version,
                ModuleLegal.MAX_NAME_LENGTH);
        ModuleLegal.checkLicense("The license of the third-party component " + name, license);
        if (text.isPresent()) {
            ModuleLegal.checkResource("The license text of the third-party component " + name, text.get());
        }
    }
}
