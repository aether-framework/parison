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

import de.splatgames.parison.examples.agent.GlossaryApi.FoundTerms;
import de.splatgames.parison.examples.tilemap.TilemapData;
import de.splatgames.parison.module.api.ModuleId;
import de.splatgames.parison.module.api.ModuleSpec;
import de.splatgames.parison.module.api.ParisonModule;
import de.splatgames.parison.module.api.document.DocumentPath;
import de.splatgames.parison.module.api.document.DocumentType;
import de.splatgames.parison.module.api.format.ProjectDocument;
import de.splatgames.parison.module.api.prompt.PromptMessages;
import de.splatgames.parison.module.api.resource.ResourceUri;
import de.splatgames.parison.module.api.scope.ScopeResolver;
import de.splatgames.parison.module.api.scope.ScopeTarget;
import de.splatgames.parison.module.api.scope.ScopeTouch;
import de.splatgames.parison.module.api.scope.ScopeValue;
import de.splatgames.parison.module.api.tool.ToolIntent;
import de.splatgames.parison.module.api.tool.ToolResult;
import java.util.ArrayList;
import java.util.List;
import org.jetbrains.annotations.NotNull;

/**
 * An example glossary module that offers agents tools, a scope, a prompt and resources.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class GlossaryModule implements ParisonModule {

    /**
     * The module's id.
     */
    @NotNull
    public static final ModuleId ID = ModuleId.of("acme.glossary");

    /**
     * The glossary document type.
     */
    @NotNull
    public static final DocumentType<Glossary> GLOSSARY = DocumentType.of(ID, "glossary", Glossary.class);

    /**
     * Creates the module.
     */
    public GlossaryModule() {
    }

    /**
     * Declares the module.
     *
     * @param module the specification to declare into
     */
    @Override
    public void define(@NotNull final ModuleSpec module) {
        module.id(ID).version("1.0.0").requiresHost("^0.1").displayName("Glossary");
        // @start region="resolveScope"
        final ScopeResolver languages = target -> {
            if (!(target instanceof final ScopeTarget.Leaf leaf)) {
                return ScopeTouch.none();
            }
            final List<DocumentPath.Segment> segments = leaf.path().segments();
            if (segments.size() >= 4 && segments.get(2).name().equals("translations")) {
                return ScopeTouch.of(GlossaryApi.LANGUAGE, segments.get(3).name());
            }
            if (segments.size() <= 2 || segments.get(2).name().equals("translations")) {
                return ScopeTouch.all(GlossaryApi.LANGUAGE);
            }
            return ScopeTouch.none();
        };
        // @end
        module.document(GLOSSARY).data(TilemapData.CURRENT, new TilemapData()).initial(Glossary::empty)
                .scopes(languages);
        // @start region="listScopeValues"
        module.scope(GlossaryApi.LANGUAGE)
                .title("Language")
                .values(context -> context.languages().languages().stream()
                        .map(language -> new ScopeValue(language, language))
                        .toList());
        // @end
        module.tool(GlossaryApi.TERMS_READ, call -> ToolResult.of(new FoundTerms(found(
                        call.documents().documents(GLOSSARY), call.input().text(), call.input().limit()))))
                .title("Find terms")
                .description("Lists the terms of the glossaries whose id or translation contains a text.")
                .intent(ToolIntent.READ)
                .idempotent(true);
        module.tool(GlossaryApi.TERMS_ADD, new AddTermsTool())
                .title("Add terms")
                .description("Adds new terms with their translations to a glossary; terms it already has are left "
                        + "alone.")
                .intent(ToolIntent.ADD)
                .documents(GlossaryModule.GLOSSARY);
        // @start region="declareTool"
        module.tool(GlossaryApi.TERMS_CHANGE, new SetTermsTool())
                .title("Set term translations")
                .description("Sets the translation of terms in one language; each change names the text it replaces.")
                .intent(ToolIntent.CHANGE)
                .documents(GlossaryModule.GLOSSARY)
                .scope(GlossaryApi.LANGUAGE);
        // @end
        // @start region="renderPrompt"
        module.prompt(GlossaryApi.REVIEW, call -> PromptMessages
                        .user("Check the terms of this glossary for consistent translations into "
                                + call.input().language() + ", and suggest corrections.")
                        .resource(ResourceUri.document(call.project(), call.input().glossary())))
                .title("Review a glossary")
                .description("Asks the model to check one glossary's translations into one language");
        // @end
        module.resource(GlossaryApi.GLOSSARY_CSV, new GlossaryCsv())
                .title("Glossary as CSV")
                .description("Every term of a glossary with its translations, one row per language");
    }

    /**
     * Finds the terms whose id or translation contains a text.
     *
     * @param glossaries the glossaries the caller may read
     * @param text       the text, empty for every term
     * @param limit      the most terms to return
     * @return the terms found, by glossary
     */
    @NotNull
    private static List<FoundTerms.Found> found(@NotNull final List<ProjectDocument<Glossary>> glossaries,
                                                @NotNull final String text,
                                                final int limit) {
        final List<FoundTerms.Found> found = new ArrayList<>();
        int left = limit;
        for (final ProjectDocument<Glossary> glossary : glossaries) {
            final List<Glossary.Term> terms = new ArrayList<>();
            for (final Glossary.Term term : glossary.content().terms()) {
                if (left > 0 && (term.id().contains(text)
                        || term.translations().values().stream().anyMatch(value -> value.contains(text)))) {
                    terms.add(term);
                    left--;
                }
            }
            if (!terms.isEmpty()) {
                found.add(new FoundTerms.Found(glossary.id(), terms));
            }
        }
        return found;
    }
}
