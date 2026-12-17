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
package de.splatgames.parison.dialog.play;

import java.io.Serial;
import org.jetbrains.annotations.NotNull;

/**
 * Tells that a conversation is larger than can be played while somebody waits.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class TooLargeException extends RuntimeException {

    /**
     * The version of the stored form.
     */
    @Serial
    private static final long serialVersionUID = 1L;

    /**
     * Creates the exception.
     *
     * @param message what is too large and what to do, as a sentence for the person
     */
    TooLargeException(@NotNull final String message) {
        super(message);
    }
}
