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
 * What becomes of documents when others they are built on are deleted.
 *
 * <p>A type can declare which references hold its documents: a character that inherits from an archetype would lose its
 * role and its schedule with it. {@link de.splatgames.parison.server.content.document.release.HeldDocuments} refuses
 * such a deletion and names the documents, lets each keep what it was given once the person decided so, and takes
 * that back when the deletion is undone.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
package de.splatgames.parison.server.content.document.release;
