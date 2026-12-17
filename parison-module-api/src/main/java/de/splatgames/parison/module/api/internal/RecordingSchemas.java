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

package de.splatgames.parison.module.api.internal;

import de.splatgames.aether.datafixers.api.DataVersion;
import de.splatgames.aether.datafixers.api.schema.Schema;
import de.splatgames.aether.datafixers.api.schema.SchemaRegistry;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.TreeMap;
import java.util.stream.Stream;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * Collects the schemas a bootstrap registers, to check them without building a data fixer.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class RecordingSchemas implements SchemaRegistry {

    /**
     * The registered schemas by version, in version order.
     */
    @NotNull
    private final TreeMap<DataVersion, Schema> schemas = new TreeMap<>();

    /**
     * Creates an empty registry.
     */
    RecordingSchemas() {
    }

    /**
     * Records a schema under its own version.
     *
     * @param schema the schema
     */
    @Override
    public void register(@NotNull final Schema schema) {
        this.schemas.put(schema.version(), schema);
    }

    /**
     * Records a schema under the given version.
     *
     * @param version the version
     * @param schema  the schema
     */
    @Override
    public void register(@NotNull final DataVersion version, @NotNull final Schema schema) {
        this.schemas.put(version, schema);
    }

    /**
     * Returns the schema of a version.
     *
     * @param version the version
     * @return the schema, or {@code null} if none is registered
     */
    @Nullable
    @Override
    public Schema get(@NotNull final DataVersion version) {
        return this.schemas.get(version);
    }

    /**
     * Returns the schema of a version.
     *
     * @param version the version
     * @return the schema
     * @throws IllegalStateException if none is registered
     */
    @NotNull
    @Override
    public Schema require(@NotNull final DataVersion version) {
        final Schema schema = this.schemas.get(version);
        if (schema == null) {
            throw new IllegalStateException("No schema for version " + version.getVersion());
        }
        return schema;
    }

    /**
     * Tells whether no schema is registered.
     *
     * @return {@code true} if the registry is empty
     */
    @Override
    public boolean isEmpty() {
        return this.schemas.isEmpty();
    }

    /**
     * Returns the schema of the highest version.
     *
     * @return the latest schema
     * @throws IllegalStateException if the registry is empty
     */
    @NotNull
    @Override
    public Schema latest() {
        if (this.schemas.isEmpty()) {
            throw new IllegalStateException("No schema registered");
        }
        return this.schemas.lastEntry().getValue();
    }

    /**
     * Returns the schemas in version order.
     *
     * @return the schemas
     */
    @NotNull
    @Override
    public Stream<Schema> stream() {
        return List.copyOf(this.schemas.values()).stream();
    }

    /**
     * Returns the registered versions.
     *
     * @return the versions in ascending order
     */
    @NotNull
    @Override
    public Set<DataVersion> versions() {
        return Collections.unmodifiableSet(new LinkedHashSet<>(this.schemas.keySet()));
    }

    /**
     * Lists the registered version numbers for a message.
     *
     * @return for example {@code [1, 2]}, or {@code none}
     */
    @NotNull
    String versionList() {
        if (this.schemas.isEmpty()) {
            return "none";
        }
        return this.schemas.keySet().stream().map(version -> Integer.toString(version.getVersion())).toList()
                .toString();
    }
}
