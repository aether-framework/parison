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

import de.splatgames.parison.module.api.format.ProjectDocument;
import de.splatgames.parison.module.api.format.ProjectDocuments;
import de.splatgames.parison.module.api.prompt.PromptCall;
import de.splatgames.parison.module.api.prompt.PromptMessages;
import de.splatgames.parison.module.api.tool.ToolFailure;
import de.splatgames.parison.translation.agent.tool.Tables;
import de.splatgames.parison.translation.api.agent.LanguageArguments;
import de.splatgames.parison.translation.api.agent.TranslationAgents;
import de.splatgames.parison.translation.table.TextState;
import de.splatgames.parison.translation.table.TranslationTable;
import de.splatgames.parison.translation.table.owned.ActiveRows;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;

/**
 * The prompts of the Translation module: translating what is left in one language, and proofreading one language.
 *
 * <p>Both work on the tables the caller may read that have the language (as a translation, for translating; at all,
 * for proofreading), or on the one table the arguments name, and attach each such table as
 * {@link TranslationAgents#TABLE_CSV}, at most {@value #MOST_ATTACHED}. The text names the language by its English name
 * and code, how much there is to do per table, and the tools to use, with the rules that keep the work safe: batches
 * of at most 50, every write naming what it builds on, and reading again after a refusal.
 *
 * <p>The class is stateless and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class TranslationPrompts {

    /**
     * The most tables a prompt attaches.
     */
    static final int MOST_ATTACHED = 10;

    /**
     * Prevents instantiation; the class only has static methods.
     */
    private TranslationPrompts() {
    }

    /**
     * Renders {@link TranslationAgents#REVIEW_UNTRANSLATED}.
     *
     * @param call the arguments and the caller's tables
     * @return the messages
     * @throws ToolFailure if the table named does not exist, or no table has the language as a translation
     */
    @NotNull
    public static PromptMessages untranslated(@NotNull final PromptCall<LanguageArguments> call) throws ToolFailure {
        final String language = call.input().language();
        final List<ProjectDocument<TranslationTable>> tables = tables(call, true);
        final List<String> counts = new ArrayList<>();
        for (final ProjectDocument<TranslationTable> table : tables) {
            final TranslationTable content = table.content();
            final long left = ActiveRows.of(content).stream().filter(entry -> {
                final TextState state = content.state(entry, language);
                return state == TextState.MISSING || state == TextState.OUTDATED;
            }).count();
            counts.add(left + (left == 1 ? " string" : " strings") + " in " + table.name() + " (" + table.id() + ")");
        }
        final String name = LanguageScope.name(language) + " (" + language + ")";
        return attached(call, tables, PromptMessages.user("Translate the strings that are missing or outdated in "
                + name + ": " + String.join(", ", counts) + ".\n\n"
                + "Read them with strings_read, asking for the language " + language + " and the states MISSING and "
                + "OUTDATED; each comes with its source text, note, speaker and length limit, and an outdated one "
                + "with the source it was written from. Write missing texts with translations_add and outdated ones "
                + "with translations_change, at most 50 per call, each naming the source text it was written from "
                + "exactly as read, and for a change the text it replaces. Keep placeholders such as {name}, markup "
                + "and line breaks as in the source, and stay within each string's length limit. When a call is "
                + "refused because someone changed a string meanwhile, nothing of it was written: read those strings "
                + "again before writing them."));
    }

    /**
     * Renders {@link TranslationAgents#PROOFREAD_LANGUAGE}.
     *
     * @param call the arguments and the caller's tables
     * @return the messages
     * @throws ToolFailure if the table named does not exist, or no table has the language
     */
    @NotNull
    public static PromptMessages proofread(@NotNull final PromptCall<LanguageArguments> call) throws ToolFailure {
        final String language = call.input().language();
        final List<ProjectDocument<TranslationTable>> tables = tables(call, false);
        final List<String> names = tables.stream().map(table -> table.name() + " (" + table.id() + ")").toList();
        final String name = LanguageScope.name(language) + " (" + language + ")";
        return attached(call, tables, PromptMessages.user("Proofread the " + name + " texts of "
                + String.join(", ", names) + ": spelling, grammar, names and terms used the same way throughout, a "
                + "tone that fits each speaker, placeholders, markup and length limits.\n\n"
                + "Read the texts with strings_read, asking for the language " + language + ". Propose corrections "
                + "with translations_change, at most 50 per call, each naming the text it replaces and the source "
                + "text it was written from, exactly as read. In a table that asks for reviews, approve correct "
                + "translations or send them back with a reason using translations_review. Leave texts that are "
                + "fine as they are. When a call is refused because someone changed a string meanwhile, nothing of "
                + "it was written: read those strings again first."));
    }

    /**
     * Completes a language: the languages of the caller's tables that start with a prefix, translations only or all.
     *
     * @param translations whether only translation languages, not source languages, are offered
     * @param prefix       what the person typed
     * @param documents    the caller's documents
     * @return the languages, each once, in the order of the tables
     */
    @NotNull
    @Unmodifiable
    static List<String> languages(final boolean translations,
                                  @NotNull final String prefix,
                                  @NotNull final ProjectDocuments documents) {
        final Set<String> languages = new LinkedHashSet<>();
        for (final ProjectDocument<TranslationTable> table : Tables.all(documents)) {
            for (final String locale : table.content().locales()) {
                if (locale.startsWith(prefix) && !(translations && locale.equals(table.content().sourceLocale()))) {
                    languages.add(locale);
                }
            }
        }
        return languages.stream().limit(100).toList();
    }

    /**
     * Completes a table: the ids of the caller's tables that start with a prefix.
     *
     * @param prefix    what the person typed
     * @param documents the caller's documents
     * @return the ids, in the order of the tables
     */
    @NotNull
    @Unmodifiable
    static List<String> tables(@NotNull final String prefix, @NotNull final ProjectDocuments documents) {
        return Tables.all(documents).stream().map(ProjectDocument::id).filter(id -> id.startsWith(prefix)).limit(100)
                .toList();
    }

    /**
     * Returns the tables a prompt works on.
     *
     * @param call         the arguments and the caller's tables
     * @param translations whether the language must be a translation language of the table, not its source
     * @return the tables, at least one
     * @throws ToolFailure if the table named does not exist or lacks the language, or no table has it
     */
    @NotNull
    private static List<ProjectDocument<TranslationTable>> tables(@NotNull final PromptCall<LanguageArguments> call,
                                                                  final boolean translations) throws ToolFailure {
        final String language = call.input().language();
        final List<ProjectDocument<TranslationTable>> candidates = call.input().table().isPresent()
                ? List.of(Tables.one(call.documents(), call.input().table().get())) : Tables.all(call.documents());
        final List<ProjectDocument<TranslationTable>> tables = candidates.stream().filter(table ->
                table.content().locales().contains(language)
                        && !(translations && table.content().sourceLocale().equals(language))).toList();
        if (tables.isEmpty()) {
            throw new ToolFailure(call.input().table().isPresent()
                    ? "The table " + candidates.getFirst().name() + " has no " + (translations ? "translations into "
                    : "language ") + language
                    : "No translation table has " + (translations ? "translations into " : "the language ")
                    + language);
        }
        return tables;
    }

    /**
     * Attaches the tables to the messages.
     *
     * @param call     the call, for the project
     * @param tables   the tables
     * @param messages the messages
     * @return the messages with the tables attached, at most {@value #MOST_ATTACHED}
     */
    @NotNull
    private static PromptMessages attached(@NotNull final PromptCall<LanguageArguments> call,
                                           @NotNull final List<ProjectDocument<TranslationTable>> tables,
                                           @NotNull final PromptMessages messages) {
        PromptMessages attached = messages;
        for (final ProjectDocument<TranslationTable> table : tables.stream().limit(MOST_ATTACHED).toList()) {
            attached = attached.resource(TranslationAgents.TABLE_CSV.uri(call.project(), Map.of("table",
                    table.id())));
        }
        return attached;
    }
}
