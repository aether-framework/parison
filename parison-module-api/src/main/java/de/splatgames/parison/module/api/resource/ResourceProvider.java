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
package de.splatgames.parison.module.api.resource;

import de.splatgames.parison.module.api.ModuleSpec;
import de.splatgames.parison.module.api.tool.ToolFailure;
import java.util.List;
import java.util.Map;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;

/**
 * Lists and reads the resources of one {@link ResourceRef}.
 *
 * <p>A module declares the provider with {@link ModuleSpec#resource(ResourceRef, ResourceProvider)}. A glossary
 * offered as CSV lists one resource per glossary and reads one by the variable of its template:
 * {@snippet lang=java id=provideResource :
 * public final class GlossaryCsv implements ResourceProvider {
 *
 *     public GlossaryCsv() {
 *     }
 *
 *     @NotNull
 *     @Override
 *     public List<ResourceEntry> list(@NotNull final ResourceCall call) {
 *         return call.documents().documents(GlossaryModule.GLOSSARY).stream()
 *                 .map(glossary -> new ResourceEntry(GlossaryApi.GLOSSARY_CSV.uri(call.project(),
 *                         Map.of("glossary", glossary.id())), glossary.name(), null, "text/csv"))
 *                 .toList();
 *     }
 *
 *     @NotNull
 *     @Override
 *     public ResourceContent read(@NotNull final ResourceCall call, @NotNull final Map<String, String> variables)
 *             throws ToolFailure {
 *         final String id = variables.get("glossary");
 *         final Glossary glossary = call.documents().documents(GlossaryModule.GLOSSARY).stream()
 *                 .filter(document -> document.id().equals(id))
 *                 .findFirst()
 *                 .orElseThrow(() -> new ToolFailure("There is no glossary with the id " + id))
 *                 .content();
 *         final StringBuilder csv = new StringBuilder("term,language,text\n");
 *         glossary.terms().forEach(term -> term.translations().forEach((language, text) ->
 *                 csv.append(term.id()).append(',').append(language).append(',').append(text).append('\n')));
 *         return ResourceContent.text(csv.toString(), "text/csv");
 *     }
 * }
 * }
 *
 * <h2>Contract</h2>
 * <ul>
 *   <li>{@link #list(ResourceCall)} names only resources built from what the call shows, so a client never sees an
 *       address of something the caller may not read. Its default lists none: the resources are then reachable only
 *       by address.</li>
 *   <li>{@link #read(ResourceCall, Map)} reads through the call only. A resource that does not exist, or that the
 *       caller may not read, is a {@link ToolFailure} with the same message.</li>
 *   <li>Neither method changes anything. Pending suggestions never appear in a resource.</li>
 * </ul>
 *
 * <p>The provider is called from any thread and must be thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see ResourceRef
 */
@ApiStatus.OverrideOnly
public interface ResourceProvider {

    /**
     * Lists the resources a client may offer its person.
     *
     * @param call the project, who asks and what they may read
     * @return the resources; the default returns none
     */
    @NotNull
    @Unmodifiable
    default List<ResourceEntry> list(@NotNull final ResourceCall call) {
        return List.of();
    }

    /**
     * Reads one resource.
     *
     * @param call      the project, who asks and what they may read
     * @param variables the values of the template's variables by name
     * @return the content
     * @throws ToolFailure if the resource does not exist or the caller may not read it
     */
    @NotNull
    ResourceContent read(@NotNull final ResourceCall call, @NotNull final Map<String, String> variables)
            throws ToolFailure;
}
