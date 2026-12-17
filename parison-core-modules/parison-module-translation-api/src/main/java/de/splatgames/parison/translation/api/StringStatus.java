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

package de.splatgames.parison.translation.api;

/**
 * Where the translation of a string into one language stands, as {@link TranslationStrings} tells another module.
 *
 * <p>The states are the ones translators see in Translation's grid. A later version of the service may add states; a
 * caller treats one it does not know like {@link #MISSING}.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see StringInfo
 */
public enum StringStatus {

    /**
     * Not translated yet.
     */
    MISSING,

    /**
     * Translated against a source text that has changed since.
     */
    OUTDATED,

    /**
     * Translated, but a check found something likely wrong, such as a missing placeholder or a text over its maximum
     * length.
     */
    PROBLEM,

    /**
     * Translated as a draft its translator has not finished.
     */
    DRAFT,

    /**
     * Translated and waiting for a review.
     */
    REVIEW,

    /**
     * Translated, current and, where the table asks for reviews, approved.
     */
    DONE
}
