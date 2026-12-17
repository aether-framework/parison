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

package de.splatgames.parison.module.api.release;

import de.splatgames.parison.module.api.ModuleSpec;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;

/**
 * Receives the declaration of one area of an owner's work, by which the changelog groups the changes of a release.
 *
 * <p>An area needs a {@linkplain #name(String) name} of at most {@value ReleaseArea#MAX_NAME_LENGTH} characters,
 * declared once, with translations following the rules of {@link ModuleSpec#displayName(String, String)}. An area with
 * a broken name is left out with a warning, and so is every release whose changes name it.
 *
 * <p>Instances are confined to the thread that runs the declaration; Parison implements the interface, modules do not.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see ReleaseNotesSpec#area(String)
 * @see ReleaseArea
 */
@ApiStatus.NonExtendable
public interface AreaSpec {

    /**
     * Declares the name of the area, for example {@code Painting}.
     *
     * @param name the name in the owner's own language
     * @return this specification
     * @throws NullPointerException if {@code name} is {@code null}
     */
    @NotNull
    @Contract("_ -> this")
    AreaSpec name(@NotNull final String name);

    /**
     * Declares the name of the area in one language.
     *
     * @param languageTag the BCP 47 language tag of the translation, for example {@code de}
     * @param name        the name in that language
     * @return this specification
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    @Contract("_, _ -> this")
    AreaSpec name(@NotNull final String languageTag, @NotNull final String name);
}
