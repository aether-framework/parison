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

package de.splatgames.parison.story.catalog;

import de.splatgames.parison.module.api.LocalizedText;
import java.util.Objects;
import org.jetbrains.annotations.NotNull;

/**
 * A choice for how the game should end, with the shape it suggests.
 *
 * <p>The suggestion preselects a shape and never decides.
 *
 * <p>Instances are immutable and thread-safe.
 *
 * @param id    the stable id a story keeps; empty for the choice of not knowing yet
 * @param shape the id of the {@link Shape} this ending suggests
 * @param label the choice as it is shown
 * @author Erik Pförtner
 * @since 0.1.0
 * @see StoryCatalog
 */
public record Ending(@NotNull String id,
                     @NotNull String shape,
                     @NotNull LocalizedText label) {

    /**
     * Checks the components.
     *
     * @throws NullPointerException if a component is {@code null}
     */
    @SuppressWarnings("RequireJavadocComplete")
    public Ending {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(shape, "shape");
        Objects.requireNonNull(label, "label");
    }
}
