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

package de.splatgames.parison.module.api.check;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import de.splatgames.parison.module.api.document.DocumentPath;
import de.splatgames.parison.module.api.extension.Extensions;
import de.splatgames.parison.module.api.format.ProjectDocuments;
import de.splatgames.parison.module.api.reference.DocumentRef;
import de.splatgames.parison.module.api.service.Services;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Tests the check contexts a module's tests make.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class CheckContextTest {

    @Test
    @DisplayName("a context made for a test holds what it was given and hands every report on, in order")
    void holdsAndReports() {
        final List<Problem> problems = new ArrayList<>();
        final ProjectDocuments documents = ProjectDocuments.of(List.of());
        final CheckContext context = CheckContext.of(documents, problems::add);
        final Place place = Place.of(DocumentRef.of("019a"), DocumentPath.parse("/name"));
        final Problem first = Problem.error("a", place, "first");
        final Problem second = Problem.info("b", place, "second");

        context.report(first);
        context.report(second);

        assertThat(problems).containsExactly(first, second);
        assertThat(context.project()).isEqualTo("project");
        assertThat(context.documents()).isSameAs(documents);
        final Services services = Services.none();
        final Extensions extensions = Extensions.none();
        final CheckContext full = CheckContext.of("p1", documents, services, extensions, problems::add);
        assertThat(full.project()).isEqualTo("p1");
        assertThat(full.services()).isSameAs(services);
        assertThat(full.extensions()).isSameAs(extensions);
    }

    @Test
    @DisplayName("a context reads a file by its project path, whatever the case and form of its names")
    void readsFilesByPath() {
        final ProjectDocuments documents = ProjectDocuments.of(List.of());
        final byte[] settings = "{\"box\":1}".getBytes(StandardCharsets.UTF_8);
        final CheckContext context = CheckContext.of("p1", documents, Services.none(), Extensions.none(),
                Map.of("UI/ui.json", settings), problem -> { });

        assertThat(context.file("ui/UI.json")).hasValueSatisfying(bytes -> assertThat(bytes).isEqualTo(settings));
        assertThat(context.file("./ui//ui.json")).hasValueSatisfying(bytes -> assertThat(bytes).isEqualTo(settings));
        assertThat(context.file("ui/missing.json")).isEmpty();
        assertThat(context.file("../ui/ui.json")).isEmpty();
        assertThat(context.file("/ui/ui.json")).isEmpty();
        assertThat(CheckContext.of(documents, problem -> { }).file("ui/ui.json")).isEmpty();
        context.file("ui/ui.json").orElseThrow()[0] = 0;
        assertThat(context.file("ui/ui.json")).hasValueSatisfying(bytes -> assertThat(bytes).isEqualTo(settings));
        assertThat(settings[0]).isEqualTo((byte) '{');
    }

    @Test
    @DisplayName("refuses null arguments and null reports")
    void refusesNull() {
        final ProjectDocuments documents = ProjectDocuments.of(List.of());
        assertThatThrownBy(() -> CheckContext.of(null, problem -> { }))
                .isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> CheckContext.of(documents, problem -> { }).report(null))
                .isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> CheckContext.of(documents, problem -> { }).file(null))
                .isInstanceOf(NullPointerException.class);
    }
}
