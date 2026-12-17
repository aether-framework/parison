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

package de.splatgames.parison.story.api.reading;

/**
 * Whether something the story refers to in another module could be read.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public enum Presence {

    /**
     * It is there and its name is known, as far as it has one.
     */
    FOUND,

    /**
     * It is deleted, in the trash or hidden from the reader; the three read alike, so a reading never tells that
     * something hidden exists.
     */
    GONE,

    /**
     * The module that holds it does not answer the reader, so nothing can be said about it: the module may be missing,
     * switched off or closed to the reader.
     */
    UNAVAILABLE
}
