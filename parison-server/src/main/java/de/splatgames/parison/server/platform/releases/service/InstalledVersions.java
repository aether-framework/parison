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

package de.splatgames.parison.server.platform.releases.service;

import de.splatgames.parison.module.api.version.SemanticVersion;
import de.splatgames.parison.server.common.json.JsonText;
import de.splatgames.parison.server.platform.releases.persistence.ReleaseStore;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;
import java.util.stream.Collectors;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.JsonNodeFactory;
import tools.jackson.databind.node.ObjectNode;

/**
 * Remembers which version of each owner the server runs, since when, and what ran before, across restarts.
 *
 * <p>When the server is ready, every owner it runs is compared with what the server recorded at the start before:
 * <ul>
 *   <li>an owner never run before is recorded as {@link ChangeKind#INSTALLED}, since now;</li>
 *   <li>an owner whose version differs is recorded as {@link ChangeKind#UPDATED} or {@link ChangeKind#DOWNGRADED},
 *       since now, with the version and the data versions it had before;</li>
 *   <li>an owner that ran at the start before and runs no more is a {@link ChangeKind#REMOVED} change; its row is
 *       kept.</li>
 * </ul>
 * The time is the server's clock at the start that saw the version, never a file's modification time, which a copy
 * may keep or reset. The changes of the current start are kept in memory for {@link #changes()}.
 *
 * <p>The component is thread-safe: the changes are written once, before the server takes requests, and read after.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see ReleaseStore
 */
@Component
public class InstalledVersions {

    /**
     * The owners the server runs.
     */
    @NotNull
    private final ReleaseOwners owners;

    /**
     * Stores the versions.
     */
    @NotNull
    private final ReleaseStore store;

    /**
     * Tells the time of the start.
     */
    @NotNull
    private final Clock clock;

    /**
     * The changes of the current start, set once when the server is ready.
     */
    @NotNull
    private volatile List<Change> changes = List.of();

    /**
     * When the current start recorded the versions, or {@code null} before.
     */
    @Nullable
    private volatile Instant startedAt;

    /**
     * Creates the component.
     *
     * @param owners the owners the server runs
     * @param store  stores the versions
     * @param clock  tells the time of the start
     * @throws NullPointerException if an argument is {@code null}
     */
    public InstalledVersions(@NotNull final ReleaseOwners owners,
                             @NotNull final ReleaseStore store,
                             @NotNull final Clock clock) {
        this.owners = Objects.requireNonNull(owners, "owners");
        this.store = Objects.requireNonNull(store, "store");
        this.clock = Objects.requireNonNull(clock, "clock");
    }

    /**
     * Records the versions of the owners once the server is ready, and what changed since the start before: an owner
     * that was missing at the start before and runs again counts as installed, in whatever version it comes back.
     */
    @EventListener(ApplicationReadyEvent.class)
    @Transactional
    public void record() {
        final Instant now = this.clock.instant();
        final Map<String, ReleaseStore.OwnerRow> before = new LinkedHashMap<>();
        this.store.owners().forEach(row -> before.put(row.owner(), row));
        final Instant previousStart = before.values().stream().map(ReleaseStore.OwnerRow::seenAt)
                .max(Comparator.naturalOrder()).orElse(null);
        final List<Change> found = new ArrayList<>();
        for (final ReleaseOwner owner : this.owners.all()) {
            final String version = owner.version().toString();
            final String data = write(owner.dataVersions());
            final ReleaseStore.OwnerRow row = before.get(owner.id());
            if (row == null) {
                this.store.insertOwner(new ReleaseStore.OwnerRow(owner.id(), version, now, null, data, null, now));
                found.add(new Change(owner.id(), null, version, ChangeKind.INSTALLED));
            } else if (!row.version().equals(version)) {
                this.store.updateOwner(new ReleaseStore.OwnerRow(owner.id(), version, now, row.version(), data,
                        row.dataVersions(), now));
                found.add(new Change(owner.id(), row.version(), version, downgrade(row.version(), owner.version())
                        ? ChangeKind.DOWNGRADED : ChangeKind.UPDATED));
            } else {
                if (previousStart != null && row.seenAt().isBefore(previousStart)) {
                    // Missing at the start before and back in the same version: put back, so installed again.
                    found.add(new Change(owner.id(), null, version, ChangeKind.INSTALLED));
                }
                this.store.updateOwner(new ReleaseStore.OwnerRow(owner.id(), version, row.since(),
                        row.previousVersion(), data, row.previousDataVersions(), now));
            }
        }
        final Set<String> running = this.owners.all().stream().map(ReleaseOwner::id).collect(Collectors.toSet());
        for (final ReleaseStore.OwnerRow row : before.values()) {
            if (!running.contains(row.owner()) && row.seenAt().equals(previousStart)) {
                found.add(new Change(row.owner(), row.version(), null, ChangeKind.REMOVED));
            }
        }
        this.changes = List.copyOf(found);
        this.startedAt = now;
    }

