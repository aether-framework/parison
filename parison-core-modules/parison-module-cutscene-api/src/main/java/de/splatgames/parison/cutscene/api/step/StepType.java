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

package de.splatgames.parison.cutscene.api.step;

import de.splatgames.aether.datafixers.api.DataVersion;
import de.splatgames.aether.datafixers.api.bootstrap.DataFixerBootstrap;
import de.splatgames.aether.datafixers.api.codec.Codec;
import de.splatgames.parison.module.api.data.DataFixers;
import de.splatgames.parison.module.api.payload.ContributedPayload;
import de.splatgames.parison.module.api.payload.PayloadDefinition;
import de.splatgames.parison.module.api.payload.PayloadType;
import java.util.Objects;
import java.util.Optional;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * How one kind of step is stored: its name, the version of its data, and the Java type it is read as.
 *
 * <p>A module keeps one constant per kind of step. The kind itself ({@link StepKind}) and every export that reads the
 * step use it. Nothing else declares how the step is stored:
 *
 * {@snippet lang=java :
 * static final StepType<GiveItem> TYPE = StepType.of(PayloadType.of(AcmeModule.ID, "give-item"), 1, GiveItem.class);
 * }
 *
 * <h2>Records</h2>
 * A record is the usual form. Its components are the stored fields, under the names form fields have: {@code item} is
 * stored as {@code item}, and {@code durationMs} as {@code duration_ms}. Records inside the record follow the same
 * rule, unless they bring their own codec. A field the record does not name is lost when the step is made anew with
 * {@link #step(Object)}, so a module that reads data of a newer version of itself keeps such fields with a codec of its
 * own.
 *
 * <h2>Versions</h2>
 * The version begins at 1. It rises when steps that are stored already would be read wrongly or not at all, as after
 * renaming a component; {@link #withFixes(DataFixerBootstrap)} then brings old steps up to date. A new {@code Optional}
 * component needs no new version.
 *
 * <p>Instances are immutable and thread-safe.
 *
 * @param <D> what the step's data is read as
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class StepType<D> {

    /**
     * The payload type.
     */
    @NotNull
    private final PayloadType payload;

    /**
     * The current version of the data.
     */
    @NotNull
    private final DataVersion version;

    /**
     * The codec.
     */
    @NotNull
    private final Codec<D> codec;

    /**
     * The record whose components are the stored fields, or {@code null} if a codec was given.
     */
    @Nullable
    private final Class<?> data;

    /**
     * Brings older data up to date, or {@code null} if nothing says how.
     */
    @Nullable
    private final DataFixerBootstrap fixes;

    /**
     * Creates a type.
     *
     * @param payload the payload type
     * @param version the current version of the data
     * @param codec   the codec
     * @param data    the record, or {@code null}
     * @param fixes   brings older data up to date, or {@code null}
     */
    private StepType(@NotNull final PayloadType payload, @NotNull final DataVersion version,
                     @NotNull final Codec<D> codec, @Nullable final Class<?> data,
                     @Nullable final DataFixerBootstrap fixes) {
        this.payload = Objects.requireNonNull(payload, "payload");
        this.version = version;
        this.codec = Objects.requireNonNull(codec, "codec");
        this.data = data;
        this.fixes = fixes;
    }

    /**
     * Returns the type of a step whose data is a record.
     *
     * @param <R>     the record
     * @param payload the name, under the id of the module that brings the step
     * @param version the current version of the data; 1 for a new kind
     * @param data    the record, which {@link de.splatgames.parison.module.api.data.RecordCodecs} can read; it is
     *                public, and so is a class around it
     * @return the type
     * @throws NullPointerException     if an argument is {@code null}
     * @throws IllegalArgumentException if the version is less than 1, a component has a type that cannot be stored, two
     *                                  components are stored under one name, or the record is not public
     */
    @NotNull
    @Contract("_, _, _ -> new")
    public static <R extends Record> StepType<R> of(@NotNull final PayloadType payload, final int version,
                                                    @NotNull final Class<R> data) {
        return new StepType<>(payload, version(version), StoredNames.codec(Objects.requireNonNull(data, "data")), data,
                null);
    }

    /**
     * Returns the type of a step whose data has its own codec.
     *
     * @param <D>     what the data is read as
     * @param payload the name, under the id of the module that brings the step
     * @param version the current version of the data; 1 for a new kind
     * @param codec   reads and writes the data, a JSON object
     * @return the type
     * @throws NullPointerException     if an argument is {@code null}
     * @throws IllegalArgumentException if the version is less than 1
     */
    @NotNull
    @Contract("_, _, _ -> new")
    public static <D> StepType<D> of(@NotNull final PayloadType payload, final int version,
                                     @NotNull final Codec<D> codec) {
        return new StepType<>(payload, version(version), codec, null, null);
    }

    /**
     * Checks a version.
     *
     * @param version the version
     * @return the version
     * @throws IllegalArgumentException if it is less than 1
     */
    @NotNull
    private static DataVersion version(final int version) {
        if (version < 1) {
            throw new IllegalArgumentException("The version of a step's data begins at 1, not at " + version);
        }
        return new DataVersion(version);
    }

    /**
     * Returns this type with a way from older data to the current version.
     *
     * @param older the schemas and fixes, as for {@link de.splatgames.parison.module.api.ModuleSpec#payload};
     *              {@link de.splatgames.parison.module.api.data.DataFixers#none(DataVersion)} if no step of an older
     *              version was ever stored
     * @return the copy
     * @throws NullPointerException if {@code older} is {@code null}
     */
    @NotNull
    @Contract("_ -> new")
    public StepType<D> withFixes(@NotNull final DataFixerBootstrap older) {
        return new StepType<>(this.payload, this.version, this.codec, this.data,
                Objects.requireNonNull(older, "older"));
    }

    /**
     * Returns the name the data is stored under.
     *
     * @return the payload type
     */
    @NotNull
    public PayloadType payload() {
        return this.payload;
    }

    /**
     * Returns the current version of the data.
     *
     * @return the version
     */
    @NotNull
    public DataVersion version() {
        return this.version;
    }

    /**
     * Returns the codec.
     *
     * @return the codec
     */
    @NotNull
    public Codec<D> codec() {
        return this.codec;
    }

    /**
     * Returns what a step of this kind holds.
     *
     * @param data the data
     * @return the payload, for {@link de.splatgames.parison.cutscene.api.scene.SceneStep}
     * @throws NullPointerException     if {@code data} is {@code null}
     * @throws IllegalArgumentException if the codec cannot write the data
     */
    @NotNull
    public ContributedPayload step(@NotNull final D data) {
        return ContributedPayload.of(this.payload, this.version, this.codec, Objects.requireNonNull(data, "data"));
    }

    /**
     * Reads the data of a step.
     *
     * <p>A codec or a constructor that throws means that the data is malformed, so one bad step cannot stop a scene
     * from opening.
     *
     * @param step the payload of any step
     * @return the data, or empty if the step is of another kind, of another version or malformed
     * @throws NullPointerException if {@code step} is {@code null}
     */
    @NotNull
    public Optional<D> read(@NotNull final ContributedPayload step) {
        if (!Objects.requireNonNull(step, "step").type().equals(this.payload)) {
            return Optional.empty();
        }
        try {
            return step.read(this.version, this.codec);
        } catch (final RuntimeException malformed) {
            return Optional.empty();
        }
    }

    /**
     * Returns the record whose components are the stored fields.
     *
     * @return the record, or empty if a codec was given
     */
    @NotNull
    Optional<Class<?>> data() {
        return Optional.ofNullable(this.data);
    }

    /**
     * Returns how Parison reads and repairs the data.
     *
     * @return the declaration, or empty if the version is not 1 and nothing says how older data becomes this one
     */
    @NotNull
    Optional<PayloadDefinition> declaration() {
        final DataFixerBootstrap older = this.fixes == null && this.version.getVersion() == 1
                ? DataFixers.none(this.version) : this.fixes;
        return Optional.ofNullable(older)
                .map(bootstrap -> PayloadDefinition.of(this.payload, this.version, bootstrap, this.codec));
    }

    /**
     * Returns the name.
     *
     * @return the payload type's id
     */
    @NotNull
    @Override
    public String toString() {
        return this.payload.id();
    }
}
