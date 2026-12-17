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

package de.splatgames.parison.module.api.format;

import de.splatgames.aether.datafixers.api.DataVersion;
import de.splatgames.parison.module.api.LocalizedText;
import de.splatgames.parison.module.api.ModuleId;
import de.splatgames.parison.module.api.document.DocumentType;
import de.splatgames.parison.module.api.extension.IntegrationSpec;
import java.util.Objects;
import java.util.Optional;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * A format one module contributes to a document type of another module, attributed to the contributing module.
 *
 * <p>A module contributes a format with
 * {@link IntegrationSpec#contributeFormat(DocumentType, DataVersion, DocumentFormat)} from an integration with the
 * type's module, the <em>host</em>. Parison lists the format beside the host's own formats of the type, offers it in a
 * project's export settings and asks it to recognize files brought into a project, for as long as the contributing
 * module is installed and its integration accepted the format. In a project that does not use the contributing module
 * the format is not offered, and an export leaves it out.
 *
 * <h2>Contract</h2>
 * <ul>
 *   <li>The format reads and writes documents of {@link #type()} in the host's current data version, which is
 *       {@link #version()}: the contributing module was written for that version, and Parison refuses the
 *       contribution once the host's documents are in another one.</li>
 *   <li>Its {@linkplain DocumentFormat#name() name} differs from the names of the host's own formats of the type and
 *       of every other format contributed to it.</li>
 *   <li>What describes the format, its name, display name, description, shape, recognition and whether it can read,
 *       is asked once, when the contribution is made, and kept: {@link #name()}, {@link #displayName()},
 *       {@link #description()}, {@link #shape()}, {@link #recognition()} and {@link #canRead()} return what the format
 *       said then, so a format that fails later fails only where its code runs, while it writes or reads.</li>
 *   <li>While it writes, the {@link FormatContext} it receives reads only documents of the host's and of the
 *       contributing module's own types; other modules' documents give empty lists. Its
 *       {@link FormatContext#extensions()} are those of every module the project uses, as a host format's are.</li>
 *   <li>A failure while it writes is the contributing module's: the export leaves the format's files out, says so,
 *       and completes.</li>
 * </ul>
 *
 * <p>Instances are immutable and thread-safe when the format is. Two instances are equal only when they are the
 * same instance.
 *
 * @param <T> the Java type of the documents' content, the host's
 * @author Erik Pförtner
 * @since 0.1.0
 * @see IntegrationSpec#contributeFormat(DocumentType, DataVersion,
 *      DocumentFormat)
 */
public final class ContributedFormat<T> {

    /**
     * The host's document type the format writes.
     */
    @NotNull
    private final DocumentType<T> type;

    /**
     * The data version of the host's documents the format was written for.
     */
    @NotNull
    private final DataVersion version;

    /**
     * The module that contributes the format.
     */
    @NotNull
    private final ModuleId contributor;

    /**
     * The format.
     */
    @NotNull
    private final DocumentFormat<T> format;

    /**
     * The format's name, as it said when contributed.
     */
    @NotNull
    private final String name;

    /**
     * The format's display name with its translations, as it said when contributed.
     */
    @NotNull
    private final LocalizedText displayName;

    /**
     * The format's description with its translations, or {@code null} if it has none.
     */
    @Nullable
    private final LocalizedText description;

    /**
     * The format's shape, as it said when contributed.
     */
    @NotNull
    private final ExportShape shape;

    /**
     * The format's recognition, or {@code null} if it recognizes nothing.
     */
    @Nullable
    private final FileRecognition recognition;

    /**
     * Whether the format reads files back, as it said when contributed.
     */
    private final boolean canRead;

    /**
     * Creates a contributed format.
     *
     * @param type        the host's document type
     * @param version     the data version the format was written for
     * @param contributor the contributing module
     * @param format      the format
     * @param description the format's description, or {@code null}
     * @param recognition the format's recognition, or {@code null}
     */
    private ContributedFormat(@NotNull final DocumentType<T> type,
                              @NotNull final DataVersion version,
                              @NotNull final ModuleId contributor,
                              @NotNull final DocumentFormat<T> format,
                              @Nullable final LocalizedText description,
                              @Nullable final FileRecognition recognition) {
        this.type = type;
        this.version = version;
        this.contributor = contributor;
        this.format = format;
        this.name = Objects.requireNonNull(format.name(), "the format's name()");
        this.displayName = LocalizedText.of(Objects.requireNonNull(format.displayName(), "the format's displayName()"),
                Objects.requireNonNull(format.displayNameTranslations(), "the format's displayNameTranslations()"));
        this.description = description;
        this.shape = Objects.requireNonNull(format.shape(), "the format's shape()");
        this.recognition = recognition;
        this.canRead = format.canRead();
    }

    /**
     * Returns a contributed format, asking the format once for what describes it.
     *
     * <p>Parison creates these when it runs an integration; a host's tests create them to check how their export
     * settings present other modules' formats.
     *
     * @param <T>         the Java type of the documents' content
     * @param type        the host's document type
     * @param version     the data version of the host's documents the format was written for
     * @param contributor the contributing module, never the host
     * @param format      the format
     * @return the contributed format
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalArgumentException if {@code contributor} is the module that owns {@code type}, or the format
     *                                  fails or answers {@code null} when asked for its name, display name,
     *                                  translations, description, shape or recognition
     */
    @NotNull
    @Contract("_, _, _, _ -> new")
    public static <T> ContributedFormat<T> of(@NotNull final DocumentType<T> type,
                                              @NotNull final DataVersion version,
                                              @NotNull final ModuleId contributor,
                                              @NotNull final DocumentFormat<T> format) {
        Objects.requireNonNull(type, "type");
        Objects.requireNonNull(version, "version");
        Objects.requireNonNull(contributor, "contributor");
        Objects.requireNonNull(format, "format");
        if (contributor.equals(type.module())) {
            throw new IllegalArgumentException("The module " + contributor + " owns " + type.id()
                    + "; declare its formats with document(...).format(...) instead of contributing them");
        }
        try {
            final Optional<String> description = Objects.requireNonNull(format.description(),
                    "the format's description()");
            final LocalizedText described = description.isEmpty() ? null : LocalizedText.of(description.get(),
                    Objects.requireNonNull(format.descriptionTranslations(), "the format's descriptionTranslations()"));
            final Optional<FileRecognition> recognition = Objects.requireNonNull(format.recognition(),
                    "the format's recognition()");
            return new ContributedFormat<>(type, version, contributor, format, described, recognition.orElse(null));
        } catch (final RuntimeException | LinkageError failure) {
            throw new IllegalArgumentException("The format contributed by " + contributor + " to " + type.id()
                    + " failed while it was described: " + failure, failure);
        }
    }

    /**
     * Returns the host's document type the format writes.
     *
     * @return the type
     */
    @NotNull
    public DocumentType<T> type() {
        return this.type;
    }

    /**
     * Returns the data version of the host's documents the format was written for.
     *
     * @return the version
     */
    @NotNull
    public DataVersion version() {
        return this.version;
    }

    /**
     * Returns the module that contributes the format.
     *
     * @return its id
     */
    @NotNull
    public ModuleId contributor() {
        return this.contributor;
    }

    /**
     * Returns the format, whose code runs when it writes or reads.
     *
     * @return the format
     */
    @NotNull
    public DocumentFormat<T> format() {
        return this.format;
    }

    /**
     * Returns the format's name as it said when contributed.
     *
     * @return the name
     */
    @NotNull
    public String name() {
        return this.name;
    }

    /**
     * Returns the format's display name with its translations as it said when contributed.
     *
     * @return the display name
     */
    @NotNull
    public LocalizedText displayName() {
        return this.displayName;
    }

    /**
     * Returns the format's description with its translations as it said when contributed.
     *
     * @return the description, or empty if it has none
     */
    @NotNull
    public Optional<LocalizedText> description() {
        return Optional.ofNullable(this.description);
    }

    /**
     * Returns the format's shape as it said when contributed.
     *
     * @return the shape
     */
    @NotNull
    public ExportShape shape() {
        return this.shape;
    }

    /**
     * Returns the format's recognition as it said when contributed.
     *
     * @return the recognition, or empty if the format recognizes nothing
     */
    @NotNull
    public Optional<FileRecognition> recognition() {
        return Optional.ofNullable(this.recognition);
    }

    /**
     * Tells whether the format reads files back, as it said when contributed.
     *
     * @return {@code true} if it reads
     */
    public boolean canRead() {
        return this.canRead;
    }

    /**
     * Returns the id that names the contribution in reports, such as the list of what an export left out.
     *
     * @return {@code <host module>/<type>/<format>}, for example {@code acme.maps/map/npc-roster}
     */
    @NotNull
    @Contract(pure = true)
    public String id() {
        return this.type.module().value() + "/" + this.type.name() + "/" + this.name;
    }

    /**
     * Describes the contribution by its id and contributor.
     *
     * @return for example {@code ContributedFormat[acme.maps/map/npc-roster by acme.npc]}
     */
    @NotNull
    @Override
    public String toString() {
        return "ContributedFormat[" + this.id() + " by " + this.contributor + "]";
    }
}
