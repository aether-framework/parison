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

package de.splatgames.parison.server.content.problem.service;

import de.splatgames.parison.module.api.check.CheckContext;
import de.splatgames.parison.module.api.format.ProjectPaths;
import de.splatgames.parison.server.content.asset.persistence.AssetStore;
import de.splatgames.parison.server.content.blob.service.BlobService;
import de.splatgames.parison.server.content.folder.persistence.FolderEntity;
import de.splatgames.parison.server.content.folder.persistence.FolderRepository;
import java.io.IOException;
import java.io.InputStream;
import java.util.HashMap;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Finds and reads the files of a project for the checks of modules, as {@link CheckContext#file(String)} promises:
 * only files every member of the project may see, and only up to {@link CheckContext#MAX_FILE_BYTES}.
 *
 * <p>A check runs as the project, not as a person, and its problems are shown to everyone who sees the checked
 * document. A file in a folder whose view is restricted, or below one, is therefore treated as missing, so no check
 * can carry what it holds to someone who may not see it.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Component
public class CheckFiles {

    /**
     * Where failures to read are reported.
     */
    @NotNull
    private static final Logger LOG = LoggerFactory.getLogger(CheckFiles.class);

    /**
     * Lists the files of a project.
     */
    @NotNull
    private final AssetStore assets;

    /**
     * Lists the folders of a project.
     */
    @NotNull
    private final FolderRepository folders;

    /**
     * Holds the bytes of the files.
     */
    @NotNull
    private final BlobService blobs;

    /**
     * Runs each listing in a read-only transaction of its own.
     */
    @NotNull
    private final TransactionTemplate transactions;

    /**
     * Creates the reader.
     *
     * @param assets       lists the files of a project
     * @param folders      lists the folders of a project
     * @param blobs        holds the bytes of the files
     * @param transactions the transaction manager
     * @throws NullPointerException if an argument is {@code null}
     */
    public CheckFiles(@NotNull final AssetStore assets,
                      @NotNull final FolderRepository folders,
                      @NotNull final BlobService blobs,
                      @NotNull final PlatformTransactionManager transactions) {
        this.assets = Objects.requireNonNull(assets, "assets");
        this.folders = Objects.requireNonNull(folders, "folders");
        this.blobs = Objects.requireNonNull(blobs, "blobs");
        this.transactions = new TransactionTemplate(Objects.requireNonNull(transactions, "transactions"));
        this.transactions.setReadOnly(true);
    }

    /**
     * Lists the files of a project every member may see, by the key of their path from the top of the project.
     *
     * @param projectId the project
     * @return the files by {@link ProjectPaths#key(String)} of their path, such as {@code ui/font_en.fnt}
     * @throws NullPointerException if {@code projectId} is {@code null}
     */
    @NotNull
    @Unmodifiable
    public Map<String, AssetStore.Asset> open(@NotNull final UUID projectId) {
        Objects.requireNonNull(projectId, "projectId");
        final Map<String, AssetStore.Asset> found = this.transactions.execute(status -> {
            final Map<UUID, FolderEntity> byId = this.folders.findByProjectIdOrderByIdAsc(projectId).stream()
                    .collect(Collectors.toMap(FolderEntity::id, Function.identity()));
            final Map<UUID, Optional<String>> places = new HashMap<>();
            final Map<String, AssetStore.Asset> files = new HashMap<>();
            for (final AssetStore.Asset asset : this.assets.inProject(projectId)) {
                CheckFiles.place(asset.folderId(), byId, places)
                        .map(place -> ProjectPaths.key(place.isEmpty() ? asset.name() : place + "/" + asset.name()))
                        .ifPresent(key -> files.putIfAbsent(key, asset));
            }
            return files;
        });
        return Map.copyOf(Objects.requireNonNull(found, "found"));
    }

    /**
     * Reads the current bytes of a file, if they fit {@link CheckContext#MAX_FILE_BYTES}.
     *
     * @param file the file, one {@link #open(UUID)} listed
     * @return its bytes, or empty if it is larger than the limit or cannot be read
     * @throws NullPointerException if {@code file} is {@code null}
     */
    @NotNull
    public Optional<byte[]> read(@NotNull final AssetStore.Asset file) {
        Objects.requireNonNull(file, "file");
        if (file.size() > CheckContext.MAX_FILE_BYTES) {
            return Optional.empty();
        }
        try (InputStream input = this.blobs.open(file.hash())) {
            final byte[] bytes = input.readNBytes(CheckContext.MAX_FILE_BYTES + 1);
            return bytes.length > CheckContext.MAX_FILE_BYTES ? Optional.empty() : Optional.of(bytes);
        } catch (final IOException exception) {
            LOG.debug("A check could not read file {} of project {}", file.id(), file.projectId(), exception);
            return Optional.empty();
        }
    }

    /**
     * Returns the path of a folder from the top of the project, or empty if it or a folder above it restricts who
     * sees it or the chain is broken.
     *
     * @param folderId the folder, or {@code null} for the top
     * @param byId     every folder of the project, by id
     * @param places   the places already found, filled as folders are passed
     * @return the folder's path, empty text for the top; empty if not every member sees it
     */
    @NotNull
    private static Optional<String> place(@Nullable final UUID folderId,
                                          @NotNull final Map<UUID, FolderEntity> byId,
                                          @NotNull final Map<UUID, Optional<String>> places) {
        if (folderId == null) {
            return Optional.of("");
        }
        final Optional<String> known = places.get(folderId);
        if (known != null) {
            return known;
        }
        Optional<String> result = Optional.empty();
        String path = "";
        UUID current = folderId;
        int depth = 0;
        boolean open = true;
        while (current != null && open) {
            final FolderEntity folder = byId.get(current);
            open = folder != null && !folder.viewRestricted() && depth++ < byId.size();
            if (open) {
                path = path.isEmpty() ? folder.name() : folder.name() + "/" + path;
                current = folder.parentId();
            }
        }
        if (open) {
            result = Optional.of(path);
        }
        places.put(folderId, result);
        return result;
    }
}
