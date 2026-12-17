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

package de.splatgames.parison.examples.voices;

import de.splatgames.parison.module.api.format.FormatContext;
import de.splatgames.parison.translation.api.EntryView;
import de.splatgames.parison.translation.api.ExportColumn;
import java.util.Locale;
import java.util.Optional;
import org.jetbrains.annotations.NotNull;

/**
 * The column the example voices module adds to Translation's CSV export: the file of the recording of each spoken
 * line, derived from its speaker and key.
 *
 * <p>The column is stateless and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class VoiceFileColumn implements ExportColumn {

    /**
     * Creates the column.
     */
    public VoiceFileColumn() {
    }

    // @start region="exportColumn"
    /**
     * Returns the name of the column; the export writes it as {@code acme.voices:voice-file}.
     *
     * @return {@code voice-file}
     */
    @NotNull
    @Override
    public String header() {
        return "voice-file";
    }

    /**
     * Returns the recording of a spoken line.
     *
     * @param entry   the entry
     * @param context the export's view of the project
     * @return the file, for example {@code vo/bram/quest.greeting.ogg}; empty for a line without a speaker
     */
    @NotNull
    @Override
    public Optional<String> value(@NotNull final EntryView entry, @NotNull final FormatContext context) {
        return entry.speaker().map(speaker -> "vo/" + speaker.toLowerCase(Locale.ROOT) + "/" + entry.key() + ".ogg");
    }
    // @end
}
