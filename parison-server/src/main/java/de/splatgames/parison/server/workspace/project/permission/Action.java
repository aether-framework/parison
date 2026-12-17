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
 * One kind of thing a person or an agent does to a document.
 *
 * <p>Agents' grants and project agent policies name the actions they allow; deleting is an action of its own, so a
 * grant can allow changing without allowing deleting.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see EffectiveAccess#may(Action, DocumentPlace)
 */
public enum Action {

    /**
     * Reads a document or a value.
     */
    READ,

    /**
     * Creates a document, an object or a value where none was.
     */
    ADD,

    /**
     * Replaces a value.
     */
    CHANGE,

    /**
     * Removes a value, an object or a document.
     */
    DELETE,

    /**
     * Writes a comment on a document.
     */
    COMMENT
}
