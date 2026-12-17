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

package de.splatgames.parison.map.tiled;

import org.jetbrains.annotations.NotNull;

/**
 * A Tiled file that cannot be read, with a message that names the element and the problem.
 *
 * <p>The readers throw it from deep inside a file; each format catches it at its top and answers with an error result
 * naming the file, so a malformed file never fails an import with an exception.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class TiledException extends RuntimeException {

    /**
     * The serial version of the exception.
     */
    private static final long serialVersionUID = 1L;

    /**
     * Creates the exception.
     *
     * @param message what cannot be read, and where
     */
    public TiledException(@NotNull final String message) {
        super(message, null, false, false);
    }
}
