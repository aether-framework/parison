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

package de.splatgames.parison.translation.api.agent;

import de.splatgames.parison.module.api.tool.ToolField;
import org.jetbrains.annotations.Range;

/**
 * The output of {@link TranslationAgents#TRANSLATIONS_REVIEW}: how many translations the call proposed to approve and
 * to send back, and how many already stood as decided.
 *
 * <p>Instances are immutable and thread-safe.
 *
 * @param approved  how many translations the call proposed to approve
 * @param sentBack  how many translations the call proposed to send back
 * @param unchanged how many items already stood as the verdict decides and were left alone
 * @author Erik Pförtner
 * @since 0.1.0
 */
public record ReviewedTranslations(
        @ToolField("How many translations the call proposed to approve")
        @Range(from = 0, to = Integer.MAX_VALUE) int approved,
        @ToolField("How many translations the call proposed to send back")
        @Range(from = 0, to = Integer.MAX_VALUE) int sentBack,
        @ToolField("How many items already stood as their verdict decides and were left alone")
        @Range(from = 0, to = Integer.MAX_VALUE) int unchanged) {
}
