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

import de.splatgames.parison.module.api.LocalizedText;
import java.util.Objects;
import org.jetbrains.annotations.NotNull;

/**
 * One checked area of an owner's work, by which the changelog groups the changes of a release.
 *
 * <p>Instances are immutable and thread-safe.
 *
 * @param id   the id, unique among the areas of the owner, for example {@code painting}
 * @param name the name people read, for example {@code Painting}
 * @author Erik Pförtner
 * @since 0.1.0
 * @see AreaSpec
 * @see ReleaseNotes#areas()
 */
public record ReleaseArea(@NotNull String id, @NotNull LocalizedText name) {

    /**
     * The maximum number of characters of an area's name and of each of its translations.
     */
    public static final int MAX_NAME_LENGTH = 40;

    /**
     * The most areas one owner declares.
     */
    public static final int MAX_AREAS = 16;

    /**
     * Validates the components.
     *
     * @throws NullPointerException if a component is {@code null}
     */
    @SuppressWarnings("RequireJavadocComplete")
    public ReleaseArea {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(name, "name");
    }
}
