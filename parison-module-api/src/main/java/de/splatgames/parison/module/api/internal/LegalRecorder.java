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

import de.splatgames.parison.module.api.legal.LegalSpec;
import de.splatgames.parison.module.api.legal.ModuleLegal;
import de.splatgames.parison.module.api.legal.ThirdPartyNotice;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.TreeMap;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * Records the legal declaration of a module.
 *
 * <p>Every call validates the state so far by building a {@link ModuleLegal}, so a bad value fails where it is
 * written. Not for modules; they use {@link LegalSpec}.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class LegalRecorder implements LegalSpec {

    /**
     * The license, or {@code null}.
     */
    private String license;

    /**
     * The copyright line, or {@code null}.
     */
    private String copyright;

    /**
     * The license text resource, or {@code null}.
     */
    private String licenseText;

    /**
     * The third-party components.
     */
    private final List<ThirdPartyNotice> thirdParty = new ArrayList<>();

    /**
     * The trademark lines.
     */
    private final List<String> trademarks = new ArrayList<>();

    /**
     * The default notice, or {@code null}.
     */
    private String notice;

    /**
     * The notice translations.
     */
    private final Map<String, String> translations = new TreeMap<>();

    /**
     * Whether any call was made.
     */
    private boolean touched;

    /**
     * Creates an empty recorder.
     */
    public LegalRecorder() {
    }

    /**
     * Records the license.
     *
     * @param license the license
     * @return this recorder
     */
    @NotNull
    @Override
    public LegalSpec license(@NotNull final String license) {
        this.once(this.license, "license");
        this.license = Objects.requireNonNull(license, "license");
        return this.validated();
    }

    /**
     * Records the copyright line.
     *
     * @param copyright the line
     * @return this recorder
     */
    @NotNull
    @Override
    public LegalSpec copyright(@NotNull final String copyright) {
        this.once(this.copyright, "copyright");
        this.copyright = Objects.requireNonNull(copyright, "copyright");
        return this.validated();
    }

    /**
     * Records the license text resource.
     *
     * @param resource the resource path
     * @return this recorder
     */
    @NotNull
    @Override
    public LegalSpec licenseText(@NotNull final String resource) {
        this.once(this.licenseText, "licenseText");
        this.licenseText = Objects.requireNonNull(resource, "resource");
        return this.validated();
    }

    /**
     * Records a third-party component.
     *
     * @param name the name
     * @param version the version
     * @param license the license
     * @param resource the license text resource
     * @return this recorder
     */
    @NotNull
    @Override
    public LegalSpec thirdParty(@NotNull final String name,
                                @NotNull final String version,
                                @NotNull final String license,
                                @NotNull final String resource) {
        this.thirdParty.add(new ThirdPartyNotice(name, version, license,
                Optional.of(Objects.requireNonNull(resource, "resource"))));
        return this.validated();
    }

    /**
     * Records a trademark line.
     *
     * @param trademark the line
     * @return this recorder
     */
    @NotNull
    @Override
    public LegalSpec trademark(@NotNull final String trademark) {
        this.trademarks.add(Objects.requireNonNull(trademark, "trademark"));
        return this.validated();
    }

    /**
     * Records the default notice.
     *
     * @param notice the text
     * @return this recorder
     */
    @NotNull
    @Override
    public LegalSpec notice(@NotNull final String notice) {
        this.once(this.notice, "notice");
        this.notice = Objects.requireNonNull(notice, "notice");
        return this.validated();
    }

    /**
     * Records a notice translation.
     *
     * @param languageTag the language tag
     * @param notice the text
     * @return this recorder
     */
    @NotNull
    @Override
    public LegalSpec notice(@NotNull final String languageTag, @NotNull final String notice) {
        Objects.requireNonNull(languageTag, "languageTag");
        if (this.translations.putIfAbsent(languageTag, Objects.requireNonNull(notice, "notice")) != null) {
            throw new IllegalArgumentException("The notice for \"" + languageTag + "\" is declared twice");
        }
        return this.validated();
    }

    /**
     * Returns the recorded declaration.
     *
     * @return the checked declaration, or {@code null} if the module made no call
     */
    @Nullable
    public ModuleLegal result() {
        return this.touched ? this.build() : null;
    }

    /**
     * Refuses a value declared twice.
     *
     * @param current the value so far
     * @param what    the name of the value
     */
    private void once(@Nullable final String current, @NotNull final String what) {
        if (current != null) {
            throw new IllegalArgumentException("The " + what + " is declared twice; declare it once");
        }
    }

    /**
     * Validates the state so far.
     *
     * @return this recorder
     */
    @NotNull
    private LegalSpec validated() {
        this.touched = true;
        this.build();
        return this;
    }

    /**
     * Builds the declaration of the state so far.
     *
     * @return the checked declaration
     */
    @NotNull
    private ModuleLegal build() {
        return new ModuleLegal(Optional.ofNullable(this.license), Optional.ofNullable(this.copyright),
                Optional.ofNullable(this.licenseText), this.thirdParty, this.trademarks,
                Optional.ofNullable(this.notice), this.translations);
    }
}
