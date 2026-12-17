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

package de.splatgames.parison.translation;

import de.splatgames.parison.module.api.ModuleId;
import de.splatgames.parison.module.api.ModuleSpec;
import de.splatgames.parison.module.api.ParisonModule;
import de.splatgames.parison.module.api.document.DocumentType;
import de.splatgames.parison.module.api.tool.ToolIntent;
import de.splatgames.parison.translation.action.OwnedTextAction;
import de.splatgames.parison.translation.agent.LanguageScope;
import de.splatgames.parison.translation.agent.TranslationAgent;
import de.splatgames.parison.translation.api.TranslationApi;
import de.splatgames.parison.translation.api.owned.OwnedText;
import de.splatgames.parison.translation.format.CsvFormat;
import de.splatgames.parison.translation.format.YamlFormat;
import de.splatgames.parison.translation.table.TranslationTable;
import de.splatgames.parison.translation.table.owned.OwnedRowFollower;
import de.splatgames.parison.translation.table.owned.OwnedRowRights;
import de.splatgames.parison.translation.table.owned.OwnedRowVisibility;
import de.splatgames.parison.translation.table.owned.OwnedRows;
import de.splatgames.parison.translation.table.owned.OwnedTextFollower;
import org.jetbrains.annotations.NotNull;

/**
 * The Translation module: translation tables with stable entry ids, exported as CSV or YAML.
 *
 * <p>The module has one document type, {@link #TABLE}, whose content is a {@link TranslationTable}. Its codec is
 * {@link TranslationTable#CODEC}, which keeps the fields it does not know; its data versions are
 * {@link TranslationData}, and it offers the formats {@link CsvFormat} (one table, readable back) and
 * {@link YamlFormat} (one file per locale). Its progress is one language facet per target locale, counted by the
 * state of each translation, from {@link TranslationTable#progress()}. Its work queues and the function counting
 * them are {@link TranslationWork}, which serve the module's three activities: translating and reviewing, both done in
 * one language, and writing the source texts, done in the project's source language, so a writer is never asked for
 * one. Tables work in the project's languages through {@link TranslationTable#languages()} and
 * {@link TranslationTable#withLanguages}. Its names and descriptions, activities and queues are declared in English,
 * German and Japanese.
 *
 * <p>The three activities read alike to someone new, so each card carries a short scene of what the work is, drawn in
 * the module's jar under {@code META-INF/parison/illustrations/}: a source line carried into an empty target cell
 * ({@code translate}), a suggested translation approved with a check ({@code review}), and a source line written with
 * a note pinned to it ({@code write-source}). The module's card where a project's modules are chosen shows
 * {@link #COVER}.
 *
 * <p>Agents work in tables through the tools, prompts and resource that {@code TranslationAgent} declares, and a
 * project can narrow people and agents to some languages by the scope {@code LanguageScope} resolves; both are in the
 * package {@code de.splatgames.parison.translation.agent}.
 *
 * <p>The module's release notes, which tell each person what changed in the work they chose, are declared by
 * {@code TranslationReleases} in this package.
 *
 * <p>The module opens one extension point to other modules, {@link TranslationApi#EXPORT_COLUMNS}: columns that
 * {@link CsvFormat} writes after its own. It publishes one service, {@link TranslationApi#STRINGS} in version 1.0,
 * which {@code TranslationStringsService} answers from the tables the caller's person may see. Other modules keep
 * data on an entry as contributed payloads, {@link TranslationTable.Entry#contributions()}, which the module stores
 * and never reads. The point, the service and the types they pass are the module's API, the package
 * {@link de.splatgames.parison.translation.api}, which the jar of the module carries.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class TranslationModule implements ParisonModule {

    /**
     * The module id, the one of {@link TranslationApi#ID}.
     */
    public static final ModuleId ID = TranslationApi.ID;

    /**
     * The document type of translation tables.
     */
    public static final DocumentType<TranslationTable> TABLE = DocumentType.of(ID, "table", TranslationTable.class);

    /**
     * The name of the module's cover illustration: one string in three languages side by side, the picture on the
     * module's card where a project's modules are chosen.
     */
    public static final String COVER = "translation";

    /**
     * Creates the module; Parison calls it when it loads the module.
     */
    public TranslationModule() {
        // Stateless.
    }

    /**
     * Declares the module.
     *
     * @param module the specification to declare into
     */
    @Override
    public void define(@NotNull final ModuleSpec module) {
        module.legal().license("Apache-2.0").copyright("2026 Splatgames.de Software and Contributors");
        module.id(ID)
                .version("0.1.0")
                .requiresHost("^0.1")
                .displayName("Translation")
                .displayName("de", "Übersetzung")
                .displayName("ja", "翻訳")
                .description("The texts of your game in every language, and what is left to translate")
                .description("de", "Die Texte deines Spiels in jeder Sprache und was noch zu übersetzen ist")
                .description("ja", "ゲームのテキストを各言語で管理し、翻訳の残りを把握します")
                .icon("languages");
        module.extensionPoint(TranslationApi.EXPORT_COLUMNS);
        module.extensionPoint(TranslationApi.SPEAKERS);
        module.extensionPoint(TranslationApi.TEXT_OWNERS);
        module.referenceKind(TranslationApi.STRING_KIND);
        module.referenceKind(TranslationApi.SPEAKER_KIND);
        module.service(TranslationApi.STRINGS, "1.0", TranslationStringsService::new);
        module.illustration(TranslationWork.TRANSLATE)
                .pointTo("cell-open")
                .click()
                .layerIn("carry")
                .swap("carry", "draft")
                .swap("cell-open", "cell-done")
                .still()
                .hold(1800);
        module.illustration(TranslationWork.REVIEW)
                .pointTo("approve")
                .click()
                .swap("pending", "approved")
                .still()
                .hold(2000);
        module.illustration(TranslationWork.WRITE_SOURCE)
                .pointTo("line-open")
                .click()
                .swap("line-open", "written")
                .hold(300)
                .layerIn("note")
                .still()
                .hold(1800);
        module.illustration(COVER);
        module.coverIllustration(COVER);
        module.activity(TranslationWork.TRANSLATE)
                .displayName("Translate")
                .displayName("de", "Übersetzen")
                .displayName("ja", "翻訳する")
                .description("Bring the game's texts into your language")
                .description("de", "Die Texte des Spiels in deine Sprache bringen")
                .description("ja", "ゲームのテキストを自分の言語に翻訳します")
                .areas(TABLE)
                .perLanguage()
                .illustration(TranslationWork.TRANSLATE)
                .demo(TranslationWork.TRANSLATE);
        module.activity(TranslationWork.REVIEW)
                .displayName("Review translations")
                .displayName("de", "Übersetzungen prüfen")
                .displayName("ja", "翻訳をレビューする")
                .description("Check the translations of your language, approve them or send them back")
                .description("de", "Die Übersetzungen deiner Sprache prüfen, freigeben oder zurückgeben")
                .description("ja", "自分の言語の翻訳を確認し、承認または差し戻します")
                .areas(TABLE)
                .perLanguage()
                .illustration(TranslationWork.REVIEW)
                .demo(TranslationWork.REVIEW);
        module.activity(TranslationWork.WRITE_SOURCE)
                .displayName("Write the source texts")
                .displayName("de", "Ausgangstexte schreiben")
                .displayName("ja", "原文を書く")
                .description("Write and change the texts translators start from, with notes on what they mean")
                .description("de", "Die Texte schreiben und ändern, von denen Übersetzer ausgehen, mit Notizen zu "
                        + "ihrer Bedeutung")
                .description("ja", "翻訳の元になるテキストを書き、意味を伝えるメモを添えます")
                .areas(TABLE)
                .inSourceLanguage()
                .illustration(TranslationWork.WRITE_SOURCE)
                .demo(TranslationWork.WRITE_SOURCE);
        module.document(TABLE)
                .displayName("Translation table")
                .displayName("de", "Übersetzungstabelle")
                .displayName("ja", "翻訳テーブル")
                .description("Keys with their texts in each language, for one part of the game")
                .description("de", "Schlüssel mit ihren Texten in jeder Sprache, für einen Teil des Spiels")
                .description("ja", "ゲームの一部分のキーと、各言語のテキスト")
                .namedAfterModules()
                .codec(TranslationTable.CODEC)
                .data(TranslationData.CURRENT, new TranslationData())
                .initial(TranslationTable::initial)
                .progress(TranslationWork::progress)
                .queue(TranslationWork.TO_TRANSLATE)
                .queue(TranslationWork.OUTDATED)
                .queue(TranslationWork.NEEDS_REVIEW)
                .queue(TranslationWork.PROBLEMS)
                .queue(TranslationWork.TO_WRITE)
                .queue(TranslationWork.MADE_OUTDATED)
                .queue(TranslationWork.WITHOUT_NOTE)
                .queue(TranslationWork.SOURCE_PROBLEMS)
                .work(TranslationWork::of)
                .languages(TranslationTable::languages, TranslationTable::withLanguages)
                .format(new CsvFormat())
                .format(new YamlFormat())
                .scopes(LanguageScope.RESOLVER)
                .guard(edit -> OwnedRows.refusal(edit))
                .writesGovernedBy(new OwnedRowRights())
                .rowsVisible(new OwnedRowVisibility())
                .followsOwners(new OwnedRowFollower())
                .followsContent(new OwnedTextFollower());
        module.action(OwnedText.ACTION, new OwnedTextAction())
                .title("Keep the texts of another module's document")
                .intent(ToolIntent.DELETE)
                .documents(TABLE)
                .nestedOnly();
        TranslationAgent.declare(module);
        TranslationReleases.declare(module);
    }
}
