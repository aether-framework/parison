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

package de.splatgames.parison.server.content.live.parts;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;

import de.splatgames.parison.module.api.testing.Patience;
import de.splatgames.parison.server.ParisonServerApplication;
import de.splatgames.parison.server.common.web.ApiException;
import de.splatgames.parison.server.content.document.persistence.DocumentEntity;
import de.splatgames.parison.server.content.document.service.DocumentService;
import de.splatgames.parison.server.identity.account.persistence.UserEntity;
import de.splatgames.parison.server.identity.account.persistence.UserRepository;
import de.splatgames.parison.server.platform.modules.loading.ContributorFixture;
import de.splatgames.parison.server.testing.HttpTestClient;
import jakarta.persistence.EntityManager;
import jakarta.persistence.LockModeType;
import java.nio.file.Path;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executor;
import java.util.concurrent.TimeUnit;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Checks that a live edit waiting for the document's lock sees the locked row: a document deleted while the edit waited
 * is refused as missing, not as a failure.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@SpringBootTest(classes = ParisonServerApplication.class, webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("test")
final class LivePartsLockTest {

    /**
     * The directory with the jars of Translation and the contributor fixture.
     */
    private static final Path MODULES = ContributorFixture.modulesDirectory();

    /**
     * Runs each of the two sides on a thread of its own: on a machine with two cores the common pool has a single
     * thread, and the side that holds the lock would wait there for an edit that never starts.
     */
    private static final Executor OWN_THREAD = task -> Thread.ofPlatform().daemon().start(task);

    /**
     * The port the server under test listens on.
     */
    @LocalServerPort
    private int port;

    /**
     * Applies live edits.
     */
    @Autowired
    private DocumentService documents;

    /**
     * Finds the acting account.
     */
    @Autowired
    private UserRepository users;

    /**
     * Locks and deletes the document in a transaction of its own.
     */
    @Autowired
    private PlatformTransactionManager transactions;

    /**
     * Locks the row.
     */
    @Autowired
    private EntityManager entities;

    /**
     * Registers the directory of the fixture modules.
     *
     * @param registry the registry
     */
    @DynamicPropertySource
    static void modules(@NotNull final DynamicPropertyRegistry registry) {
        registry.add("parison.modules.directory", MODULES::toString);
    }

    @Test
    @DisplayName("a document deleted while a live edit waits for its lock is refused as missing")
    void deletedWhileWaiting() throws Exception {
        final String run = UUID.randomUUID().toString().substring(0, 6);
        final HttpTestClient olga = new HttpTestClient(this.port).loginAsAdministrator().createUser(this.port,
                "lock" + run);
        final String project = olga.send("POST", "/api/v1/projects", HttpTestClient.json(Map.of("name", "Lock")))
                .location();
        olga.send("PUT", project + "/modules/" + ContributorFixture.ID, null);
        final String canvas = olga.send("POST", project + "/documents", HttpTestClient.json(Map.of("module",
                ContributorFixture.ID, "type", "canvas", "name", "Map"))).location();
        final UUID projectId = UUID.fromString(project.substring(project.lastIndexOf('/') + 1));
        final UUID documentId = UUID.fromString(canvas.substring(canvas.lastIndexOf('/') + 1));
        final UserEntity user = this.users.findByUsername("lock" + run).orElseThrow();

        final CountDownLatch locked = new CountDownLatch(1);
        final CountDownLatch editing = new CountDownLatch(1);
        final TransactionTemplate transaction = new TransactionTemplate(this.transactions);
        final CompletableFuture<Void> holder = CompletableFuture.runAsync(() -> transaction.executeWithoutResult(
                status -> {
                    final DocumentEntity document = Objects.requireNonNull(this.entities.find(DocumentEntity.class,
                            documentId, LockModeType.PESSIMISTIC_WRITE));
                    locked.countDown();
                    await(editing);
                    this.entities.remove(document);
                }), OWN_THREAD);
        await(locked);
        final CompletableFuture<Throwable> edit = CompletableFuture.supplyAsync(() -> {
            editing.countDown();
            return catchThrowable(() -> this.documents.applyLive(projectId, documentId, user,
                    context -> Map.of()));
        }, OWN_THREAD);

        holder.get(Patience.seconds(10), TimeUnit.SECONDS);
        final Throwable refused = edit.get(Patience.seconds(10), TimeUnit.SECONDS);
        assertThat(refused).isInstanceOf(ApiException.class);
        assertThat(((ApiException) refused).status().value()).isEqualTo(404);
    }

    /**
     * Waits for a latch, at most ten seconds.
     *
     * @param latch the latch
     */
    private static void await(@NotNull final CountDownLatch latch) {
        try {
            if (!latch.await(Patience.seconds(10), TimeUnit.SECONDS)) {
                throw new IllegalStateException("The signal did not come within ten seconds");
            }
        } catch (final InterruptedException exception) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Interrupted while waiting", exception);
        }
    }
}
