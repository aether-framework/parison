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
 * Data one module keeps inside another module's documents, versioned and migrated by the module that wrote it.
 *
 * <p>A host such as a map editor lets other modules attach data to its items: the properties a characters module
 * gives a spot on a map, or a tile's data from an engine module. The host owns the document; the data inside belongs
 * to its contributor, which alone knows its schema. So the contributor declares a
 * {@link PayloadType} with its own data version and fixes, the host stores each attachment as a
 * {@link ContributedPayload} that carries the type and the version, and Parison migrates the payloads of installed
 * contributors whenever it reads or imports a document. A payload whose contributor is absent passes through untouched,
 * so turning a module off or uninstalling it never loses its data.
 *
 * <p>All types in the package are immutable and thread-safe as far as the declared bootstraps are.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see ContributedPayload
 */
package de.splatgames.parison.module.api.payload;
