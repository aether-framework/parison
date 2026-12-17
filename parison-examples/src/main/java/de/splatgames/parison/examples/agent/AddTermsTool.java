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

import de.splatgames.aether.datafixers.api.codec.Codec;
import de.splatgames.parison.examples.agent.GlossaryApi.AddTerms;
import de.splatgames.parison.examples.agent.GlossaryApi.AddedTerms;
import de.splatgames.parison.module.api.data.JsonNodeOps;
import de.splatgames.parison.module.api.data.RecordCodecs;
import de.splatgames.parison.module.api.document.DocumentPath;
import de.splatgames.parison.module.api.reference.DocumentRef;
import de.splatgames.parison.module.api.tool.ToolCall;
import de.splatgames.parison.module.api.tool.ToolFailure;
import de.splatgames.parison.module.api.tool.ToolProvider;
import de.splatgames.parison.module.api.tool.ToolResult;
import de.splatgames.parison.module.api.tool.edit.ToolEdits;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import org.jetbrains.annotations.NotNull;

/**
 * Adds new terms to a glossary, each as a new element of its terms, and leaves terms the glossary already has alone.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class AddTermsTool implements ToolProvider<AddTerms, AddedTerms> {

    /**
     * Writes a term as the glossary stores it.
     */
    @NotNull
    private static final Codec<Glossary.Term> TERM = RecordCodecs.derive(Glossary.Term.class);

    /**
     * Creates the tool.
     */
    public AddTermsTool() {
    }

    /**
     * Proposes one new element per term the glossary does not have yet.
     *
     * @param call the input and the edits
     * @return how many terms the call proposed, and the ids it left alone
     * @throws ToolFailure if the caller cannot read the glossary, or it does not exist
     */
    @NotNull
    @Override
    public ToolResult<AddedTerms> call(@NotNull final ToolCall<AddTerms> call) throws ToolFailure {
        final DocumentRef ref = DocumentRef.of(call.input().glossary());
        final Glossary glossary = call.find(GlossaryModule.GLOSSARY, ref)
                .orElseThrow(() -> new ToolFailure("There is no glossary " + ref.id() + "; terms_read lists them"))
                .content();
        final Set<String> known = new HashSet<>();
        glossary.terms().forEach(term -> known.add(term.id()));
        final ToolEdits edits = call.edits();
        final List<String> skipped = new ArrayList<>();
        int added = 0;
        for (final AddTerms.NewTerm term : call.input().terms()) {
            if (!known.add(term.id())) {
                skipped.add(term.id());
                continue;
            }
            edits.set(ref, DocumentPath.ROOT.property("terms").element(term.id()), null,
                    TERM.encodeStart(JsonNodeOps.INSTANCE, new Glossary.Term(term.id(), term.translations()))
                            .getOrThrow(ToolFailure::new));
            added++;
        }
        return ToolResult.of(new AddedTerms(added, skipped), edits);
    }
}
