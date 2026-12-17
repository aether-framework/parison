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

import de.splatgames.parison.server.content.asset.persistence.AssetStore;
import de.splatgames.parison.server.content.blob.service.BlobService;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import org.jetbrains.annotations.NotNull;
import org.springframework.stereotype.Component;

/**
 * Removes the revisions of files that are gone for good and releases their content.
 *
 * <p>A revision has no foreign key to its file, so that a file a deletion moved to the trash keeps its revisions,
 * and their content, for as long as the deletion can be undone. Once a file is neither in a project nor in such a
 * trash (deleted on its own, or its deletion is past undoing), its revisions are orphans: {@link #release()} removes
 * them and ends their use of the content, which the collector then removes once nobody else uses it. It is called
 * wherever files leave for good, in the transaction that removes them, and it looks at every orphan rather than at
 * the files just removed, so no orphan is ever left behind for long.
 *
 * <p>The component is thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Component
public class OrphanRevisions {

    /**
     * Stores the files and revisions.
     */
    @NotNull
    private final AssetStore store;

    /**
     * Records who uses content.
     */
    @NotNull
    private final BlobService blobs;

    /**
     * Creates the component.
     *
     * @param store stores the files and revisions
     * @param blobs records who uses content
     * @throws NullPointerException if an argument is {@code null}
     */
    public OrphanRevisions(@NotNull final AssetStore store, @NotNull final BlobService blobs) {
        this.store = Objects.requireNonNull(store, "store");
        this.blobs = Objects.requireNonNull(blobs, "blobs");
    }

    /**
     * Removes every orphaned revision and releases its content, in the caller's transaction.
     *
     * @return how many revisions were removed
     */
    public int release() {
        final List<UUID> orphans = this.store.orphanRevisions();
        for (final UUID revision : orphans) {
            this.blobs.release(AssetService.OWNER_KIND, revision);
        }
        return this.store.deleteRevisions(orphans);
    }
}
