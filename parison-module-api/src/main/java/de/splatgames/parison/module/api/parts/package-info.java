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
 * Stores large documents in parts: a head and named parts that are saved, loaded, migrated and recorded in the
 * history one by one.
 *
 * <p>A module declares a document type stored in parts with
 * {@link DocumentParts}: how its value splits into a {@link PartedContent} and back, and the {@link PartKind}s whose
 * codecs encode the parts. Every part is named by a {@link PartKey}. Documents of every other type are stored whole, as
 * before.
 *
 * <p>Two kinds of part come ready-made: grids of cells in {@link de.splatgames.parison.module.api.parts.grid}, and sets
 * of objects with stable ids in {@link de.splatgames.parison.module.api.parts.object}.
 *
 * <p>All types in the package are immutable and thread-safe, except builders, which are confined to one thread.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see DocumentParts
 */
package de.splatgames.parison.module.api.parts;
