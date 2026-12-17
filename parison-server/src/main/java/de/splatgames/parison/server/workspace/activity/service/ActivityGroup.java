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

package de.splatgames.parison.server.workspace.activity.service;

import org.jetbrains.annotations.NotNull;

/**
 * What the daily activity counts are grouped by: one series per module, project, user or kind of change.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see DailyActivity
 */
public enum ActivityGroup {

    /**
     * One series per module that owns the changed document type; key the module id, label its display name.
     */
    MODULE("module_id"),

    /**
     * One series per project; key the project id, label its current name.
     */
    PROJECT("project_id"),

    /**
     * One series per user who made the changes; key the username, label the display name, both empty for changes
     * whose account no longer exists.
     */
    USER("user_id"),

    /**
     * One series per {@link ChangeKind}; key and label the kind's name.
     */
    KIND("kind");

    /**
     * The column of {@code document_change} the counts are grouped by.
     */
    @NotNull
    private final String column;

    /**
     * Creates a constant.
     *
     * @param column the column of {@code document_change} the counts are grouped by
     */
    ActivityGroup(@NotNull final String column) {
        this.column = column;
    }

    /**
     * Returns the column of {@code document_change} the counts are grouped by.
     *
     * @return the column name, a constant safe to put into SQL text
     */
    @NotNull
    String column() {
        return this.column;
    }
}
