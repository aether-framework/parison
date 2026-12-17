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


package de.splatgames.parison.module.api.check;

/**
 * How much a problem stands in the way.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see Problem
 */
public enum Severity {

    /**
     * The data is broken for the game: an export fails or produces something wrong, such as a reference to a character
     * that no longer exists.
     */
    ERROR,

    /**
     * The data works but is likely not what the team wants, such as a portrait missing for an expression.
     */
    WARNING,

    /**
     * A hint worth knowing that needs no action, such as a schedule stop nobody reaches on some days.
     */
    INFO
}
