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

package de.splatgames.parison.server.content.blob.dto;

import io.swagger.v3.oas.annotations.media.Schema;

/**
 * The stored content a project uses, as the API returns it.
 *
 * @param bytes    the bytes of the distinct contents together
 * @param contents the number of distinct contents
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Schema(name = "ProjectStorage", description = "How much stored content a project uses. Content that several files "
        + "or revisions of the project share counts once; content another project holds as well counts fully here, "
        + "so the numbers never tell whether another project has the same bytes.")
public record StorageView(
        @Schema(description = "The bytes of the distinct contents together.", example = "52428800") long bytes,
        @Schema(description = "The number of distinct contents.", example = "3114") long contents) {
}
