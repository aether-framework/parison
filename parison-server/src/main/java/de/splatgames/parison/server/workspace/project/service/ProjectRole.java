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

package de.splatgames.parison.server.workspace.project.service;

import org.jetbrains.annotations.NotNull;

/**
 * A user's role in a project; every role includes the rights of the roles below it.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public enum ProjectRole {

    /**
     * Reads the project, its modules, members and documents.
     */
    VIEWER,

    /**
     * Also writes comments on the documents they see, replies to them, and resolves and reopens them; changes no
     * document.
     */
    COMMENTER,

    /**
     * Also creates, changes and deletes documents.
     */
    EDITOR,

    /**
     * Also renames the project, enables and disables modules, and manages members other than owners.
     */
    ADMIN,

    /**
     * Also manages owners and deletes the project. A project always keeps at least one owner.
     */
    OWNER;

    /**
     * Tells whether this role includes the rights of another role.
     *
     * @param other the role whose rights are needed
     * @return {@code true} if this role is {@code other} or above it
     */
    public boolean includes(@NotNull final ProjectRole other) {
        return this.compareTo(other) >= 0;
    }
}
