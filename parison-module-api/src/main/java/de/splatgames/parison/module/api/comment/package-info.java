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

/**
 * Comments pinned to places inside documents.
 *
 * <p>Parison keeps comments for every document: threads with replies, resolved and reopened, each with its author and
 * times, and images from the project's files. A module that owns a document type decides where inside its documents a
 * comment may point, by declaring a {@link CommentAnchor}: a region of a map, an entry of a table, a line of a
 * dialogue. The anchor is the module's own versioned payload, so its shape can change between releases like any
 * document's.
 *
 * <p>All types in the package are immutable and thread-safe as far as the declared codecs are.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see CommentAnchor
 */
package de.splatgames.parison.module.api.comment;
