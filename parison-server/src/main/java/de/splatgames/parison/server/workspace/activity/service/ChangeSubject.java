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

/**
 * What a recorded change is about.
 *
 * <p>The names are stored in the column {@code document_change.subject}, so they never change.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public enum ChangeSubject {

    /**
     * A document.
     */
    DOCUMENT,

    /**
     * A folder of the project's tree.
     */
    FOLDER,

    /**
     * A file of the project's tree: anything in it that is not a document.
     */
    FILE
}
