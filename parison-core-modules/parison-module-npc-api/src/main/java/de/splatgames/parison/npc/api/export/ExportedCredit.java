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

package de.splatgames.parison.npc.api.export;

import java.util.Objects;
import java.util.Optional;
import org.jetbrains.annotations.NotNull;

/**
 * The license and credits of one rig part an exported character wears, in its base look or in one of its variants.
 *
 * <p>A game's credits screen lists them; a part without license and credits is listed too, so the export shows
 * which art still lacks them.
 *
 * <p>Instances are immutable and thread-safe.
 *
 * @param rig     the rig, by document id with its name
 * @param part    the part's stable id
 * @param name    the part's name
 * @param license the part's license, or empty
 * @param credits who made the part, or empty
 * @author Erik Pförtner
 * @since 0.1.0
 */
public record ExportedCredit(@NotNull ExportedRef rig,
                             @NotNull String part,
                             @NotNull String name,
                             @NotNull Optional<String> license,
                             @NotNull Optional<String> credits) {

    /**
     * Validates the components.
     *
     * @throws NullPointerException if a component is {@code null}
     */
    @SuppressWarnings("RequireJavadocComplete")
    public ExportedCredit {
        Objects.requireNonNull(rig, "rig");
        Objects.requireNonNull(part, "part");
        Objects.requireNonNull(name, "name");
        Objects.requireNonNull(license, "license");
        Objects.requireNonNull(credits, "credits");
    }
}
