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

package de.splatgames.parison.server.workspace.project.permission;

/**
 * How far a person or an agent may go in one module of a project.
 *
 * <p>The constants are ordered from least to most, so narrowing is taking the lower of two.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see ModuleRule
 */
public enum ModuleAccess {

    /**
     * The module's documents are not there: not listed, not read, not changed.
     */
    NONE,

    /**
     * The module's documents are read, never changed.
     */
    READ,

    /**
     * The module's documents are read and changed, within scope and folder rules.
     */
    CHANGE
}
