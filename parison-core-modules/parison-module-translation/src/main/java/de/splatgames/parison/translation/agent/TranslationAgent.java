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

package de.splatgames.parison.translation.agent;

import de.splatgames.parison.module.api.ModuleSpec;
import de.splatgames.parison.module.api.tool.ToolIntent;
import de.splatgames.parison.translation.TranslationModule;
import de.splatgames.parison.translation.agent.tool.AddStringsTool;
import de.splatgames.parison.translation.agent.tool.AddTranslationsTool;
import de.splatgames.parison.translation.agent.tool.ChangeTranslationsTool;
import de.splatgames.parison.translation.agent.tool.DocumentTextsReadTool;
import de.splatgames.parison.translation.agent.tool.FindStringsTool;
import de.splatgames.parison.translation.agent.tool.ReviewTranslationsTool;
import de.splatgames.parison.translation.api.agent.TranslationAgents;
import org.jetbrains.annotations.NotNull;

/**
 * Declares what the Translation module offers agents: the language scope, five tools, two prompts and the tables as
 * CSV.
 *
 * <p>The tool descriptions are what an agent knows of a tool besides its fields, so each says what the tool does and
 * what a write builds on, as facts; none gives the model instructions. The scope's resolver is declared on the table
 * type in {@link TranslationModule}, by {@link LanguageScope#RESOLVER}.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see TranslationAgents
 */
public final class TranslationAgent {

    /**
     * Prevents instantiation; the class only has static methods.
     */
    private TranslationAgent() {
    }

    /**
     * Declares the scope, the tools, the prompts and the resource.
     *
     * @param module the module's specification
     */
    public static void declare(@NotNull final ModuleSpec module) {
        module.scope(TranslationAgents.LANGUAGE)
                .title("Language")
                .values(LanguageScope::values);
        module.tool(TranslationAgents.STRINGS_READ, new FindStringsTool())
                .title("Find strings")
                .description("Lists strings of translation tables with their source text, note, speaker, length "
                        + "limit and their texts and states in the asked languages, a page at a time. Filters by "
                        + "table, state (MISSING, OUTDATED, PROBLEM, DRAFT, REVIEW, DONE) and text. Texts are "
                        + "returned exactly as stored.")
                .intent(ToolIntent.READ)
                .idempotent(true);
        module.tool(TranslationAgents.DOCUMENT_TEXTS_READ, new DocumentTextsReadTool())
                .title("Read a document's texts")
                .description("Lists the texts one document owns in translation tables, such as a character's name "
                        + "and description or a dialog's lines and answers, one row per slot with its source text "
                        + "and the texts and states of the asked languages. Write a source text with the core tool "
                        + "document_texts_change, naming the slot and the source as from; fill or change the other "
                        + "languages with translations_add or translations_change, naming the row's table and "
                        + "entry. A slot nobody has written yet has no row.")
                .intent(ToolIntent.READ)
                .idempotent(true);
        module.tool(TranslationAgents.STRINGS_ADD, new AddStringsTool())
                .title("Add strings")
                .description("Adds new strings at the end of a translation table, each with its key, source text "
                        + "and optional note, speaker, length limit and translations. Keys the table already has "
                        + "are left alone.")
                .intent(ToolIntent.ADD)
                .documents(TranslationModule.TABLE)
                .scope(TranslationAgents.LANGUAGE);
        module.tool(TranslationAgents.TRANSLATIONS_ADD, new AddTranslationsTool())
                .title("Add translations")
                .description("Fills texts that strings do not have yet in a language, each written from the source "
                        + "text it names. A text that arrived since the strings were read refuses the whole call.")
                .intent(ToolIntent.ADD)
                .documents(TranslationModule.TABLE)
                .scope(TranslationAgents.LANGUAGE);
        module.tool(TranslationAgents.TRANSLATIONS_CHANGE, new ChangeTranslationsTool())
                .title("Change translations")
                .description("Sets texts of strings, each against the text it replaces and written from the source "
                        + "text it names. A changed text is no longer approved. A text changed since it was read "
                        + "refuses the whole call.")
                .intent(ToolIntent.CHANGE)
                .documents(TranslationModule.TABLE)
                .scope(TranslationAgents.LANGUAGE);
        module.tool(TranslationAgents.TRANSLATIONS_REVIEW, new ReviewTranslationsTool())
                .title("Review translations")
                .description("Approves translations or sends them back to their translator with a reason, each "
                        + "against the text it judged. A text changed since it was read refuses the whole call.")
                .intent(ToolIntent.CHANGE)
                .documents(TranslationModule.TABLE)
                .scope(TranslationAgents.LANGUAGE);
        module.prompt(TranslationAgents.REVIEW_UNTRANSLATED, TranslationPrompts::untranslated)
                .title("Translate what is left")
                .description("Translates the strings that are missing or outdated in one language")
                .complete("language", (prefix, documents) -> TranslationPrompts.languages(true, prefix, documents))
                .complete("table", TranslationPrompts::tables);
        module.prompt(TranslationAgents.PROOFREAD_LANGUAGE, TranslationPrompts::proofread)
                .title("Proofread a language")
                .description("Proofreads the texts of one language and proposes corrections")
                .complete("language", (prefix, documents) -> TranslationPrompts.languages(false, prefix, documents))
                .complete("table", TranslationPrompts::tables);
        module.resource(TranslationAgents.TABLE_CSV, new TableCsv())
                .title("Translation table as CSV")
                .description("Every string of a translation table with its key, its text in each language, note, "
                        + "speaker and length limit, one row per string");
    }
}
