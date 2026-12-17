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

import de.splatgames.parison.examples.agent.GlossaryApi.SetResult;
import de.splatgames.parison.examples.agent.GlossaryApi.SetTerms;
import de.splatgames.parison.module.api.document.DocumentPath;
import de.splatgames.parison.module.api.reference.DocumentRef;
import de.splatgames.parison.module.api.tool.ToolCall;
import de.splatgames.parison.module.api.tool.ToolFailure;
import de.splatgames.parison.module.api.tool.ToolProvider;
import de.splatgames.parison.module.api.tool.ToolResult;
import de.splatgames.parison.module.api.tool.edit.ToolEdits;
import org.jetbrains.annotations.NotNull;

// @start region="implementTool"
/**
 * Sets translations of terms, each against the text it replaces.
 */
public final class SetTermsTool implements ToolProvider<SetTerms, SetResult> {

    /**
     * Creates the tool.
     */
    public SetTermsTool() {
    }

    /**
     * Proposes one edit per translation.
     *
     * @param call the input and the edits
     * @return how many translations the call proposed
     * @throws ToolFailure never; a missing glossary is refused by the host
     */
    @NotNull
    @Override
    public ToolResult<SetResult> call(@NotNull final ToolCall<SetTerms> call) throws ToolFailure {
        final ToolEdits edits = call.edits();
        final DocumentRef glossary = DocumentRef.of(call.input().glossary());
        for (final SetTerms.Item item : call.input().items()) {
            final DocumentPath text = DocumentPath.ROOT.property("terms").element(item.term())
                    .property("translations").property(item.language());
            edits.setText(glossary, text, item.replaces().orElse(null), item.text());
        }
        return ToolResult.of(new SetResult(call.input().items().size()), edits);
    }
}
// @end
