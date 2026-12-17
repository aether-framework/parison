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

import de.splatgames.parison.server.workspace.activity.persistence.DocumentChangeEntity;

/**
 * What happened to a document in a {@linkplain DocumentChangeEntity recorded change}.
 *
 * <p>The names are stored in the column {@code document_change.kind} and returned by the API, so they never change;
 * new kinds may be added.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public enum ChangeKind {

    /**
     * A user created the document with the initial content of its type.
     */
    CREATED,

    /**
     * The document was created from a project archive.
     */
    IMPORTED,

    /**
     * A user replaced the content.
     */
    UPDATED,

    /**
     * A user renamed the document.
     */
    RENAMED,

    /**
     * A user deleted the document.
     */
    DELETED,

    /**
     * A user moved the document into another folder; the change names where from and where to.
     */
    MOVED,

    /**
     * A user brought back a document by undoing the deletion of the folder it was in.
     */
    RESTORED,

    /**
     * A user created a folder.
     */
    FOLDER_CREATED,

    /**
     * A user renamed a folder; the change names the name before.
     */
    FOLDER_RENAMED,

    /**
     * A user moved a folder into another one; the change names where from and where to.
     */
    FOLDER_MOVED,

    /**
     * A user deleted a folder, with or without its contents.
     */
    FOLDER_DELETED,

    /**
     * A user undid the deletion of a folder.
     */
    FOLDER_RESTORED,

    /**
     * A user added a file to the project's tree by uploading it.
     */
    FILE_ADDED,

    /**
     * A user replaced a file's content with a new revision, uploaded or restored from an earlier one.
     */
    FILE_REPLACED,

    /**
     * A user renamed a file; the change names the name before.
     */
    FILE_RENAMED,

    /**
     * A user moved a file into another folder; the change names where from and where to.
     */
    FILE_MOVED,

    /**
     * A user deleted a file.
     */
    FILE_DELETED,

    /**
     * A user started a thread of comments on the document.
     */
    COMMENT_ADDED,

    /**
     * A user replied to a thread of comments on the document.
     */
    COMMENT_REPLIED,

    /**
     * A user resolved a thread of comments on the document.
     */
    COMMENT_RESOLVED,

    /**
     * A user reopened a resolved thread of comments on the document.
     */
    COMMENT_REOPENED
}
