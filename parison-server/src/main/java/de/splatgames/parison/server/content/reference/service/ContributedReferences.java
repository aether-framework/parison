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


package de.splatgames.parison.server.content.reference.service;

import de.splatgames.parison.module.api.document.DocumentDefinition;
import de.splatgames.parison.module.api.extension.ContributionFailure;
import de.splatgames.parison.module.api.extension.Extensions;
import de.splatgames.parison.module.api.parts.PartKey;
import de.splatgames.parison.module.api.reference.FoundReference;
import de.splatgames.parison.module.api.reference.ReferenceFinder;
import de.splatgames.parison.module.api.reference.ReferenceKind;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Consumer;
import java.util.function.Function;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import tools.jackson.databind.JsonNode;

/**
 * Asks a document type's {@link ReferenceFinder} for the references of the pieces of one document, and remembers
 * whether it failed.
 *
 * <p>The contributions the finder reads are collected once, when the first piece is asked for, and serve every piece
 * of the document. A finder that throws, or a contribution that fails while the finder calls it, leaves
 * {@link #failed()} set: what was found for the document is then incomplete, and whoever keeps it has to ask again
 * later. Not thread-safe: one instance serves one document in one run.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class ContributedReferences {

    /**
     * Logs finders and contributions that fail.
     */
    private static final Logger LOG = LoggerFactory.getLogger(ContributedReferences.class);

    /**
     * The id of the document type, for the log.
     */
    @NotNull
    private final String type;

    /**
     * The type's finder, or {@code null} if it declares none.
     */
    @Nullable
    private final ReferenceFinder finder;

    /**
     * Collects the contributions of every installed module, reporting their failures to the consumer it is given.
     */
    @NotNull
    private final Function<Consumer<ContributionFailure>, Extensions> contributions;

    /**
     * The contributions, or {@code null} until the first piece asks for them.
     */
    @Nullable
    private Extensions extensions;

    /**
     * Set once the finder or a contribution failed.
     */
    private boolean failed;

    /**
     * Creates the finder of one document's contributed references.
     *
     * @param definition    the document type's definition
     * @param contributions collects the contributions of every installed module, reporting their failures to the
     *                      consumer it is given
     * @throws NullPointerException if an argument is {@code null}
     */
    ContributedReferences(@NotNull final DocumentDefinition<?> definition,
                          @NotNull final Function<Consumer<ContributionFailure>, Extensions> contributions) {
        this.type = definition.type().id();
        this.finder = definition.referenceFinder().orElse(null);
        this.contributions = Objects.requireNonNull(contributions, "contributions");
    }

    /**
     * Finds the references of one piece of content that only the type's finder knows.
     *
     * @param partKey the part key of the piece, {@link ReferenceIndex#WHOLE} or {@link ReferenceIndex#HEAD}
     * @param content the piece
     * @return the references with a usable target and a value at their path; empty if the type declares no finder or
     *         the finder throws
     */
    @NotNull
    List<FoundReference> of(@NotNull final String partKey, @NotNull final JsonNode content) {
        if (this.finder == null) {
            return List.of();
        }
        try {
            if (this.extensions == null) {
                this.extensions = this.contributions.apply(this::noteFailure);
            }
            return this.finder.find(PartKey.isValid(partKey) ? Optional.of(PartKey.of(partKey)) : Optional.empty(),
                    content, this.extensions).stream()
                    .filter(found -> !found.target().isBlank()
                            && found.target().length() <= ReferenceKind.MAX_TARGET_LENGTH
                            && (found.path().isEmpty() || !content.at(found.path()).isMissingNode())).toList();
        } catch (final RuntimeException | LinkageError failure) {
            if (!this.failed) {
                LOG.warn("The module of {} failed to find the references its extension points add; they are kept as "
                        + "they were known and looked for again at the next start", this.type, failure);
            }
            this.failed = true;
            return List.of();
        }
    }

    /**
     * Tells whether the finder or a contribution it called has failed, so what was found is incomplete.
     *
     * @return {@code true} once one failed
     */
    boolean failed() {
        return this.failed;
    }

    /**
     * Notes that a contribution failed.
     *
     * @param failure the failure
     */
    private void noteFailure(@NotNull final ContributionFailure failure) {
        this.failed = true;
        LOG.warn("A contribution of {} failed while the references of a {} were read", failure.contributor(),
                this.type, failure.cause());
    }
}
