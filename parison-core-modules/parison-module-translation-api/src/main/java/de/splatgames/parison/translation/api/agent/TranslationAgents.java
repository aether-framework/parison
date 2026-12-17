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

package de.splatgames.parison.translation.api.agent;

import de.splatgames.parison.module.api.prompt.PromptRef;
import de.splatgames.parison.module.api.resource.ResourceRef;
import de.splatgames.parison.module.api.scope.ScopeRef;
import de.splatgames.parison.module.api.tool.ToolRef;
import de.splatgames.parison.translation.api.TranslationApi;
import org.jetbrains.annotations.NotNull;

/**
 * What the Translation module offers agents: its tools, its prompts, its resource and its language scope.
 *
 * <h2>Tools</h2>
 * An agent finds strings with {@link #STRINGS_READ}, fills missing texts with {@link #TRANSLATIONS_ADD}, replaces
 * texts with {@link #TRANSLATIONS_CHANGE}, approves or sends back translations with {@link #TRANSLATIONS_REVIEW}, and
 * adds new strings with {@link #STRINGS_ADD}. {@link #DOCUMENT_TEXTS_READ} lists the rows one document owns, such as
 * a character's name or a dialog's lines, with the entries the other tools name. Every write names what it builds
 * on: a changed text names the text it replaces, a translation names the source text it was written from, and a
 * review names the text it judged. Parison
 * applies a call's writes all or nothing; when someone changed a string after the agent read it, the call is refused
 * with a sentence that says who, and nothing is written.
 *
 * <h2>The language scope</h2>
 * {@link #LANGUAGE} lets a project narrow a person or an agent to some languages, such as "only Japanese". A change
 * touches the language of every text it writes. A change to what every language of a string shares (its key, note,
 * speaker or maximum length, the string itself when it is added or removed) and a change to the table's own settings
 * touch the scope as a whole, so only someone not narrowed by language may make it. The earlier source texts an entry
 * keeps for its outdated translations follow from the translations' bases and touch no language.
 *
 * <h2>Prompts and resource</h2>
 * {@link #REVIEW_UNTRANSLATED} asks a model to translate what is missing or outdated in one language,
 * {@link #PROOFREAD_LANGUAGE} to proofread one language; both attach the table as {@link #TABLE_CSV} when one is
 * named.
 *
 * <p>The class only holds constants; reading one loads this class, so only code that runs when Translation is
 * present may read it.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class TranslationAgents {

    /**
     * The language of a text, {@code core.translation.language}: the scope by which a project narrows who may change
     * which languages; its values are language codes such as {@code ja}.
     */
    @NotNull
    public static final ScopeRef LANGUAGE = ScopeRef.of(TranslationApi.ID, "language");

    /**
     * Finds strings with their source text and the texts and states of the asked languages, a page at a time.
     */
    @NotNull
    public static final ToolRef<FindStrings, FoundStrings> STRINGS_READ =
            ToolRef.of(TranslationApi.ID, "strings_read", 1, FindStrings.class, FoundStrings.class);

    /**
     * Adds new strings to a table, with their source text and, if known, translations.
     */
    @NotNull
    public static final ToolRef<AddStrings, AddedStrings> STRINGS_ADD =
            ToolRef.of(TranslationApi.ID, "strings_add", 1, AddStrings.class, AddedStrings.class);

    /**
     * Fills missing texts, each written from the source text it names.
     */
    @NotNull
    public static final ToolRef<AddTranslations, WrittenTranslations> TRANSLATIONS_ADD =
            ToolRef.of(TranslationApi.ID, "translations_add", 1, AddTranslations.class, WrittenTranslations.class);

    /**
     * Replaces texts, each against the text it replaces.
     */
    @NotNull
    public static final ToolRef<ChangeTranslations, WrittenTranslations> TRANSLATIONS_CHANGE =
            ToolRef.of(TranslationApi.ID, "translations_change", 1, ChangeTranslations.class,
                    WrittenTranslations.class);

    /**
     * Approves translations or sends them back with a reason, each against the text it judged.
     */
    @NotNull
    public static final ToolRef<ReviewTranslations, ReviewedTranslations> TRANSLATIONS_REVIEW =
            ToolRef.of(TranslationApi.ID, "translations_review", 1, ReviewTranslations.class,
                    ReviewedTranslations.class);

    /**
     * Reads the translation rows one document owns, such as a character's name or a dialog's lines, with their
     * entries for the translation tools.
     */
    @NotNull
    public static final ToolRef<FindDocumentTexts, FoundDocumentTexts> DOCUMENT_TEXTS_READ =
            ToolRef.of(TranslationApi.ID, "document_texts_read", 1, FindDocumentTexts.class,
                    FoundDocumentTexts.class);

    /**
     * Asks a model to translate the strings that are missing or outdated in one language.
     */
    @NotNull
    public static final PromptRef<LanguageArguments> REVIEW_UNTRANSLATED =
            PromptRef.of(TranslationApi.ID, "review_untranslated", 1, LanguageArguments.class);

    /**
     * Asks a model to proofread the texts of one language and propose corrections.
     */
    @NotNull
    public static final PromptRef<LanguageArguments> PROOFREAD_LANGUAGE =
            PromptRef.of(TranslationApi.ID, "proofread_language", 1, LanguageArguments.class);

    /**
     * A translation table as CSV, one row per string and one column per language, as the CSV export writes it
     * without contributed columns: {@code parison://projects/<project>/modules/core.translation/tables/<table>.csv}.
     */
    @NotNull
    public static final ResourceRef TABLE_CSV =
            ResourceRef.of(TranslationApi.ID, "table_csv", "tables/{table}.csv", "text/csv");

    /**
     * Prevents instantiation; the class only holds constants.
     */
    private TranslationAgents() {
    }
}
