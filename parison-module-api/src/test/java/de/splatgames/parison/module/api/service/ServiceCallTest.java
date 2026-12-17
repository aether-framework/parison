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

package de.splatgames.parison.module.api.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import de.splatgames.parison.module.api.ModuleId;
import de.splatgames.parison.module.api.action.HeldElsewhere;
import de.splatgames.parison.module.api.document.DocumentType;
import de.splatgames.parison.module.api.extension.Contributed;
import de.splatgames.parison.module.api.extension.Extensions;
import de.splatgames.parison.module.api.fixture.maps.api.MapsApi;
import de.splatgames.parison.module.api.fixture.maps.api.SpawnKind;
import de.splatgames.parison.module.api.format.ProjectDocuments;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Tests of the calls {@link ServiceCall#of} makes, and of the contributions a call carries.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class ServiceCallTest {

    /**
     * The calling module.
     */
    @NotNull
    private static final ServiceCaller CALLER = new ServiceCaller("person-1", ModuleId.of("acme.npc"));

    @Test
    @DisplayName("a call carries the contributions it is given, and none by default")
    void carriesContributions() {
        final Contributed<SpawnKind> kind = Contributed.of(MapsApi.SPAWN_KINDS, ModuleId.of("acme.npc"),
                (SpawnKind) () -> "NPC");
        final ServiceCall call = ServiceCall.of("p1", CALLER, ProjectDocuments.none(),
                Extensions.from(List.of(kind)));

        assertThat(call.extensions().of(MapsApi.SPAWN_KINDS)).extracting(contribution -> contribution.extension()
                .label()).containsExactly("NPC");
        assertThat(ServiceCall.of("p1", CALLER, ProjectDocuments.none()).extensions().of(MapsApi.SPAWN_KINDS))
                .isEmpty();
        assertThatThrownBy(() -> ServiceCall.of("p1", CALLER, ProjectDocuments.none(), null))
                .isInstanceOf(NullPointerException.class);
    }

    /**
     * A document type of the host.
     */
    @NotNull
    private static final DocumentType<String> PINS = DocumentType.of(MapsApi.ID, "pins", String.class);

    /**
     * A document type of the calling module, which a service of another module may not ask about.
     */
    @NotNull
    private static final DocumentType<String> NOTES = DocumentType.of(ModuleId.of("acme.npc"), "notes",
            String.class);

    @Test
    @DisplayName("a call answers nowhere by default, and the answer it is given through every later step")
    void answersWhereSomethingIsHeld() {
        final ServiceCall plain = ServiceCall.of("p1", CALLER, ProjectDocuments.none());
        final ServiceCall hidden = plain.withElsewhere(HeldElsewhere.HIDDEN).withServices(Services.none());

        assertThat(plain.elsewhere(PINS, map -> true)).isEqualTo(HeldElsewhere.NOWHERE);
        assertThat(hidden.elsewhere(PINS, map -> true)).isEqualTo(HeldElsewhere.HIDDEN);
        assertThat(hidden.project()).isEqualTo("p1");
        assertThatThrownBy(() -> plain.withElsewhere(null)).isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> hidden.elsewhere(PINS, null)).isInstanceOf(NullPointerException.class);
    }

    @Test
    @DisplayName("a service opened for a call asks about its own module's types and is refused another module's")
    void refusesTypesOfAnotherModule() {
        final AtomicReference<ServiceCall> opened = new AtomicReference<>();
        final ServiceRef<Probe> probe = ServiceRef.of(MapsApi.ID, "probe", 1, Probe.class);
        final Services services = Services.of(ServiceCall.of("p1", CALLER, ProjectDocuments.none())
                .withElsewhere(HeldElsewhere.HIDDEN), List.of(ServiceDefinition.of(probe, "1.0", call -> {
                    opened.set(call);
                    return () -> 1;
                })));

        assertThat(services.find(probe)).isPresent();
        assertThat(opened.get().elsewhere(PINS, pins -> true)).isEqualTo(HeldElsewhere.HIDDEN);
        assertThatThrownBy(() -> opened.get().elsewhere(NOTES, notes -> true))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("The service may ask only about the documents of acme.maps, not acme.npc:notes");
        assertThat(opened.get().services().find(probe)).isPresent();
        assertThat(opened.get().elsewhere(PINS, pins -> true)).isEqualTo(HeldElsewhere.HIDDEN);
        assertThatThrownBy(() -> opened.get().elsewhere(NOTES, notes -> true))
                .isInstanceOf(IllegalArgumentException.class);
    }

    /**
     * A service that only exists to be opened.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @FunctionalInterface
    public interface Probe {

        /**
         * Answers anything.
         *
         * @return a number
         */
        int answer();
    }
}
