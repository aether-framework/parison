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
 * Connects module data to Aether Datafixers: the data representation modules exchange with the server and the codecs
 * that turn records into it.
 *
 * <p>Every module document is a Jackson 3 {@link tools.jackson.databind.JsonNode} tree while it travels between a
 * module and the server, is migrated or is converted into an export format.
 * {@link JsonNodeOps} lets the codecs, fixes and optics of Aether Datafixers work on these trees. {@link RecordCodecs}
 * derives a codec from a Java record, so a module can describe its data with plain records and write codecs by hand
 * only where it needs more control.
 *
 * <p>All types in the package are immutable and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see JsonNodeOps
 * @see RecordCodecs
 */
package de.splatgames.parison.module.api.data;
