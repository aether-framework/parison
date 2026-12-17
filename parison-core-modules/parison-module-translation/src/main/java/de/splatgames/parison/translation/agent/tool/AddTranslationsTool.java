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

package de.splatgames.parison.translation.agent.tool;

import de.splatgames.parison.module.api.tool.ToolCall;
import de.splatgames.parison.module.api.tool.ToolFailure;
import de.splatgames.parison.module.api.tool.ToolProvider;
import de.splatgames.parison.module.api.tool.ToolResult;
import de.splatgames.parison.translation.api.agent.AddTranslations;
import de.splatgames.parison.translation.api.agent.WrittenTranslations;
import java.util.Optional;
import org.jetbrains.annotations.NotNull;

/**
 * {@code translations_add}: fills texts a string does not have yet, each written from the source text the item names.
 *
 * <p>Every edit builds on nothing, so the tool only adds: a text that arrived after the agent read the string makes
 * the host refuse the call, naming who wrote it, and the same text again is left alone. See {@code TextWrites} in this
 * package for what a written text holds.
 *
 * <p>The tool is stateless and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class AddTranslationsTool implements ToolProvider<AddTranslations, WrittenTranslations> {

    /**
     * Creates the tool.
     */
    public AddTranslationsTool() {
        // Stateless.
    }

    /**
     * Proposes the texts.
     *
     * @param call the input and the edits
     * @return how many texts the call proposed, how many were already there, and what the checks found
     * @throws ToolFailure if the table does not exist or an item is not valid; nothing is proposed then
     */
    @NotNull
    @Override
    public ToolResult<WrittenTranslations> call(@NotNull final ToolCall<AddTranslations> call) throws ToolFailure {
        final AddTranslations input = call.input();
        return TextWrites.write(call, input.table(), input.items().stream()
                .map(item -> new TextWrites.Item(item.entry(), item.language(), Optional.empty(), item.source(),
                        item.text()))
                .toList(), input.draft().orElse(false));
    }
}
