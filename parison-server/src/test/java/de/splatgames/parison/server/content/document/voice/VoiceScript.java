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

package de.splatgames.parison.server.content.document.voice;

import de.splatgames.parison.module.api.document.ProjectLanguages;
import java.util.ArrayList;
import java.util.List;
import org.jetbrains.annotations.NotNull;

/**
 * The content of a test voice script: its lines and the languages they are recorded in.
 *
 * @param lines    the lines
 * @param recorded the languages the lines are recorded in
 * @param trouble  what the language function does wrong on purpose: {@code none} or {@code throw}; or
 *                 {@code key:<take>}, which gives the script the unique take {@code <take>/<its languages>}
 * @author Erik Pförtner
 * @since 0.1.0
 */
public record VoiceScript(@NotNull List<String> lines, @NotNull List<String> recorded, @NotNull String trouble) {

    /**
     * Returns a script without lines, recorded in no language.
     *
     * @return the content of a new script
     */
    @NotNull
    public static VoiceScript empty() {
        return new VoiceScript(List.of(), List.of(), "none");
    }

    /**
     * Returns the script recorded in every project language as well.
     *
     * @param project the project's languages
     * @return the script with the missing languages added
     * @throws IllegalStateException if the script's trouble is {@code throw}
     */
    @NotNull
    public VoiceScript recordedIn(@NotNull final ProjectLanguages project) {
        if (this.trouble.equals("throw")) {
            throw new IllegalStateException("The voice language function fails on purpose");
        }
        final List<String> all = new ArrayList<>(this.recorded);
        all.addAll(project.missingFrom(this.recorded));
        return new VoiceScript(this.lines, all, this.trouble);
    }

    /**
     * Returns the unique take of a script whose trouble names one: the take and the languages it is recorded in, so
     * taking on languages can give it a take another script holds.
     *
     * @return the take, or none
     */
    @NotNull
    public List<String> takes() {
        if (!this.trouble.startsWith("key:")) {
            return List.of();
        }
        return List.of(this.trouble.substring("key:".length()) + "/" + String.join(",", this.recorded));
    }
}
