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

package de.splatgames.parison.cutscene.api.step;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;

import de.splatgames.aether.datafixers.api.DataVersion;
import de.splatgames.parison.module.api.LocalizedText;
import de.splatgames.parison.module.api.ModuleId;
import de.splatgames.parison.module.api.field.Field;
import de.splatgames.parison.module.api.field.FieldSchema;
import de.splatgames.parison.module.api.field.FieldType;
import de.splatgames.parison.module.api.payload.ContributedPayload;
import de.splatgames.parison.module.api.payload.PayloadType;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import tools.jackson.databind.json.JsonMapper;

/**
 * A component is written as Java writes it and stored as a form names its field.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class StoredNamesTest {

    private static final PayloadType GLIDE = PayloadType.of(ModuleId.of("toy.steps"), "glide");

    @ParameterizedTest
    @CsvSource({"who, who", "durationMs, duration_ms", "firstStopX, first_stop_x", "mapURL, map_url",
            "URLPart, url_part", "step2Go, step2_go", "a, a", "already_so, already_so"})
    @DisplayName("every word of a component's name becomes a word of the stored name")
    void names(@NotNull final String component, @NotNull final String stored) {
        assertThat(StoredNames.of(component)).isEqualTo(stored);
        assertThat(StoredNames.of(stored)).as("a stored name stays").isEqualTo(stored);
    }

    @Test
    @DisplayName("records inside records, lists, maps and Optionals are stored the same way, the keys of a map stay")
    void nestedRecords() {
        final StepType<Glide> type = StepType.of(GLIDE, 1, Glide.class);
        final Glide glide = new Glide(250, new Stop(3), Optional.of(new Stop(4)), List.of(new Stop(5), new Stop(6)),
                Map.of("atHome", new Stop(7)));
        final ContributedPayload step = type.step(glide);
        assertThat(step.data()).isEqualTo(JsonMapper.shared().readTree("""
                {"duration_ms": 250, "first_stop": {"wait_ms": 3}, "last_stop": {"wait_ms": 4},
                 "all_stops": [{"wait_ms": 5}, {"wait_ms": 6}], "by_name": {"atHome": {"wait_ms": 7}}}"""));
        assertThat(type.read(step)).contains(glide);
        final Glide bare = new Glide(0, new Stop(0), Optional.empty(), List.of(), Map.of());
        assertThat(type.read(type.step(bare))).contains(bare);
    }

    @Test
    @DisplayName("two components that are stored under one name are refused where the type is made, nested too")
    void clash() {
        final String message = "\"waitMs\" and \"wait_ms\" of the record Twice are both stored as \"wait_ms\"."
                + " Rename one of them.";
        assertThatIllegalArgumentException().isThrownBy(() -> StepType.of(GLIDE, 1, Twice.class))
                .withMessage(message);
        assertThatIllegalArgumentException().isThrownBy(() -> StepType.of(GLIDE, 1, Around.class))
                .withMessage(message);
    }

    @Test
    @DisplayName("the form names its fields as they are stored, and a message says which name that is")
    void formUsesStoredNames() {
        final StepType<Stop> type = StepType.of(GLIDE, 1, Stop.class);
        final StepKind kind = StepKind.of(type, LocalizedText.of("Glide")).fields(schema("wait_ms")).changesNothing();
        assertThat(kind.missing(type.step(new Stop(1)))).isEmpty();
        assertThatIllegalArgumentException().isThrownBy(() -> StepKind.of(type, LocalizedText.of("Glide"))
                .fields(schema("waiting")).changesNothing())
                .withMessageContaining("\"waitMs\" of the record Stop has no field \"wait_ms\" in the form");
    }

    @Test
    @DisplayName("a step whose mandatory field is empty is unfinished: it says what it lacks and stays as it is")
    void unfinished() {
        final StepType<Slide> type = StepType.of(GLIDE, 1, Slide.class);
        final Field wait = Field.of("wait_ms", LocalizedText.of("Wait"), FieldType.INT).asMandatory();
        final StepKind kind = StepKind.of(type, LocalizedText.of("Slide")).fields(FieldSchema.of(
                Field.of("duration_ms", LocalizedText.of("Duration"), FieldType.INT).asMandatory(),
                Field.of("first_stop", LocalizedText.of("First stop"), FieldType.group(wait)).asMandatory(),
                Field.of("last_stop", LocalizedText.of("Last stop"), FieldType.group(wait)))).changesNothing();
        assertThat(missing(kind, "{\"first_stop\": {\"wait_ms\": 3}}")).containsExactly("duration_ms");
        assertThat(missing(kind, "{\"duration_ms\": 1, \"first_stop\": {}}")).as("the field people see")
                .containsExactly("first_stop");
        assertThat(missing(kind, "{\"duration_ms\": 1}")).containsExactly("first_stop");
        assertThat(missing(kind, "{\"duration_ms\": 1, \"first_stop\": {\"wait_ms\": 3}}")).isEmpty();
        final ContributedPayload step = payload("{}");
        assertThat(kind.texts(step)).isEmpty();
        assertThat(type.read(step)).isEmpty();
    }

    @NotNull
    private static List<String> missing(@NotNull final StepKind kind, @NotNull final String data) {
        return kind.missing(payload(data)).stream().map(Field::id).toList();
    }

    @NotNull
    private static ContributedPayload payload(@NotNull final String data) {
        return new ContributedPayload(GLIDE, new DataVersion(1), JsonMapper.shared().readTree(data));
    }

    @NotNull
    private static FieldSchema schema(@NotNull final String field) {
        return FieldSchema.of(Field.of(field, LocalizedText.of(field), FieldType.INT).asMandatory());
    }

    /**
     * A step with records at every place one may stand.
     *
     * @param durationMs how long
     * @param firstStop  a record
     * @param lastStop   an optional record
     * @param allStops   records in a list
     * @param byName     records in a map
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record Glide(int durationMs, @NotNull Stop firstStop, @NotNull Optional<Stop> lastStop,
                        @NotNull List<Stop> allStops, @NotNull Map<String, Stop> byName) {
    }

    /**
     * A step with a mandatory record and an optional one.
     *
     * @param durationMs how long
     * @param firstStop  the mandatory record
     * @param lastStop   the optional record
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record Slide(int durationMs, @NotNull Stop firstStop, @NotNull Optional<Stop> lastStop) {
    }

    /**
     * A record inside.
     *
     * @param waitMs how long
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record Stop(int waitMs) {
    }

    /**
     * A record with two names that are stored alike.
     *
     * @param waitMs  one
     * @param wait_ms the other
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @SuppressWarnings("checkstyle:RecordComponentName")
    public record Twice(int waitMs, int wait_ms) {
    }

    /**
     * A record with such a record inside a list.
     *
     * @param stops the records
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record Around(@NotNull List<Twice> stops) {
    }
}
