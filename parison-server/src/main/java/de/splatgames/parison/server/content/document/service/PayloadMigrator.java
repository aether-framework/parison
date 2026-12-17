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

package de.splatgames.parison.server.content.document.service;

import de.splatgames.aether.datafixers.api.dynamic.Dynamic;
import de.splatgames.aether.datafixers.api.dynamic.TaggedDynamic;
import de.splatgames.aether.datafixers.core.AetherDataFixer;
import de.splatgames.aether.datafixers.core.bootstrap.DataFixerRuntimeFactory;
import de.splatgames.parison.module.api.ModuleId;
import de.splatgames.parison.module.api.data.JsonNodeOps;
import de.splatgames.parison.module.api.payload.ContributedPayload;
import de.splatgames.parison.module.api.payload.PayloadDefinition;
import de.splatgames.parison.module.api.payload.PayloadType;
import de.splatgames.parison.module.api.payload.internal.PayloadMigration;
import de.splatgames.parison.server.platform.modules.loading.ModuleRegistry;
import java.util.HashMap;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Predicate;
import java.util.function.Supplier;
import java.util.function.UnaryOperator;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;

/**
 * Brings the payloads other modules keep inside a document to their contributors' current data versions, while the
 * document's module decodes it.
 *
 * <p>A payload is migrated only where the host's codec decodes it with
 * {@link ContributedPayload#CODEC}: {@link #during(Predicate, Object, Supplier)} runs a decoding with
 * {@link PayloadMigration} in place, so each payload the codec reads is passed to its contributor's fixes and the
 * host's codec encodes the result. Nothing in a document is treated as a payload by its shape alone, and a value that
 * does not decode as one is left as it is, its inside included.
 *
 * <p>A payload is migrated when its contributor is active on the server, enabled in the document's project, and
 * declares a newer data version. It stays exactly as it is when the contributor is not installed, turned off in the
 * project, or older than the payload, and when a fix fails; the failure is logged against the contributor and nothing
 * else is affected.
 *
 * <p>The component is thread-safe; the data fixer of each payload type is built once, on its first migration.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Component
public class PayloadMigrator {

    /**
     * Logs payloads whose fixes failed.
     */
    private static final Logger LOG = LoggerFactory.getLogger(PayloadMigrator.class);

    /**
     * Builds data fixers.
     */
    private static final DataFixerRuntimeFactory FACTORY = new DataFixerRuntimeFactory();

    /**
     * The modules of the server, whose payload types migrate.
     */
    @NotNull
    private final ModuleRegistry registry;

    /**
     * The data fixer of every payload type migrated so far, built from its contributor's bootstrap on first use.
     */
    @NotNull
    private final Map<PayloadType, AetherDataFixer> fixers = new ConcurrentHashMap<>();

    /**
     * Creates the migrator.
     *
     * @param registry the modules of the server
     * @throws NullPointerException if {@code registry} is {@code null}
     */
    public PayloadMigrator(@NotNull final ModuleRegistry registry) {
        this.registry = Objects.requireNonNull(registry, "registry");
    }

    /**
     * Runs work, typically decoding and encoding a document with its module's codec, with the payloads it decodes
     * migrated.
     *
     * @param <R>      the result type
     * @param enabled  tells whether a module is enabled in the document's project; asked at most once per module
     * @param document what the content belongs to, for the log
     * @param work     the work
     * @return what the work returns
     * @throws NullPointerException if an argument is {@code null}
     */
    @Nullable
    public <R> R during(@NotNull final Predicate<ModuleId> enabled,
                        @NotNull final Object document,
                        @NotNull final Supplier<R> work) {
        Objects.requireNonNull(enabled, "enabled");
        Objects.requireNonNull(document, "document");
        Objects.requireNonNull(work, "work");
        final Map<ModuleId, Boolean> known = new HashMap<>();
        final UnaryOperator<ContributedPayload> migration = payload -> this.migrated(payload,
                module -> known.computeIfAbsent(module, enabled::test), document);
        return PayloadMigration.during(migration, work);
    }

    /**
     * Brings one payload to its contributor's current data version in memory, whether or not a project uses the
     * contributor, as the reference index reads it; nothing is stored.
     *
     * @param payload  the payload as stored
     * @param document what the payload belongs to, for the log
     * @return the migrated payload, or {@code payload} itself when its contributor is not installed, is not older, or
     *         its fixes fail
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    public ContributedPayload current(@NotNull final ContributedPayload payload, @NotNull final Object document) {
        Objects.requireNonNull(payload, "payload");
        Objects.requireNonNull(document, "document");
        return this.migrated(payload, module -> true, document);
    }

    /**
     * Migrates one payload, containing its contributor's failure.
     *
     * @param payload  the payload
     * @param enabled  tells whether a module is enabled in the project
     * @param document what the content belongs to, for the log
     * @return the migrated payload, or {@code payload} itself when it stays as it is
     */
    @NotNull
    private ContributedPayload migrated(@NotNull final ContributedPayload payload,
                                        @NotNull final Predicate<ModuleId> enabled,
                                        @NotNull final Object document) {
        final Optional<PayloadDefinition> found = this.registry.payload(payload.type());
        if (found.isEmpty() || payload.version().compareTo(found.get().current()) >= 0
                || !enabled.test(payload.type().module())) {
            return payload;
        }
        final PayloadDefinition definition = found.get();
        try {
            final AetherDataFixer fixer = this.fixers.computeIfAbsent(definition.type(),
                    type -> FACTORY.create(definition.current(), definition.bootstrap()));
            final TaggedDynamic updated = fixer.update(new TaggedDynamic(definition.type().typeReference(),
                    new Dynamic<>(JsonNodeOps.INSTANCE, payload.data())), payload.version(), definition.current());
            return payload.withData(definition.current(), (JsonNode) updated.value().value());
        } catch (final RuntimeException | LinkageError failure) {
            LOG.warn("Migrating a payload of type {} in {} from data version {} to {} failed in the module {}; the "
                    + "payload is kept as it is", payload.type(), document, payload.version().getVersion(),
                    definition.current().getVersion(), payload.type().module(), failure);
            return payload;
        }
    }
}
