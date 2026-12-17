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
 * Typed references from module records to files and to things other modules define.
 *
 * <p>A record points at a file with an {@link AssetRef} and at another document of the project with a
 * {@link DocumentRef}. A module whose documents define things others point at, such as locations on a map, declares a
 * {@link ReferenceKind} and marks the codec of its own reference type with it. The core finds every marked value
 * whenever it stores a document, with {@link References}, and keeps an index of them that answers "where is this used"
 * and guards deletions. Where only a contribution of another module knows that a value is a reference, the document
 * type declares a {@link ReferenceFinder}.
 *
 * <p>All types in the package are immutable and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see AssetRef
 */
package de.splatgames.parison.module.api.reference;