    /**
     * Returns what changed at the current start.
     *
     * @return the changes, Parison and the running modules in their order first, removed modules after
     */
    @NotNull
    @Unmodifiable
    public List<Change> changes() {
        return this.changes;
    }

    /**
     * Returns when the current start recorded the versions.
     *
     * @return the time, or empty before the server was ready
     */
    @NotNull
    public Optional<Instant> startedAt() {
        return Optional.ofNullable(this.startedAt);
    }

    /**
     * Returns the stored state of every owner the server has run.
     *
     * @return the rows by owner
     */
    @NotNull
    @Unmodifiable
    public Map<String, ReleaseStore.OwnerRow> rows() {
        final Map<String, ReleaseStore.OwnerRow> rows = new LinkedHashMap<>();
        this.store.owners().forEach(row -> rows.put(row.owner(), row));
        return Collections.unmodifiableMap(rows);
    }

    /**
     * Writes data versions as a compact JSON object.
     *
     * @param versions the data version by document type name
     * @return the JSON text, keys sorted
     */
    @NotNull
    static String write(@NotNull final Map<String, Integer> versions) {
        final ObjectNode object = JsonNodeFactory.instance.objectNode();
        new TreeMap<>(versions).forEach(object::put);
        return JsonText.write(object);
    }

    /**
     * Reads stored data versions.
     *
     * @param text the compact JSON object, or {@code null}
     * @return the data version by document type name; empty for {@code null} or anything but an object of numbers
     */
    @NotNull
    @Unmodifiable
    static Map<String, Integer> read(@Nullable final String text) {
        if (text == null) {
            return Map.of();
        }
        final JsonNode tree = JsonText.read(text);
        final Map<String, Integer> versions = new TreeMap<>();
        if (tree.isObject()) {
            for (final Map.Entry<String, JsonNode> entry : tree.properties()) {
                if (entry.getValue().isInt()) {
                    versions.put(entry.getKey(), entry.getValue().intValue());
                }
            }
        }
        return Map.copyOf(versions);
    }

    /**
     * Tells whether a version went down.
     *
     * @param before the stored version text
     * @param now    the running version
     * @return {@code true} if the stored text is a higher semantic version
     */
    private static boolean downgrade(@NotNull final String before, @NotNull final SemanticVersion now) {
        try {
            return SemanticVersion.parse(before).compareTo(now) > 0;
        } catch (final IllegalArgumentException exception) {
            return false;
        }
    }

    /**
     * What happened to an owner at the current start.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public enum ChangeKind {

        /**
         * The server runs the owner for the first time.
         */
        INSTALLED,

        /**
         * The owner runs in a higher version than before.
         */
        UPDATED,

        /**
         * The owner runs in a lower version than before.
         */
        DOWNGRADED,

        /**
         * The owner ran at the start before and runs no more: its jar was removed, or it failed to load.
         */
        REMOVED
    }

    /**
     * One change of the current start.
     *
     * @param owner {@value ReleaseOwner#SHELL} or a module id
     * @param from  the version before, or {@code null} for an owner run for the first time
     * @param to    the version now, or {@code null} for a removed owner
     * @param kind  what happened
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record Change(@NotNull String owner, @Nullable String from, @Nullable String to, @NotNull ChangeKind kind) {
    }
}
