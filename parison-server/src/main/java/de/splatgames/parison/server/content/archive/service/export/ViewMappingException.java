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

package de.splatgames.parison.server.content.archive.service.export;

import de.splatgames.parison.module.api.ModuleId;
import de.splatgames.parison.module.api.format.view.ExportViewRef;
import java.io.Serial;
import java.util.Objects;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * Thrown when a module could not map a document to one of its export views: its mapper failed, returned nothing or
 * returned a record of another class.
 *
 * <p>The fault is the view's module's, not the format's: the export leaves out the files of every format of the view
 * for that document and names the module that declares the view as the one skipped.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class ViewMappingException extends RuntimeException {

    /**
     * The serialization version.
     */
    @Serial
    private static final long serialVersionUID = 1L;

    /**
     * The module that declares the view.
     */
    @NotNull
    private final transient ModuleId host;

    /**
     * The view's id.
     */
    @NotNull
    private final String view;

    /**
     * Creates the exception.
     *
     * @param view   the view that could not be made
     * @param reason what went wrong
     * @param cause  the mapper's failure, or {@code null} if it returned no usable view
     */
    ViewMappingException(@NotNull final ExportViewRef<?, ?> view,
                         @NotNull final String reason,
                         @Nullable final Throwable cause) {
        super(view.type().module() + " could not map a document to its export view " + view.id() + ": " + reason,
                cause);
        this.host = view.type().module();
        this.view = Objects.requireNonNull(view.id(), "view");
    }

    /**
     * Returns the module that declares the view, whose mapper failed.
     *
     * @return the module
     */
    @NotNull
    public ModuleId host() {
        return this.host;
    }

    /**
     * Returns the id of the view that could not be made.
     *
     * @return the view's id
     */
    @NotNull
    public String view() {
        return this.view;
    }
}
