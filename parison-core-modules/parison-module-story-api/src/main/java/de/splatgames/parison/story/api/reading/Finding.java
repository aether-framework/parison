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

package de.splatgames.parison.story.api.reading;

import de.splatgames.parison.module.api.check.Mention;
import de.splatgames.parison.module.api.check.Place;
import java.util.List;
import java.util.Objects;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;

/**
 * Something the author may want to look at, and where.
 *
 * <p>Every name in the sentence comes with the document it was read from, so whoever shows a finding to somebody else
 * than the person the reading was made for can leave out what that somebody may not see.
 *
 * <p>Instances are immutable and thread-safe.
 *
 * @param kind  what is pointed out
 * @param place the document and the place in it to look at
 * @param names the names the sentence of the kind has slots for, on one line and shortened
 * @author Erik Pförtner
 * @since 0.1.0
 */
public record Finding(@NotNull FindingKind kind,
                      @NotNull Place place,
                      @NotNull @Unmodifiable List<Mention> names) {

    /**
     * Validates and copies the components.
     *
     * @throws NullPointerException if a component or a name is {@code null}
     */
    @SuppressWarnings("RequireJavadocComplete")
    public Finding {
        Objects.requireNonNull(kind, "kind");
        Objects.requireNonNull(place, "place");
        names = List.copyOf(names);
    }

    /**
     * Returns the finding as a sentence for the person the reading was made for.
     *
     * @param language the language tag, such as {@code de}
     * @return the sentence with its names; English if there is no such language
     * @throws NullPointerException if {@code language} is {@code null}
     */
    @NotNull
    public String text(@NotNull final String language) {
        return Mention.render(this.kind.words().in(language), this.names, document -> true).orElseThrow();
    }
}
