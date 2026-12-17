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
package de.splatgames.parison.module.api.tool.internal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import de.splatgames.parison.module.api.ModuleId;
import de.splatgames.parison.module.api.resource.ResourceContent;
import de.splatgames.parison.module.api.resource.ResourceDefinition;
import de.splatgames.parison.module.api.resource.ResourceRef;
import de.splatgames.parison.module.api.resource.ResourceUri;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Random;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Tests matching and building resource paths from templates: every value survives the round trip, nothing else
 * matches, and the overlap check agrees with a brute-force search for a common path.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class ResourceTemplatesTest {

    /**
     * The module of the test resources.
     */
    private static final ModuleId MODULE = ModuleId.of("acme.glossary");

    /**
     * The seeds of the random inputs.
     */
    private static final int SEEDS = 400;

    @Test
    @DisplayName("matches a path and decodes its values; a value may hold any character")
    void matches() {
        final ResourceRef csv = ResourceRef.of(MODULE, "csv", "glossaries/{glossary}.csv", "text/csv");

        assertThat(ResourceTemplates.match(csv, "glossaries/g1.csv")).contains(Map.of("glossary", "g1"));
        assertThat(ResourceTemplates.match(csv, "glossaries/a%2Fb%20c.csv")).contains(Map.of("glossary", "a/b c"));
        assertThat(ResourceTemplates.match(csv, "glossaries/.csv")).isEmpty();
        assertThat(ResourceTemplates.match(csv, "glossaries/a/b.csv")).isEmpty();
        assertThat(ResourceTemplates.match(csv, "glossaries/g1.json")).isEmpty();
        assertThat(ResourceTemplates.match(csv, "glossaries/%zz.csv")).isEmpty();
        assertThat(ResourceTemplates.match(csv, "glossaries/%C3.csv")).isEmpty();
        assertThat(ResourceTemplates.match(csv, "glossaries/ä.csv")).isEmpty();
        assertThat(csv.uri("p1", Map.of("glossary", "Wörter & mehr")).value())
                .isEqualTo("parison://projects/p1/modules/acme.glossary/glossaries/W%C3%B6rter%20%26%20mehr.csv");
        assertThatThrownBy(() -> csv.uri("p1", Map.of())).isInstanceOf(IllegalArgumentException.class)
                .hasMessage("The variable glossary of the template glossaries/{glossary}.csv needs a value of at "
                        + "least one character");
        assertThatThrownBy(() -> csv.uri("p1", Map.of("glossary", "g", "table", "t")))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("The template glossaries/{glossary}.csv has no variable table; it has [glossary]");
    }

    @Test
    @DisplayName("every built address parses back into its project, module, path and values")
    void roundTrip() {
        final ResourceRef[] refs = {
            ResourceRef.of(MODULE, "csv", "glossaries/{glossary}.csv", "text/csv"),
            ResourceRef.of(MODULE, "pair", "{a}-{b}/x", "text/plain"),
            ResourceRef.of(MODULE, "deep", "t/{table}/rows/{row}", "application/json"),
            ResourceRef.of(MODULE, "same", "{a}/{a}", "text/plain"),
        };
        final String alphabet = "ab-_.~/ %?#{}+日é\u0000";
        for (int seed = 0; seed < SEEDS; seed++) {
            final Random random = new Random(seed);
            final ResourceRef ref = refs[random.nextInt(refs.length)];
            final Map<String, String> values = new HashMap<>();
            for (final String variable : ref.variables()) {
                values.computeIfAbsent(variable, name -> text(random, alphabet));
            }
            final ResourceUri uri = ref.uri("p" + seed, values);

            assertThat(uri.project()).as("seed %d", seed).isEqualTo("p" + seed);
            assertThat(uri.module()).as("seed %d", seed).contains(MODULE.value());
            assertThat(uri.document()).as("seed %d", seed).isEmpty();
            final Optional<Map<String, String>> matched = ResourceTemplates.match(ref,
                    uri.modulePath().orElseThrow());
            if (ref.uriTemplate().equals("{a}-{b}/x") && values.get("a").contains("-")) {
                // The earlier variable takes as few characters as it can, so a "-" in it moves to the later one.
                assertThat(matched).as("seed %d", seed).isPresent();
                assertThat(matched.orElseThrow().get("a") + "-" + matched.orElseThrow().get("b"))
                        .isEqualTo(values.get("a") + "-" + values.get("b"));
            } else {
                assertThat(matched).as("seed %d", seed).contains(Map.copyOf(values));
            }
        }
    }

    @Test
    @DisplayName("finds overlapping templates exactly when some short path matches both")
    void overlap() {
        assertThat(ResourceTemplates.overlap("t/{a}.csv", "t/{b}")).isTrue();
        assertThat(ResourceTemplates.overlap("t/{a}.csv", "t/{b}.json")).isFalse();
        assertThat(ResourceTemplates.overlap("t/{a}", "t/{a}/x")).isFalse();
        assertThat(ResourceTemplates.overlap("{a}x", "x{b}")).isTrue();
        final String[] pieces = {"a", "b", "{v}"};
        for (int seed = 0; seed < SEEDS; seed++) {
            final Random random = new Random(seed);
            final String one = template(random, pieces);
            final String other = template(random, pieces);
            final boolean witness = commonPath(one, other);

            assertThat(ResourceTemplates.overlap(one, other)).as("seed %d: %s and %s", seed, one, other)
                    .isEqualTo(witness);
        }
    }

    @Test
    @DisplayName("reports two resources of a module whose templates can match one address")
    void checksDistinct() {
        final List<String> problems = new ArrayList<>();
        ResourceTemplates.checkDistinct(List.of(definition("csv", "t/{a}.csv"), definition("any", "t/{b}"),
                definition("json", "t/{c}.json")), problems);

        assertThat(problems).hasSize(2).allSatisfy(problem -> assertThat(problem).contains("can match the same"));
    }

    /**
     * Declares resources with a template, for the overlap check.
     *
     * @param name     the name
     * @param template the template
     * @return the definition
     */
    @NotNull
    private static ResourceDefinition definition(@NotNull final String name, @NotNull final String template) {
        return new ResourceDefinition(ResourceRef.of(MODULE, name, template, "text/plain"), name, name,
                (call, variables) -> ResourceContent.text("", "text/plain"));
    }

    /**
     * Draws a random text of one to four characters.
     *
     * @param random   the source of randomness
     * @param alphabet the characters to draw from
     * @return the text
     */
    @NotNull
    private static String text(@NotNull final Random random, @NotNull final String alphabet) {
        final StringBuilder text = new StringBuilder();
        final int length = 1 + random.nextInt(4);
        for (int index = 0; index < length; index++) {
            text.append(alphabet.charAt(random.nextInt(alphabet.length())));
        }
        return text.toString();
    }

    /**
     * Draws a random one-segment template of literals and variables, each variable with a name of its own.
     *
     * @param random the source of randomness
     * @param pieces the pieces to draw from
     * @return the template
     */
    @NotNull
    private static String template(@NotNull final Random random, @NotNull final String[] pieces) {
        final StringBuilder template = new StringBuilder();
        final int length = 1 + random.nextInt(4);
        for (int index = 0; index < length; index++) {
            final String piece = pieces[random.nextInt(pieces.length)];
            template.append(piece.equals("{v}") ? "{v" + index + "}" : piece);
        }
        return template.toString();
    }

    /**
     * Searches every path of the letters {@code a} and {@code b} up to eight characters for one both templates match.
     *
     * @param one   a template
     * @param other another template
     * @return {@code true} if such a path exists
     */
    private static boolean commonPath(@NotNull final String one, @NotNull final String other) {
        final ResourceRef first = ResourceRef.of(MODULE, "first", one, "text/plain");
        final ResourceRef second = ResourceRef.of(MODULE, "second", other, "text/plain");
        for (int length = 1; length <= 8; length++) {
            for (int bits = 0; bits < (1 << length); bits++) {
                final StringBuilder path = new StringBuilder();
                for (int index = 0; index < length; index++) {
                    path.append((bits >> index & 1) == 0 ? 'a' : 'b');
                }
                if (ResourceTemplates.match(first, path.toString()).isPresent()
                        && ResourceTemplates.match(second, path.toString()).isPresent()) {
                    return true;
                }
            }
        }
        return false;
    }
}
