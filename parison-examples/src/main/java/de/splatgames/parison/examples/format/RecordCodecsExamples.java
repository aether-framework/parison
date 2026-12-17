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

package de.splatgames.parison.examples.format;

import de.splatgames.aether.datafixers.api.codec.Codec;
import de.splatgames.parison.module.api.data.RecordCodecs;
import java.util.Map;
import java.util.Optional;
import org.jetbrains.annotations.NotNull;

/**
 * Examples for {@link RecordCodecs}.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class RecordCodecsExamples {

    /**
     * Prevents instantiation; the class only holds examples.
     */
    private RecordCodecsExamples() {
    }

    // @start region="deriveRecordCodec"
    /**
     * A translation entry, described as a plain record.
     *
     * @param key    the translation key
     * @param values the text per locale
     * @param note   an optional note for translators
     */
    public record Entry(String key, Map<String, String> values, Optional<String> note) {
        /**
         * The codec derived from the record components.
         */
        public static final Codec<Entry> CODEC = RecordCodecs.derive(Entry.class);
    }
    // @end

    /**
     * Returns the codec of the example record, so the example is reachable from tests.
     *
     * @return the derived codec of {@link Entry}
     */
    @NotNull
    public static Codec<Entry> entryCodec() {
        return Entry.CODEC;
    }
}
