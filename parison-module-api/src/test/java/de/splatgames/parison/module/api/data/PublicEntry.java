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

package de.splatgames.parison.module.api.data;

import de.splatgames.aether.datafixers.api.codec.Codec;
import java.util.Map;
import java.util.Optional;
import org.jetbrains.annotations.NotNull;

/**
 * A public record shaped like a translation entry, derived through the public lookup in the tests.
 *
 * @param key    the translation key
 * @param values the text per locale
 * @param note   an optional note for translators
 * @author Erik Pförtner
 * @since 0.1.0
 */
public record PublicEntry(@NotNull String key, @NotNull Map<String, String> values, @NotNull Optional<String> note) {

    /**
     * The derived codec, declared the way the documentation recommends.
     */
    public static final Codec<PublicEntry> CODEC = RecordCodecs.derive(PublicEntry.class);
}
