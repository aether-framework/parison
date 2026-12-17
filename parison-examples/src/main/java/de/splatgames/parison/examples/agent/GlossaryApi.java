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
package de.splatgames.parison.examples.agent;

import de.splatgames.parison.module.api.prompt.PromptRef;
import de.splatgames.parison.module.api.resource.ResourceRef;
import de.splatgames.parison.module.api.scope.ScopeRef;
import de.splatgames.parison.module.api.tool.ToolField;
import de.splatgames.parison.module.api.tool.ToolRef;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.jetbrains.annotations.NotNull;

/**
 * The names and records of what the example glossary module offers agents.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class GlossaryApi {

    // @start region="declareToolRef"
    /**
     * Reads terms.
     */
    public static final ToolRef<FindTerms, FoundTerms> TERMS_READ =
            ToolRef.of(GlossaryModule.ID, "terms_read", 1, FindTerms.class, FoundTerms.class);
    // @end

    /**
     * Sets translations of terms.
     */
    @NotNull
    public static final ToolRef<SetTerms, SetResult> TERMS_CHANGE =
            ToolRef.of(GlossaryModule.ID, "terms_change", 1, SetTerms.class, SetResult.class);

    /**
     * Adds new terms.
     */
    @NotNull
    public static final ToolRef<AddTerms, AddedTerms> TERMS_ADD =
            ToolRef.of(GlossaryModule.ID, "terms_add", 1, AddTerms.class, AddedTerms.class);

    // @start region="declareScopeRef"
    /**
     * The language of a translation.
     */
    public static final ScopeRef LANGUAGE = ScopeRef.of(GlossaryModule.ID, "language");
    // @end

    // @start region="declarePromptRef"
    /**
     * Asks the model to review one glossary's translations into one language.
     */
    public static final PromptRef<ReviewArguments> REVIEW =
            PromptRef.of(GlossaryModule.ID, "review_terms", 1, ReviewArguments.class);
    // @end

    // @start region="declareResourceRef"
    /**
     * Every glossary as CSV.
     */
    public static final ResourceRef GLOSSARY_CSV = ResourceRef.of(GlossaryModule.ID, "glossary_csv",
            "glossaries/{glossary}.csv", "text/csv");
    // @end

    /**
     * Prevents instantiation; the class only holds names and records.
     */
    private GlossaryApi() {
    }

    // @start region="describeToolFields"
    /**
     * The input of {@link #TERMS_READ}.
     *
     * @param text  the text to look for
     * @param limit the most terms to return
     */
    public record FindTerms(
            @ToolField(value = "Text the term or its translation contains; empty for every term",
                    example = "sword") String text,
            @ToolField(value = "The most terms to return", min = 1, max = 200) int limit) {
    }
    // @end

    /**
     * The output of {@link #TERMS_READ}.
     *
     * @param glossaries the glossaries with terms found
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record FoundTerms(@ToolField("The glossaries with the terms found") List<Found> glossaries) {

        /**
         * The terms found in one glossary.
         *
         * @param glossary the glossary's id
         * @param terms    the terms found
         * @author Erik Pförtner
         * @since 0.1.0
         */
        public record Found(@ToolField("Id of the glossary") String glossary,
                            @ToolField("The terms found, with their translations") List<Glossary.Term> terms) {
        }
    }

    /**
     * The input of {@link #TERMS_CHANGE}.
     *
     * @param glossary the glossary's id
     * @param items    the translations to set
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record SetTerms(
            @ToolField("Id of the glossary, as terms_read returned it") String glossary,
            @ToolField(value = "The translations to set, at most 50 per call", maxItems = 50) List<Item> items) {

        /**
         * One translation to set.
         *
         * @param term     the term's id
         * @param language the language code
         * @param replaces the text the change replaces, empty for a missing translation
         * @param text     the new text
         * @author Erik Pförtner
         * @since 0.1.0
         */
        public record Item(
                @ToolField("Id of the term, as terms_read returned it") String term,
                @ToolField(value = "Language code", example = "ja") String language,
                @ToolField("The text this change replaces, exactly as read; absent for a missing translation")
                Optional<String> replaces,
                @ToolField("The new text") String text) {
        }
    }

    /**
     * The output of {@link #TERMS_CHANGE}.
     *
     * @param proposed how many translations the call proposed
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record SetResult(@ToolField("How many translations the call proposed") int proposed) {
    }

    /**
     * The input of {@link #TERMS_ADD}.
     *
     * @param glossary the glossary's id
     * @param terms    the terms to add
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record AddTerms(
            @ToolField("Id of the glossary, as terms_read returned it") String glossary,
            @ToolField(value = "The terms to add, at most 20 per call", maxItems = 20) List<NewTerm> terms) {

        /**
         * One term to add.
         *
         * @param id           the new term's id
         * @param translations its translations by language code
         * @author Erik Pförtner
         * @since 0.1.0
         */
        public record NewTerm(
                @ToolField(value = "Id of the new term, unique in its glossary", maxLength = 64, example = "dagger")
                String id,
                @ToolField(value = "The term's translations by language code", maxItems = 50, maxLength = 200)
                Map<String, String> translations) {
        }
    }

    /**
     * The output of {@link #TERMS_ADD}.
     *
     * @param added   how many terms the call proposed to add
     * @param skipped the ids of terms the glossary already has, which the call left alone
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record AddedTerms(@ToolField("How many terms the call proposed to add") int added,
                             @ToolField("Ids of terms the glossary already has; they were left alone")
                             List<String> skipped) {
    }

    /**
     * The arguments of {@link #REVIEW}.
     *
     * @param glossary the glossary's id
     * @param language the language code
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record ReviewArguments(
            @ToolField("Id of the glossary to review") String glossary,
            @ToolField(value = "Language code of the translations to review", example = "ja") String language) {
    }
}
