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

package de.splatgames.parison.cutscene.replay.fold;

import org.jetbrains.annotations.NotNull;

/**
 * A scene is larger than what can be worked out while somebody waits.
 *
 * <p>Its message is a sentence for the person who asked: what there is too much of, how much is possible, and what
 * helps.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class TooLargeException extends RuntimeException {

    /**
     * The form it is written in.
     */
    private static final long serialVersionUID = 1L;

    /**
     * Creates the exception.
     *
     * @param sentence what there is too much of, for the person who asked
     */
    public TooLargeException(@NotNull final String sentence) {
        super(sentence);
    }
}
