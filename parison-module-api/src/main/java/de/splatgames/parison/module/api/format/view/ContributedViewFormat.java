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


package de.splatgames.parison.module.api.format.view;

import de.splatgames.parison.module.api.ModuleId;
import de.splatgames.parison.module.api.version.VersionRange;
import java.util.Objects;
import org.jetbrains.annotations.NotNull;

/**
 * A view format one module contributes for another module's export view, as
 * {@link de.splatgames.parison.module.api.extension.IntegrationOutcome#viewFormats()} lists it.
 *
 * <p>Instances are immutable and thread-safe as far as the format is.
 *
 * @param <V>         the view record
 * @param contributor the module that contributes the format
 * @param view        the view the format writes, as the module that declares it publishes it
 * @param range       the versions of the view the format was written for, such as {@code ^1}; the declared version
 *                    of the view is in it
 * @param format      the format
 * @author Erik Pförtner
 * @since 0.1.0
 */
public record ContributedViewFormat<V extends Record>(@NotNull ModuleId contributor,
                                                      @NotNull ExportViewRef<?, V> view,
                                                      @NotNull VersionRange range,
                                                      @NotNull ViewFormat<V> format) {

    /**
     * Validates the components.
     *
     * @throws NullPointerException if a component is {@code null}
     */
    @SuppressWarnings("RequireJavadocComplete")
    public ContributedViewFormat {
        Objects.requireNonNull(contributor, "contributor");
        Objects.requireNonNull(view, "view");
        Objects.requireNonNull(range, "range");
        Objects.requireNonNull(format, "format");
    }
}
