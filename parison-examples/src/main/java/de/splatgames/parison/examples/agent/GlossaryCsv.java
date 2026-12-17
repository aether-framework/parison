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

import de.splatgames.parison.module.api.resource.ResourceCall;
import de.splatgames.parison.module.api.resource.ResourceContent;
import de.splatgames.parison.module.api.resource.ResourceEntry;
import de.splatgames.parison.module.api.resource.ResourceProvider;
import de.splatgames.parison.module.api.tool.ToolFailure;
import java.util.List;
import java.util.Map;
import org.jetbrains.annotations.NotNull;

// @start region="provideResource"
/**
 * Offers every glossary as CSV.
 */
public final class GlossaryCsv implements ResourceProvider {

    /**
     * Creates the provider.
     */
    public GlossaryCsv() {
    }

    /**
     * Lists one resource per glossary the caller may read.
     *
     * @param call what the caller may read
     * @return the resources
     */
    @NotNull
    @Override
    public List<ResourceEntry> list(@NotNull final ResourceCall call) {
        return call.documents().documents(GlossaryModule.GLOSSARY).stream()
                .map(glossary -> new ResourceEntry(GlossaryApi.GLOSSARY_CSV.uri(call.project(),
                        Map.of("glossary", glossary.id())), glossary.name(), null, "text/csv"))
                .toList();
    }

    /**
     * Writes one glossary as CSV.
     *
     * @param call      what the caller may read
     * @param variables the glossary's id
     * @return the CSV text
     * @throws ToolFailure if the caller may read no glossary of that id
     */
    @NotNull
    @Override
    public ResourceContent read(@NotNull final ResourceCall call, @NotNull final Map<String, String> variables)
            throws ToolFailure {
        final String id = variables.get("glossary");
        final Glossary glossary = call.documents().documents(GlossaryModule.GLOSSARY).stream()
                .filter(document -> document.id().equals(id))
                .findFirst()
                .orElseThrow(() -> new ToolFailure("There is no glossary with the id " + id))
                .content();
        final StringBuilder csv = new StringBuilder("term,language,text\n");
        glossary.terms().forEach(term -> term.translations().forEach((language, text) ->
                csv.append(term.id()).append(',').append(language).append(',').append(text).append('\n')));
        return ResourceContent.text(csv.toString(), "text/csv");
    }
}
// @end
