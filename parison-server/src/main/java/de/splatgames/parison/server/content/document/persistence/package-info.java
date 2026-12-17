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
 * The stored documents and their repository.
 *
 * <p>A document row holds the content as the module encodes it, its data version, its version for optimistic locking
 * and the stored progress; it is changed only through the document rules.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see de.splatgames.parison.server.content.document.persistence.DocumentEntity
 * @see de.splatgames.parison.server.content.document.persistence.DocumentRepository
 */
package de.splatgames.parison.server.content.document.persistence;
