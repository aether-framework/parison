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
package de.splatgames.parison.server.platform.legal.overview.dto;

import de.splatgames.parison.server.platform.legal.document.dto.LegalDocumentViews;
import de.splatgames.parison.server.platform.legal.notice.dto.NoticeCounts;
import io.swagger.v3.oas.annotations.media.Schema;
import java.util.List;
import java.util.Objects;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/**
 * The legal index of the server: its documents, the third-party notices, the security contacts and, for a signed-in
 * person, how many versions they still have to agree to.
 *
 * <p>The record is immutable and thread-safe.
 *
 * @param documents              the documents with a current version the reader may see, in their order; empty on a
 *                               server without legal documents
 * @param notices                how many third-party components and texts the notices list
 * @param securityContact        the operator's contact for security questions about this server, or {@code null}
 * @param parisonSecurityContact Parison's own contact for vulnerabilities in the software
 * @param agentsEnabled          whether agents may connect to this server
 * @param signedIn               whether the reader is signed in
 * @param pendingCount           how many versions the reader still has to agree to; {@code 0} when not signed in
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Schema(description = "The legal index of the server. Works without any legal document: documents is then empty "
        + "and nothing is asked.")
public record LegalOverview(
        @Schema(description = "The documents with a current version the reader may see, in their order; only public "
                + "ones when nobody is signed in.")
        @NotNull @Unmodifiable List<LegalDocumentViews.DocumentSummary> documents,
        @Schema(description = "How many third-party components and texts the notices list.")
        @NotNull NoticeCounts notices,
        @Schema(description = "The operator's contact for security questions about this server; absent if not set.",
                example = "security@example.com") @Nullable String securityContact,
        @Schema(description = "Parison's own contact for vulnerabilities in the software, always present.",
                example = "security@splatgames.de") @NotNull String parisonSecurityContact,
        @Schema(description = "Whether agents may connect to this server; details under /api/v1/legal/agents.")
        boolean agentsEnabled,
        @Schema(description = "Whether the reader is signed in.") boolean signedIn,
        @Schema(description = "How many versions the reader still has to agree to; 0 when not signed in.")
        int pendingCount) {

    /**
     * Checks the values and copies the list.
     *
     * @throws NullPointerException if a required value is {@code null}
     */
    @SuppressWarnings("RequireJavadocComplete")
    public LegalOverview {
        documents = List.copyOf(documents);
        Objects.requireNonNull(notices, "notices");
        Objects.requireNonNull(parisonSecurityContact, "parisonSecurityContact");
    }
}
