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

import de.splatgames.parison.module.api.activity.ActivitySpec;
import de.splatgames.parison.module.api.document.DocumentType;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import org.jetbrains.annotations.NotNull;

/**
 * Records the declaration of one activity; {@link ModuleRecorder#check(Class, ModuleRecorder.Factory)} checks it
 * with the module.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class ActivityRecorder implements ActivitySpec {

    /**
     * The activity id as given.
     */
    @NotNull
    final String id;

    /**
     * The module recorder, to reject calls after {@code define}.
     */
    @NotNull
    private final ModuleRecorder owner;

    /**
     * Every declared display name and translation of it.
     */
    @NotNull
    final Texts names = new Texts();

    /**
     * Every declared description and translation of it.
     */
    @NotNull
    final Texts descriptions = new Texts();

    /**
     * Every declared area, in declaration order, repeats included.
     */
    @NotNull
    final List<DocumentType<?>> areas = new ArrayList<>();

    /**
     * Whether the activity is done in one language at a time.
     */
    boolean perLanguage;

    /**
     * Whether the activity is done in the project's source language.
     */
    boolean inSourceLanguage;

    /**
     * Every declared illustration name.
     */
    @NotNull
    final List<String> illustrations = new ArrayList<>();

    /**
     * Every declared demo name.
     */
    @NotNull
    final List<String> demos = new ArrayList<>();

    /**
     * Creates the recorder of an activity.
     *
     * @param id    the activity id
     * @param owner the module recorder
     */
    ActivityRecorder(@NotNull final String id, @NotNull final ModuleRecorder owner) {
        this.id = id;
        this.owner = owner;
    }

    /**
     * Records the display name.
     *
     * @param name the name
     * @return this recorder
     */
    @NotNull
    @Override
    public ActivitySpec displayName(@NotNull final String name) {
        this.owner.ensureOpen();
        this.names.defaults.add(Objects.requireNonNull(name, "name"));
        return this;
    }

    /**
     * Records a translation of the display name.
     *
     * @param languageTag the language tag
     * @param name        the translated name
     * @return this recorder
     */
    @NotNull
    @Override
    public ActivitySpec displayName(@NotNull final String languageTag, @NotNull final String name) {
        this.owner.ensureOpen();
        this.names.translations.add(Map.entry(Objects.requireNonNull(languageTag, "languageTag"),
                Objects.requireNonNull(name, "name")));
        return this;
    }

    /**
     * Records the description.
     *
     * @param description the description
     * @return this recorder
     */
    @NotNull
    @Override
    public ActivitySpec description(@NotNull final String description) {
        this.owner.ensureOpen();
        this.descriptions.defaults.add(Objects.requireNonNull(description, "description"));
        return this;
    }

    /**
     * Records a translation of the description.
     *
     * @param languageTag the language tag
     * @param description the translated description
     * @return this recorder
     */
    @NotNull
    @Override
    public ActivitySpec description(@NotNull final String languageTag, @NotNull final String description) {
        this.owner.ensureOpen();
        this.descriptions.translations.add(Map.entry(Objects.requireNonNull(languageTag, "languageTag"),
                Objects.requireNonNull(description, "description")));
        return this;
    }

    /**
     * Records areas.
     *
     * @param types the document types
     * @return this recorder
     */
    @NotNull
    @Override
    public ActivitySpec areas(@NotNull final DocumentType<?>... types) {
        this.owner.ensureOpen();
        for (final DocumentType<?> type : Objects.requireNonNull(types, "types")) {
            this.areas.add(Objects.requireNonNull(type, "type"));
        }
        return this;
    }

    /**
     * Records that the activity is done in one language at a time.
     *
     * @return this recorder
     */
    @NotNull
    @Override
    public ActivitySpec perLanguage() {
        this.owner.ensureOpen();
        this.perLanguage = true;
        return this;
    }

    /**
     * Records that the activity is done in the project's source language.
     *
     * @return this recorder
     */
    @NotNull
    @Override
    public ActivitySpec inSourceLanguage() {
        this.owner.ensureOpen();
        this.inSourceLanguage = true;
        return this;
    }

    /**
     * Records the activity's illustration.
     *
     * @param name the illustration name
     * @return this recorder
     */
    @NotNull
    @Override
    public ActivitySpec illustration(@NotNull final String name) {
        this.owner.ensureOpen();
        this.illustrations.add(Objects.requireNonNull(name, "name"));
        return this;
    }

    /**
     * Records the activity's live demo.
     *
     * @param name the demo name
     * @return this recorder
     */
    @NotNull
    @Override
    public ActivitySpec demo(@NotNull final String name) {
        this.owner.ensureOpen();
        this.demos.add(Objects.requireNonNull(name, "name"));
        return this;
    }
}
