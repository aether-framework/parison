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

package de.splatgames.parison.server.content.asset.service;

import de.splatgames.parison.module.api.reference.ReferenceKind;
import de.splatgames.parison.server.common.change.FilesPlaced;
import de.splatgames.parison.server.content.asset.persistence.AssetStore;
import de.splatgames.parison.server.content.asset.persistence.PendingFileStore;
import de.splatgames.parison.server.content.document.service.DocumentService;
import de.splatgames.parison.server.content.reference.persistence.ReferenceStore;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.jetbrains.annotations.NotNull;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.event.TransactionalEventListener;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Heals references to files that did not exist when the documents holding them were brought in.
 *
 * <p>When files are brought into a project, a path that names a place in the tree where the upload has no file
 * becomes a reference to a reserved file id ({@link PendingFileStore}). Two things heal it:
 * <ul>
 *   <li>A file uploaded to exactly that place takes the reserved id ({@link #claim(UUID, List)}), so every document
 *       that holds the reference, in the trash too, shows the file at once and its "used in" lists them; nothing is
 *       rewritten.</li>
 *   <li>Any other way a file reaches the place, such as a move or rename of the file or of a folder above it, the
 *       return of files from the trash or an import, publishes {@link FilesPlaced}. After that change committed, the
 *       documents that hold a reservation at an affected place are pointed at the file that lies there now, as a
 *       change the server makes itself ({@link DocumentService#retargetFiles(UUID, UUID, Map)}): it is attributed to
 *       nobody, records no activity, and touches documents whatever the mover may see or change, while the mover
 *       learns nothing of them.</li>
 * </ul>
 * Only the reservations at the affected places are looked at, so the cost follows the places that changed, not the
 * project. Each document is changed in a transaction of its own after the mover's change committed, so a document
 * that cannot be changed, for example because someone saves it at the same moment, never fails the move: it is
 * logged and keeps the reservation, which the next file that reaches the place heals.
 *
 * <p>A reservation stays while a live document or a document in the trash refers to it, so a document brought back
 * from the trash is healed when its files return or the next file reaches its place. A reservation nothing refers to
 * any more is removed whenever it is met. Places are compared as the tree compares names. The component is
 * thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Component
public class PendingFiles {

    /**
     * Logs documents a heal could not change.
     */
    private static final Logger LOG = LoggerFactory.getLogger(PendingFiles.class);

    /**
     * The reservations.
     */
    @NotNull
    private final PendingFileStore store;

    /**
     * The files.
     */
    @NotNull
    private final AssetStore assets;

    /**
     * The index of references, for the documents that hold a reservation.
     */
    @NotNull
    private final ReferenceStore references;

    /**
     * Points documents at files.
     */
    @NotNull
    private final DocumentService documents;

    /**
     * Runs each document's change in a transaction of its own.
     */
    @NotNull
    private final TransactionTemplate own;

    /**
     * Creates the component.
     *
     * @param store        the reservations
     * @param assets       the files
     * @param references   the index of references
     * @param documents    points documents at files
     * @param transactions the transaction manager each document's change runs with
     * @throws NullPointerException if an argument is {@code null}
     */
    public PendingFiles(@NotNull final PendingFileStore store,
                        @NotNull final AssetStore assets,
                        @NotNull final ReferenceStore references,
                        @NotNull final DocumentService documents,
                        @NotNull final PlatformTransactionManager transactions) {
        this.store = Objects.requireNonNull(store, "store");
        this.assets = Objects.requireNonNull(assets, "assets");
        this.references = Objects.requireNonNull(references, "references");
        this.documents = Objects.requireNonNull(documents, "documents");
        this.own = new TransactionTemplate(Objects.requireNonNull(transactions, "transactions"));
        this.own.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
    }

    /**
     * Takes the id reserved for a place, for a file about to be added there.
     *
     * <p>A reservation that no document, live or in the trash, refers to any more is removed instead, and the file
     * gets an id of its own.
     *
     * @param projectId the project
     * @param names     the names of the place's folders and of the new file, from the top
     * @return the reserved id, which the reservation no longer holds; empty if the place has none in use
     */
    @NotNull
    public Optional<UUID> claim(@NotNull final UUID projectId, @NotNull final List<String> names) {
        final Optional<UUID> reserved = this.store.at(projectId, PendingFileStore.keyOf(names));
        if (reserved.isEmpty() || this.assets.find(projectId, reserved.get()).isPresent()) {
            return Optional.empty();
        }
        this.store.remove(reserved.get());
        return this.referenced(projectId, reserved.get()) ? reserved : Optional.empty();
    }

    /**
     * Heals the reservations at the places a committed change put files at.
     *
     * @param placed the places
     */
    @TransactionalEventListener(fallbackExecution = true)
    public void placed(@NotNull final FilesPlaced placed) {
        final List<String> folder = this.store.folderNames(placed.projectId(), placed.folderId());
        if (placed.folderId() != null && folder.isEmpty()) {
            return;
        }
        final List<PendingFileStore.Pending> affected;
        if (placed.fileName() != null) {
            final List<String> names = new ArrayList<>(folder);
            names.add(placed.fileName());
            final String key = PendingFileStore.keyOf(names);
            affected = this.store.at(placed.projectId(), key).map(id -> List.of(new PendingFileStore.Pending(id,
                    String.join("/", names), key))).orElse(List.of());
        } else {
            affected = this.store.below(placed.projectId(), folder);
        }
        for (final PendingFileStore.Pending reservation : affected) {
            this.heal(placed.projectId(), reservation);
        }
    }

    /**
     * Points the documents that hold a reservation at the file at its place, if one lies there, and removes the
     * reservation once nothing refers to it.
     *
     * @param projectId   the project
     * @param reservation the reservation
     */
    void heal(@NotNull final UUID projectId, @NotNull final PendingFileStore.Pending reservation) {
        final Optional<UUID> file = this.store.fileAt(projectId, reservation.key());
        if (file.isPresent()) {
            final Set<UUID> holders = new LinkedHashSet<>();
            for (final ReferenceStore.Use use : this.references.uses(projectId, ReferenceKind.ASSET.id(),
                    List.of(reservation.id().toString()))) {
                holders.add(use.documentId());
            }
            for (final UUID document : holders) {
                try {
                    this.own.executeWithoutResult(status -> this.documents.retargetFiles(projectId, document,
                            Map.of(reservation.id(), file.get())));
                } catch (final RuntimeException failure) {
                    LOG.warn("Document {} waits for the file at {} in project {}, which lies there now, but cannot be "
                            + "pointed at it now; the next file that reaches the place tries again", document,
                            reservation.path(), projectId, failure);
                }
            }
        }
        if (!this.referenced(projectId, reservation.id())) {
            this.store.remove(reservation.id());
        }
    }

    /**
     * Tells whether a document, live or in the trash, refers to a reserved id.
     *
     * @param projectId the project
     * @param reserved  the reserved id
     * @return {@code true} if one does
     */
    private boolean referenced(@NotNull final UUID projectId, @NotNull final UUID reserved) {
        final List<String> target = List.of(reserved.toString());
        return !this.references.uses(projectId, ReferenceKind.ASSET.id(), target).isEmpty()
                || !this.references.trashedTargets(projectId, ReferenceKind.ASSET.id(), target).isEmpty();
    }
}
