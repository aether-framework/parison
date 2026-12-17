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

package de.splatgames.parison.server.content.document.service.parts;

import static org.assertj.core.api.Assertions.assertThat;

import de.splatgames.parison.server.content.document.persistence.ObjectNameStore;
import java.util.Collections;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

/**
 * Tests what the name index of objects keeps of a bucket, how texts are folded and the pattern a search compares.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class ObjectSearchTest {

    /**
     * Reads JSON for the tests.
     */
    private static final JsonMapper MAPPER = JsonMapper.builder().build();

    /**
     * A valid object id.
     */
    private static final String ID = "019a0000-0000-7000-8000-000000000001";

    @Test
    @DisplayName("an object keeps its name, class, display name and anchor, and its folded texts")
    void readsObjects() {
        final List<ObjectNameStore.Row> rows = ObjectSearch.rows("objects/ground/0,0", "objects", "ground",
                MAPPER.readTree("{\"" + ID + "\":{\"name\":\"chimney_market_inn\",\"type\":\"Door\",\"x\":1.5,"
                        + "\"y\":-2,\"properties\":[{\"name\":\"title\",\"value\":\"  Market Inn \"}]}}"));

        assertThat(rows).containsExactly(new ObjectNameStore.Row("objects/ground/0,0", ID, "objects", "ground", 1.5,
                -2.0, "chimney_market_inn", "Door", "Market Inn",
                "chimney_market_inn\ndoor\nmarket inn\nchimney market inn"));
    }

    @Test
    @DisplayName("the display name is the first non-blank text of displayName, display_name, title, label")
    void displayNames() {
        assertThat(ObjectSearch.displayName(MAPPER.readTree("{\"label\":\"L\",\"title\":\" \",\"display_name\":"
                + "\"D\"}"))).isEqualTo("D");
        assertThat(ObjectSearch.displayName(MAPPER.readTree("[{\"name\":\"label\",\"value\":\"L\"},{\"name\":"
                + "\"displayName\",\"type\":\"int\",\"value\":\"7\"},{\"name\":\"title\",\"type\":\"string\","
                + "\"value\":\"T\"}]"))).isEqualTo("T");
        assertThat(ObjectSearch.displayName(MAPPER.readTree("{\"title\":3}"))).isNull();
        assertThat(ObjectSearch.displayName(null)).isNull();
    }

    @Test
    @DisplayName("unreadable objects and buckets are left out and marked, never thrown")
    void marksUnreadable() {
        final List<ObjectNameStore.Row> rows = ObjectSearch.rows("objects/a/0,0", "objects", "a", MAPPER.readTree(
                "{\"" + ID + "\":{\"name\":\"ok\",\"x\":0,\"y\":0},\"bad\":[1],\"" + "x".repeat(65) + "\":{\"x\":0,"
                        + "\"y\":0},\"noAnchor\":{\"name\":\"n\",\"x\":\"1\",\"y\":0},\"\":{\"x\":0,\"y\":0}}"));

        assertThat(rows).extracting(ObjectNameStore.Row::objectId).containsExactly(ID, ObjectNameStore.MARKER);
        assertThat(rows.getLast().searchText()).isNull();
        assertThat(ObjectSearch.rows("objects/a/0,0", "objects", "a", MAPPER.readTree("[1]")))
                .containsExactly(ObjectNameStore.Row.marker("objects/a/0,0", "objects", "a"));
        assertThat(ObjectSearch.rows("objects/a/0,0", "objects", "a", null)).hasSize(1);
        assertThat(ObjectSearch.rows("objects/a/0,0", "objects", "a", MAPPER.readTree("{}"))).isEmpty();
    }

    @Test
    @DisplayName("texts and queries fold alike: case, sharp s, composed and decomposed umlauts, Japanese")
    void folds() {
        assertThat(ObjectSearch.fold("STRASSE")).isEqualTo(ObjectSearch.fold("Straße"));
        assertThat(ObjectSearch.fold("Brücke")).isEqualTo(ObjectSearch.fold("BRÜCKE"));
        assertThat(ObjectSearch.fold("東京駅")).isEqualTo("東京駅");
        assertThat(ObjectSearch.likePattern("  Straße ")).isEqualTo("%strasse%");
        assertThat(ObjectSearch.likePattern("100% a_b!")).isEqualTo("%100!% a!_b!!%");
    }

    @Test
    @DisplayName("long texts are cut, never inside a surrogate pair, and fit the columns")
    void cutsTexts() {
        final String name = "a".repeat(254) + "😀" + "b".repeat(100);
        final List<ObjectNameStore.Row> rows = ObjectSearch.rows("objects/a/0,0", "objects", "a", MAPPER.readTree(
                "{\"" + ID + "\":{\"name\":\"" + name + "\",\"type\":\"" + "T".repeat(400) + "\",\"x\":0,\"y\":0,"
                        + "\"properties\":{\"label\":\"" + "ß".repeat(400) + "\"}}}"));

        final ObjectNameStore.Row row = rows.getFirst();
        assertThat(row.name()).isEqualTo("a".repeat(254));
        assertThat(row.type()).hasSize(ObjectSearch.MAX_TEXT);
        assertThat(row.displayName()).hasSize(ObjectSearch.MAX_TEXT);
        assertThat(row.searchText()).hasSizeLessThanOrEqualTo(1024);
        assertThat(ObjectSearch.cut("ab", 5)).isEqualTo("ab");
    }

    @Test
    @DisplayName("names written for machines read as words")
    void words() {
        assertThat(ObjectSearch.words("chimney_market-inn")).isEqualTo("chimney market inn");
        assertThat(ObjectSearch.words("oldWell2Gate")).isEqualTo("old Well2 Gate");
        assertThat(ObjectSearch.words("Plain name")).isEqualTo("Plain name");
    }

    @Test
    @DisplayName("an explicit layer list is bounded; leaving it out never is")
    void layerBound() {
        assertThat(ObjectSearch.layerProblem(null)).isNull();
        assertThat(ObjectSearch.layerProblem(Collections.nCopies(ObjectSearch.MAX_LAYERS, "a"))).isNull();
        assertThat(ObjectSearch.layerProblem(Collections.nCopies(ObjectSearch.MAX_LAYERS + 1, "a")))
                .contains("Leave the layers out");
        assertThat(ObjectSearch.layerProblem(List.of("a/b"))).contains("no valid layer id");
    }
}
