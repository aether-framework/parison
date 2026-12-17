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

package de.splatgames.parison.server.content.document.guard;

import de.splatgames.parison.module.api.reference.AssetRef;
import de.splatgames.parison.server.common.web.ApiException;
import de.splatgames.parison.server.content.asset.dto.AssetViews;
import de.splatgames.parison.server.content.asset.service.AssetService;
import de.splatgames.parison.server.content.document.guard.lingo.LingoModule;
import de.splatgames.parison.server.content.document.persistence.DocumentEntity;
import de.splatgames.parison.server.content.document.service.DocumentService;
import de.splatgames.parison.server.content.document.web.v1.ChaosRun;
import de.splatgames.parison.server.content.folder.dto.FolderViews;
import de.splatgames.parison.server.content.folder.service.FolderService;
import de.splatgames.parison.server.content.reference.dto.ReferenceViews;
import de.splatgames.parison.server.identity.account.persistence.UserEntity;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.TreeSet;
import java.util.UUID;
import java.util.stream.Collectors;
import java.util.stream.LongStream;
import javax.imageio.ImageIO;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.beans.factory.annotation.Autowired;

/**
 * The answers about files and paths never name or count documents of a module hidden from the caller: which
 * documents use a file, the refusal to delete a file in use, the warning that a replaced image changed its size, and
 * the list of paths beyond the export limits.
 *
 * <p>Property: over random numbers of hidden tables that show a file, random tables beyond the path limits and random
 * names, the translator whose access leaves the module out sees none of them in any of these answers, while the
 * owner sees every one; a file in use stays in use for her, so hiding never lets her delete what others need.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class HiddenModuleMessagesTest extends LingoServer {

    /**
     * The document service.
     */
    @Autowired
    private DocumentService documents;

    /**
     * The file service.
     */
    @Autowired
    private AssetService assets;

    /**
     * The folder service.
     */
    @Autowired
    private FolderService folders;

    /**
     * Creates the test class.
     */
    HiddenModuleMessagesTest() {
        // JUnit instantiates it.
    }

    /**
     * Returns the seeds.
     *
     * @return the seeds of this run
     */
    @NotNull
    static LongStream seeds() {
        return ChaosRun.seeds(3, 7, 19, 31, 47, 53, 67, 79, 83);
    }

    @ParameterizedTest(name = "seed {0}")
    @MethodSource("seeds")
    @DisplayName("file uses, file-in-use refusals, size changes and path violations leave hidden modules out")
    void hiddenModulesStayHidden(final long seed) {
        this.start();
        final ChaosRun run = new ChaosRun("hidden module messages", seed);
        final UserEntity olga = this.olga();
        final UserEntity aiko = this.aiko();
        this.folders.setLimits(this.projectId, true, true, olga);
        final UUID image = this.assets.upload(this.projectId, null, incoming("image.png", 8, 8), olga).id();
        final UUID deep = this.folders.create(this.projectId, null, "F".repeat(100), olga).id();
        final Set<String> using = new TreeSet<>();
        final int users = 1 + run.below(4);
        for (int index = 0; index < users; index++) {
            final String name = "Secret " + run.below(1000) + "-" + index;
            final DocumentEntity created = this.documents.create(this.projectId, LingoModule.ID.value(), "table", name,
                    olga);
            this.documents.replace(this.projectId, created.id(), content(new LingoModule.Table("T", List.of(),
                    Optional.of(AssetRef.of(image)))), 1, created.version(), olga);
            using.add(name);
        }
        final Set<UUID> beyond = new TreeSet<>();
        final int beyondCount = 1 + run.below(3);
        for (int index = 0; index < beyondCount; index++) {
            beyond.add(this.documents.create(this.projectId, LingoModule.ID.value(), "table", ("Hidden" + index
                    + "-").repeat(20).substring(0, 100), deep, olga).id());
        }
        run.step(users + " tables use the file, " + beyondCount + " are beyond the limits");
        this.module("NONE");

        run.require(this.usedBy(aiko, image).isEmpty(), () -> "the file's users name hidden documents");
        run.require(this.usedBy(olga, image).size() == users, () -> "the owner does not see every user");

        final ApiException inUse = this.deleteRefused(aiko, image);
        run.require(inUse.status().value() == 409, () -> "a file hidden documents use was deletable: " + inUse);
        final String told = inUse.getMessage() + " " + inUse.properties();
        for (final String name : using) {
            run.require(!told.contains(name), () -> "the refusal names the hidden " + name + ": " + told);
        }
        run.require(this.documentsOf(inUse).isEmpty(), () -> "the refusal lists hidden documents: " + told);
        final ApiException ownersRefusal = this.deleteRefused(olga, image);
        run.require(this.documentsOf(ownersRefusal).size() == users, () -> "the owner's refusal misses users: "
                + ownersRefusal.properties());

        final long version = this.version(olga, image);
        final ReferenceViews.SizeChange hers = this.assets.replace(this.projectId, image, incoming("new.png", 16, 8),
                version, aiko).sizeChange();
        run.require(hers == null || hers.documents().isEmpty(), () -> "the size change names hidden documents: "
                + hers);
        final ReferenceViews.SizeChange his = this.assets.replace(this.projectId, image, incoming("new.png", 8, 8),
                version + 1, olga).sizeChange();
        run.require(his != null && his.documents().size() == users, () -> "the owner's size change misses users: "
                + his);

        final List<FolderViews.Violation> seen = this.folders.violations(this.projectId, aiko);
        run.require(seen.stream().noneMatch(violation -> beyond.contains(violation.id())), () -> "the violations "
                + "name hidden documents: " + seen);
        run.require(seen.stream().noneMatch(violation -> violation.name().startsWith("Hidden")), () -> "the "
                + "violations name hidden documents: " + seen);
        final Set<UUID> ownersViolations = this.folders.violations(this.projectId, olga).stream()
                .map(FolderViews.Violation::id).collect(Collectors.toSet());
        run.require(ownersViolations.containsAll(beyond), () -> "the owner does not see every violation");
    }

    /**
     * Lists the documents a person sees that use a file.
     *
     * @param user the person
     * @param file the file
     * @return the documents' ids
     */
    @NotNull
    private List<UUID> usedBy(@NotNull final UserEntity user, @NotNull final UUID file) {
        return this.assets.list(this.projectId, user).stream().filter(asset -> asset.id().equals(file))
                .findFirst().map(AssetViews.Asset::usedBy).orElseThrow();
    }

    /**
     * Returns a file's version as the owner reads it.
     *
     * @param user the owner
     * @param file the file
     * @return the version
     */
    private long version(@NotNull final UserEntity user, @NotNull final UUID file) {
        return this.assets.list(this.projectId, user).stream().filter(asset -> asset.id().equals(file))
                .findFirst().orElseThrow().version();
    }

    /**
     * Tries to delete a file and returns the refusal.
     *
     * @param user who deletes
     * @param file the file
     * @return the refusal
     */
    @NotNull
    private ApiException deleteRefused(@NotNull final UserEntity user, @NotNull final UUID file) {
        try {
            this.folders.deleteFile(this.projectId, file, this.version(this.olga(), file), false, user);
        } catch (final ApiException refusal) {
            return refusal;
        }
        throw new AssertionError("deleting the file was not refused");
    }

    /**
     * Lists the documents a file-in-use refusal names.
     *
     * @param refusal the refusal
     * @return the documents
     */
    @NotNull
    private List<ReferenceViews.User> documentsOf(@NotNull final ApiException refusal) {
        final List<ReferenceViews.User> named = new ArrayList<>();
        final Object files = refusal.properties().get("files");
        if (files instanceof final List<?> list) {
            for (final Object entry : list) {
                named.addAll(((ReferenceViews.InUse) entry).documents());
            }
        }
        return named;
    }

    /**
     * Describes a PNG file.
     *
     * @param name   its name
     * @param width  its width
     * @param height its height
     * @return the file
     */
    @NotNull
    private static AssetService.Incoming incoming(@NotNull final String name, final int width, final int height) {
        final BufferedImage image = new BufferedImage(width, height, BufferedImage.TYPE_INT_ARGB);
        for (int y = 0; y < height; y++) {
            for (int x = 0; x < width; x++) {
                image.setRGB(x, y, 0xff000000 | ((x * 16) << 16) | ((y * 16) << 8));
            }
        }
        final ByteArrayOutputStream out = new ByteArrayOutputStream();
        try {
            ImageIO.write(image, "png", out);
        } catch (final IOException exception) {
            throw new UncheckedIOException(exception);
        }
        final byte[] bytes = out.toByteArray();
        return new AssetService.Incoming(name, () -> new ByteArrayInputStream(bytes));
    }
}
