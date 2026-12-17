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

import de.splatgames.parison.module.api.format.DocumentFormat;
import org.jetbrains.annotations.ApiStatus;

/**
 * A file format another module contributes for an export view, with
 * {@link de.splatgames.parison.module.api.extension.IntegrationSpec#contributeViewFormat(ExportViewRef, String,
 * ViewFormat)}.
 *
 * <p>A view format is a {@link DocumentFormat} of the view record that only writes: Parison maps each document to
 * the view and hands the view to {@link #write(Object, de.splatgames.parison.module.api.format.FormatContext)}. It
 * never reads; {@link #canRead()} stays {@code false}, and a view format that overrides it is not offered for import.
 * Everything else, the name, the display name and the export shape, follows {@link DocumentFormat}.
 *
 * @param <V> the view record
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ApiStatus.OverrideOnly
public interface ViewFormat<V extends Record> extends DocumentFormat<V> {

    /**
     * Returns {@code false}: a view format never reads.
     *
     * @return {@code false}
     */
    @Override
    default boolean canRead() {
        return false;
    }
}
