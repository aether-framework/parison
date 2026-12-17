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
 * Sets of objects with stable ids, such as the objects of a map layer, stored as parts of a document in spatial
 * buckets.
 *
 * <p>An {@link ObjectSet} holds the objects of one layer; {@link ObjectSet#kind(String, Class)} names the part kind
 * whose parts are its {@link ObjectBucket}s. An {@link ObjectRule} decides whether a live {@link ObjectEdit} may be
 * applied, and an {@link ObjectStamp} completes an object the server is about to create.
 *
 * <p>Buckets are immutable and thread-safe as far as their objects are. An object set is mutable and not thread-safe;
 * keep it confined to one thread or copy it.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see de.splatgames.parison.module.api.parts.DocumentParts
 */
package de.splatgames.parison.module.api.parts.object;
