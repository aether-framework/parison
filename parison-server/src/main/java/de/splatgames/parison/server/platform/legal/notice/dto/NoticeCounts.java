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
package de.splatgames.parison.server.platform.legal.notice.dto;

import io.swagger.v3.oas.annotations.media.Schema;

/**
 * How many components, texts and class-path entries the notices cover.
 *
 * <p>Instances are immutable and thread-safe.
 *
 * @param components         the third-party components listed
 * @param maven              of those, the Java libraries
 * @param npm                of those, the npm packages in the browser bundle
 * @param assets             of those, the assets such as fonts
 * @param classpathArtifacts the jars on the server's runtime class path, Parison's own included
 * @param ownArtifacts       of those, Parison's own jars, which the notices do not list
 * @param licenses           the distinct license texts
 * @param notices            the distinct notice texts
 * @param canonicalTexts     the components shown with a canonical license text because they ship none
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Schema(description = "How many components and texts the notices cover.")
public record NoticeCounts(
        @Schema(description = "The third-party components listed.", example = "246") int components,
        @Schema(description = "Of those, the Java libraries.", example = "154") int maven,
        @Schema(description = "Of those, the npm packages in the browser bundle.", example = "90") int npm,
        @Schema(description = "Of those, the assets such as fonts.", example = "2") int assets,
        @Schema(description = "The jars on the server's runtime class path, Parison's own included.",
                example = "156") int classpathArtifacts,
        @Schema(description = "Of those, Parison's own jars, which are covered by Parison's own license.",
                example = "2") int ownArtifacts,
        @Schema(description = "The distinct license texts.", example = "60") int licenses,
        @Schema(description = "The distinct notice texts.", example = "30") int notices,
        @Schema(description = "The components shown with the canonical text of their license because they ship "
                + "none.", example = "41") int canonicalTexts) {
}
