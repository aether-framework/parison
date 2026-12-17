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

package de.splatgames.parison.server.content.live.service.access;

/**
 * What a person may do with a document on the live channel.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public enum LiveDocumentAccess {

    /**
     * Nothing: the document does not exist, sits in a folder the person does not see, or belongs to a project the
     * person cannot reach. All of these read the same, so nobody learns that a hidden document exists.
     */
    NONE,

    /**
     * Reading: subscribing, receiving operations and presence, and publishing presence.
     */
    READ,

    /**
     * Reading and changing: everything {@link #READ} allows, and sending operations.
     */
    CHANGE
}
