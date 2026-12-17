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

import de.splatgames.aether.datafixers.api.DataVersion;
import de.splatgames.aether.datafixers.api.TypeReference;
import de.splatgames.parison.module.api.ModuleDefinition;
import de.splatgames.parison.module.api.ModuleDefinitionException;
import de.splatgames.parison.module.api.ModuleId;
import de.splatgames.parison.module.api.ModuleSpec;
import de.splatgames.parison.module.api.ParisonModule;
import de.splatgames.parison.module.api.fixture.TestBootstraps;
import de.splatgames.parison.module.api.payload.PayloadDefinition;
import de.splatgames.parison.module.api.payload.PayloadType;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Tests the declaration of services and payload types in a module definition.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class ServiceDeclarationTest {

    /**
     * The id of the test module.
     */
    private static final ModuleId NPC = ModuleId.of("acme.npc");

    /**
     * A service of the test module.
     */
    private static final ServiceRef<Roster> ROSTER = ServiceRef.of(NPC, "roster", 1, Roster.class);

    /**
     * A payload type of the test module.
     */
    private static final PayloadType SPOT = PayloadType.of(NPC, "spot");

    @Test
    @DisplayName("a module publishes services without calling their providers, and their packages are API packages")
    void publishesServices() {
        final AtomicInteger opened = new AtomicInteger();
        final ServiceRef<Roster> second = ServiceRef.of(NPC, "roster", 2, Roster.class);
        final ModuleDefinition npc = ModuleDefinition.of(module -> {
            identity(module);
            module.service(ROSTER, "1.3", call -> {
                opened.incrementAndGet();
                return () -> List.of();
            }).service(second, "2.0.1", call -> () -> List.of());
        });

        assertThat(npc.services()).extracting(definition -> (Object) definition.ref())
                .containsExactly(ROSTER, second);
        assertThat(npc.services()).extracting(definition -> definition.version().toString())
                .containsExactly("1.3.0", "2.0.1");
        assertThat(npc.apiPackages()).containsExactly(Roster.class.getPackageName());
        assertThat(opened).hasValue(0);
        assertThat(npc.payloads()).isEmpty();
    }

    @Test
    @DisplayName("reports foreign, repeated, misversioned and non-public services")
    void reportsServiceProblems() {
        final List<String> problems = problems(module -> {
            identity(module);
            module.service(ServiceRef.of(ModuleId.of("acme.maps"), "roster", 1, Roster.class), "1.0",
                    call -> () -> List.of());
            module.service(ROSTER, "1.0", call -> () -> List.of());
            module.service(ROSTER, "1.1", call -> () -> List.of());
            module.service(ServiceRef.of(NPC, "cast", 1, Roster.class), "2.0", call -> () -> List.of());
            module.service(ServiceRef.of(NPC, "hidden", 1, Hidden.class), "1.0", call -> new Hidden() { });
            module.service(ServiceRef.of(NPC, "names", 1, Runnable.class), "1.0", call -> () -> { });
        });

        assertThat(problems).containsExactly(
                "The service acme.maps/roster@1 belongs to module acme.maps, not to acme.npc; a module publishes only "
                        + "its own services, created with ServiceRef.of(acme.npc, ...)",
                "The service acme.npc/roster@1 is published more than once; publish each service once",
                "The version \"2.0\" of service acme.npc/cast@1 is not valid: The service acme.npc/cast@1 is published "
                        + "in version 2.0; its version starts with its major, 1; publish it as 1.0, 1.1 and so on",
                "The interface " + Hidden.class.getName() + " of service acme.npc/hidden@1 is not a public class of "
                        + "the module; declare it in the module's API package",
                "The interface java.lang.Runnable of service acme.npc/names@1 is not a public class of the module; "
                        + "declare it in the module's API package");
    }

    @Test
    @DisplayName("a module declares payload types with their data, checked like a document type's data")
    void declaresPayloads() {
        final ModuleDefinition npc = ModuleDefinition.of(module -> {
            identity(module);
            module.payload(SPOT, new DataVersion(2), TestBootstraps.schemas(SPOT.typeReference(), 1, 2));
        });

        assertThat(npc.payloads()).singleElement().satisfies(payload -> {
            assertThat(payload.type()).isEqualTo(SPOT);
            assertThat(payload.current()).isEqualTo(new DataVersion(2));
        });
        assertThat(npc.payloads()).extracting(PayloadDefinition::toString)
                .containsExactly("PayloadDefinition[acme.npc:spot 2]");
    }

    @Test
    @DisplayName("reports foreign and repeated payload types and data that breaks the rules")
    void reportsPayloadProblems() {
        final List<String> problems = problems(module -> {
            identity(module);
            module.payload(PayloadType.of(ModuleId.of("acme.maps"), "spot"), new DataVersion(1),
                    TestBootstraps.schemas(SPOT.typeReference(), 1));
            module.payload(SPOT, new DataVersion(1), TestBootstraps.schemas(SPOT.typeReference(), 1));
            module.payload(SPOT, new DataVersion(1), TestBootstraps.schemas(SPOT.typeReference(), 1));
            module.payload(PayloadType.of(NPC, "zero"), new DataVersion(0), TestBootstraps.schemas(
                    PayloadType.of(NPC, "zero").typeReference(), 1));
            module.payload(PayloadType.of(NPC, "elsewhere"), new DataVersion(2), TestBootstraps.schemas(
                    new TypeReference("acme.npc:other"), 1, 2));
            module.payload(PayloadType.of(NPC, "broken"), new DataVersion(1), TestBootstraps.failing());
        });

        assertThat(problems).containsExactly(
                "The payload type acme.maps:spot belongs to module acme.maps, not to acme.npc; create it with "
                        + "PayloadType.of(acme.npc, ...)",
                "The payload type acme.npc:spot is declared more than once",
                "Payload type acme.npc:zero declares data version 0; data versions start at 1",
                "The fix v2 of payload type acme.npc:elsewhere is registered under acme.npc:other; register it under "
                        + "the payload type's typeReference()",
                "The bootstrap of payload type acme.npc:broken failed: java.lang.IllegalStateException: "
                        + "broken");
    }

    /**
     * Declares the test module's identity.
     *
     * @param module the specification
     */
    private static void identity(@NotNull final ModuleSpec module) {
        module.id(NPC).version("1.0.0").requiresHost("^0.1").displayName("Characters");
    }

    /**
     * Returns the problems of a declaration.
     *
     * @param module the declaration
     * @return the problems, in order
     */
    @NotNull
    private static List<String> problems(@NotNull final ParisonModule module) {
        try {
            ModuleDefinition.of(module);
        } catch (final ModuleDefinitionException exception) {
            return exception.problems();
        }
        throw new AssertionError("The declaration has no problems");
    }

    /**
     * A service interface of the test module.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public interface Roster {

        /**
         * Returns the names.
         *
         * @return the names
         */
        @NotNull
        List<String> names();
    }

    /**
     * A service interface that is not public.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    interface Hidden {
    }
}
