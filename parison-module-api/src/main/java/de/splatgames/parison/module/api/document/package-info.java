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
 * Declares the kinds of document a module stores: their names, the Java types that hold their content, how they are
 * encoded and versioned, and how they work in the project's languages.
 *
 * <p>A module names a kind of document with a {@link DocumentType} and declares it with
 * {@link de.splatgames.parison.module.api.ModuleSpec#document(DocumentType)}, which returns a {@link DocumentSpec} for
 * its codec, data versions, formats, progress and open work. The checked result is a {@link DocumentDefinition}.
 * {@link DocumentLanguages} says how a document takes on the {@link ProjectLanguages} of its project.
 *
 * <p>Types and definitions are immutable and thread-safe as far as the codecs and functions a module passes in are; a
 * specification is confined to the thread that runs the declaration.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see DocumentType
 * @see DocumentSpec
 */
package de.splatgames.parison.module.api.document;
