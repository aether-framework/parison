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

import de.splatgames.parison.module.api.reference.AssetRef;
import java.util.Objects;
import org.jetbrains.annotations.NotNull;

/**
 * One portrait of an exported character: the face it shows for one expression of the cast.
 *
 * <p>The expression's key is empty when the cast no longer has the expression; the portrait is exported anyway, so
 * nothing the team drew is lost.
 *
 * <p>Instances are immutable and thread-safe.
 *
 * @param expression the expression, by its stable id, with its key and name
 * @param image      the portrait image
 * @author Erik Pförtner
 * @since 0.1.0
 */
public record ExportedPortrait(@NotNull ExportedRef expression, @NotNull AssetRef image) {

    /**
     * Validates the components.
     *
     * @throws NullPointerException if a component is {@code null}
     */
    @SuppressWarnings("RequireJavadocComplete")
    public ExportedPortrait {
        Objects.requireNonNull(expression, "expression");
        Objects.requireNonNull(image, "image");
    }
}
