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
import de.splatgames.parison.translation.api.agent.ChangeTranslations;
import de.splatgames.parison.translation.api.agent.WrittenTranslations;
import org.jetbrains.annotations.NotNull;

/**
 * {@code translations_change}: sets texts of strings, each against the text it replaces.
 *
 * <p>An item that names the text it replaces builds on that text with every field the agent read; one that names none
 * adds a missing text, as {@link AddTranslationsTool} does. Changing a source text outdates the translations written
 * from the old one and keeps it for them. See {@code TextWrites} in this package for what a written text holds.
 *
 * <p>The tool is stateless and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class ChangeTranslationsTool implements ToolProvider<ChangeTranslations, WrittenTranslations> {

    /**
     * Creates the tool.
     */
    public ChangeTranslationsTool() {
        // Stateless.
    }

    /**
     * Proposes the texts.
     *
     * @param call the input and the edits
     * @return how many texts the call proposed, how many already held their text, and what the checks found
     * @throws ToolFailure if the table does not exist or an item is not valid; nothing is proposed then
     */
    @NotNull
    @Override
    public ToolResult<WrittenTranslations> call(@NotNull final ToolCall<ChangeTranslations> call)
            throws ToolFailure {
        final ChangeTranslations input = call.input();
        return TextWrites.write(call, input.table(), input.items().stream()
                .map(item -> new TextWrites.Item(item.entry(), item.language(), item.replaces(), item.source(),
                        item.text()))
                .toList(), input.draft().orElse(false));
    }
}
