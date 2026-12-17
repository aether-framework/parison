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

import de.splatgames.parison.examples.agent.GlossaryApi.ReviewArguments;
import de.splatgames.parison.module.api.format.ProjectDocument;
import de.splatgames.parison.module.api.prompt.PromptMessages;
import de.splatgames.parison.module.api.resource.ResourceCall;
import de.splatgames.parison.module.api.resource.ResourceContent;
import de.splatgames.parison.module.api.resource.ResourceEntry;
import de.splatgames.parison.module.api.resource.ResourceUri;
import de.splatgames.parison.module.api.scope.ScopeTouch;
import de.splatgames.parison.module.api.testing.ModuleTester;
import de.splatgames.parison.module.api.testing.PromptRun;
import de.splatgames.parison.module.api.testing.ResourceRun;
import de.splatgames.parison.module.api.tool.ToolFailure;
import java.util.List;
import java.util.Map;
import org.jetbrains.annotations.NotNull;

/**
 * Examples of scope touches, resource addresses, and the test kit's runs of prompts and resources.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class AgentContentExamples {

    /**
     * Prevents instantiation; the class only holds examples.
     */
    private AgentContentExamples() {
    }

    /**
     * Combines the touches of two translations, and builds the touch of removing a whole term.
     *
     * @return the touch of the two translations, then the touch of the removal
     */
    @NotNull
    public static List<ScopeTouch> combineTouches() {
        // @start region="combineScopeTouches"
        final ScopeTouch touch = ScopeTouch.of(GlossaryApi.LANGUAGE, "ja")
                .plus(ScopeTouch.of(GlossaryApi.LANGUAGE, "de"));
        final ScopeTouch removal = ScopeTouch.all(GlossaryApi.LANGUAGE);
        // @end
        return List.of(touch, removal);
    }

    /**
     * Builds the address of one glossary as CSV.
     *
     * @return the address
     */
    @NotNull
    public static ResourceUri address() {
        // @start region="resourceAddress"
        final ResourceUri address = GlossaryApi.GLOSSARY_CSV.uri("p1", Map.of("glossary", "g1"));
        // parison://projects/p1/modules/acme.glossary/glossaries/g1.csv
        // @end
        return address;
    }

    /**
     * Renders the review prompt from the text a client sends.
     *
     * @param weapons a fixture glossary with the id {@code g1}
     * @return the messages
     * @throws ToolFailure if the prompt reports an argument that names nothing
     */
    @NotNull
    public static PromptMessages renderPrompt(@NotNull final ProjectDocument<Glossary> weapons) throws ToolFailure {
        // @start region="testPrompt"
        final PromptRun<ReviewArguments> review = ModuleTester.of(GlossaryModule.class).prompt(GlossaryApi.REVIEW)
                .documents(weapons);
        final PromptMessages messages = review.render(Map.of("glossary", "g1", "language", "ja"));
        // @end
        return messages;
    }

    /**
     * Reads one glossary as CSV and checks that the resources read and forget as the server needs.
     *
     * @param weapons a fixture glossary with the id {@code g1}
     * @param armor   another fixture glossary
     * @return the content of {@code g1}
     * @throws ToolFailure if the glossary cannot be read
     */
    @NotNull
    public static ResourceContent readResource(@NotNull final ProjectDocument<Glossary> weapons,
                                               @NotNull final ProjectDocument<Glossary> armor) throws ToolFailure {
        // @start region="testResource"
        final ResourceRun csv = ModuleTester.of(GlossaryModule.class).resource(GlossaryApi.GLOSSARY_CSV)
                .documents(weapons, armor);
        final ResourceContent content = csv.read(
                GlossaryApi.GLOSSARY_CSV.uri("test-project", Map.of("glossary", "g1")));
        csv.assertListedReadable();
        csv.assertForgets(armor);
        // @end
        return content;
    }

    /**
     * Lists the glossaries as resources without reading their content.
     *
     * @param call the resource call
     * @return the entries
     */
    @NotNull
    public static List<ResourceEntry> listGlossaries(@NotNull final ResourceCall call) {
        // @start region="listDocuments"
        final List<ResourceEntry> maps = call.listed(GlossaryModule.GLOSSARY).stream()
                .map(glossary -> new ResourceEntry(GlossaryApi.GLOSSARY_CSV.uri(call.project(),
                        Map.of("glossary", glossary.id())), glossary.name(), null, "text/csv"))
                .toList();
        // @end
        return maps;
    }
}
