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
package de.splatgames.parison.server.content.document.following;

import org.jetbrains.annotations.NotNull;

/**
 * Says that a call of a follower did not return in time, or was not made because an earlier one still runs.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class Overdue extends Exception {

    /**
     * The serial version.
     */
    private static final long serialVersionUID = 1L;

    /**
     * Whether the call was made and left behind.
     */
    private final boolean abandoned;

    /**
     * Creates the exception.
     *
     * @param message   what is overdue
     * @param abandoned whether the call was made and left behind
     */
    Overdue(@NotNull final String message, final boolean abandoned) {
        super(message, null, false, false);
        this.abandoned = abandoned;
    }

    /**
     * Tells whether the call was made and left behind.
     *
     * @return {@code false} if it was not made at all
     */
    boolean abandoned() {
        return this.abandoned;
    }
}
