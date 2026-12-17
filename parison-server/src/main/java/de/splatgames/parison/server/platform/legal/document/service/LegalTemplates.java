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
package de.splatgames.parison.server.platform.legal.document.service;

import de.splatgames.parison.server.common.web.ApiException;
import de.splatgames.parison.server.platform.legal.document.dto.LegalDocumentKind;
import de.splatgames.parison.server.platform.legal.document.dto.LegalDocumentViews;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;
import org.springframework.stereotype.Service;

/**
 * The templates Parison ships for a privacy policy, terms of use and an imprint, in English, German and Japanese.
 *
 * <p>A template is a Markdown resource under {@code META-INF/parison/legal/templates/} named
 * {@code <id>.<language>.md}. It starts with a heading that becomes the title, then a notice that it is a template
 * and no legal advice; placeholders such as {@code [[operator]]} mark what the operator fills in, and publishing is
 * refused while one is left. The imprint follows German law; its English and Japanese texts are courtesy
 * translations.
 *
 * <p>The class is stateless and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Service
public class LegalTemplates {

    /**
     * The languages every template is written in.
     */
    @NotNull
    @Unmodifiable
    public static final List<String> LANGUAGES = List.of("en", "de", "ja");

    /**
     * The folder of the templates on the class path.
     */
    @NotNull
    private static final String FOLDER = "META-INF/parison/legal/templates/";

    /**
     * The templates: id, kind and English title.
     */
    @NotNull
    @Unmodifiable
    private static final List<Entry> ENTRIES = List.of(
            new Entry("privacy", LegalDocumentKind.PRIVACY, "Privacy policy"),
            new Entry("terms", LegalDocumentKind.TERMS, "Terms of use"),
            new Entry("imprint", LegalDocumentKind.IMPRINT, "Imprint"));

    /**
     * Creates the templates.
     */
    public LegalTemplates() {
        // Stateless: the texts are read from the class path when asked for.
    }

    /**
     * Lists the templates.
     *
     * @return the catalog
     */
    @NotNull
    public LegalDocumentViews.TemplateCatalog catalog() {
        return new LegalDocumentViews.TemplateCatalog(ENTRIES.stream()
                .map(entry -> new LegalDocumentViews.TemplateSummary(entry.id(), entry.kind(), entry.title(),
                        LANGUAGES, true))
                .toList());
    }

    /**
     * Returns a template's text in one language.
     *
     * @param id       the template's id
     * @param language the language; one the template lacks gives the English text
     * @return the text
     * @throws ApiException with status 404 if there is no such template
     */
    @NotNull
    public LegalDocumentViews.TemplateText text(@NotNull final String id, @NotNull final String language) {
        final Entry entry = find(id).orElseThrow(() -> ApiException.notFound("There is no template " + id));
        final String chosen = LANGUAGES.contains(language.toLowerCase(Locale.ROOT))
                ? language.toLowerCase(Locale.ROOT) : "en";
        final String body = read(entry.id(), chosen);
        return new LegalDocumentViews.TemplateText(entry.id(), entry.kind(), chosen, title(body, entry.title()),
                body, LegalTexts.placeholders(body), true);
    }

    /**
     * Returns a template's texts in every language.
     *
     * @param id the template's id
     * @return the texts, English first
     * @throws ApiException with status 404 if there is no such template
     */
    @NotNull
    @Unmodifiable
    public List<LegalDocumentViews.TemplateText> texts(@NotNull final String id) {
        return LANGUAGES.stream().map(language -> this.text(id, language)).toList();
    }

    /**
     * Finds a template.
     *
     * @param id the id
     * @return the template, or empty
     */
    @NotNull
    private static Optional<Entry> find(@NotNull final String id) {
        return ENTRIES.stream().filter(entry -> entry.id().equals(id)).findFirst();
    }

    /**
     * Reads a template's resource.
     *
     * @param id       the id
     * @param language the language
     * @return the Markdown text
     * @throws IllegalStateException if the resource is missing from the build
     */
    @NotNull
    private static String read(@NotNull final String id, @NotNull final String language) {
        final String name = FOLDER + id + "." + language + ".md";
        try (InputStream in = LegalTemplates.class.getClassLoader().getResourceAsStream(name)) {
            if (in == null) {
                throw new IllegalStateException("The build lacks the template " + name);
            }
            return LegalTexts.normalize(new String(in.readAllBytes(), StandardCharsets.UTF_8));
        } catch (final IOException failure) {
            throw new UncheckedIOException(failure);
        }
    }

    /**
     * Takes the title from the first heading of a text.
     *
     * @param body     the text
     * @param fallback the title if the text has no heading
     * @return the title
     */
    @NotNull
    private static String title(@NotNull final String body, @NotNull final String fallback) {
        final String first = body.lines().findFirst().orElse("");
        return first.startsWith("# ") ? first.substring(2).strip() : fallback;
    }

    /**
     * One template.
     *
     * @param id    the id
     * @param kind  the kind of document it is for
     * @param title its English title
     */
    private record Entry(@NotNull String id, @NotNull LegalDocumentKind kind, @NotNull String title) {
    }
}
