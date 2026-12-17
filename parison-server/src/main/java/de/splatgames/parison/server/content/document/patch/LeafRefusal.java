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

package de.splatgames.parison.server.content.document.patch;

/**
 * Why a value of a patch was refused.
 *
 * <p>Only a {@link #CONFLICT} is about someone else's change, so only its outcome names who changed the value last;
 * the others are about the edit itself, and naming the newest writer near the value would blame a write that has
 * nothing to do with the refusal.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see LeafOutcome
 */
public enum LeafRefusal {

    /**
     * The value holds neither the edit's base nor its new value: it differs from what the writer read.
     */
    CONFLICT,

    /**
     * The value cannot be written as a value where it lies, such as a value outside the head of a document stored in
     * parts, whose parts are changed by their own operations.
     */
    NOT_WRITABLE_HERE,

    /**
     * The edit neither reads nor writes a value.
     */
    MALFORMED
}
