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
import de.splatgames.parison.module.api.extension.Contributed;
import de.splatgames.parison.module.api.extension.ContributionFailure;
import de.splatgames.parison.module.api.extension.ExtensionPoint;
import de.splatgames.parison.module.api.format.ProjectDocuments;
import java.io.IOException;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Supplier;
import java.util.stream.Stream;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Tests services: {@link ServiceRef}, {@link ServiceDefinition}, the guard every caller receives, and
 * {@link Services}.
 *
 * <p>The test hosts are proxies that answer each method by its name, so a test states only the answers it needs.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class ServicesTest {

    /**
     * The publishing test module.
     */
    private static final ModuleId MAPS = ModuleId.of("acme.maps");

    /**
     * The calling test module.
     */
    private static final ModuleId NPC = ModuleId.of("acme.npc");

    /**
     * A module whose service uses the test service.
     */
    private static final ModuleId WORLD = ModuleId.of("acme.world");

    /**
     * The test service.
     */
    private static final ServiceRef<Atlas> ATLAS = ServiceRef.of(MAPS, "atlas", 1, Atlas.class);

    /**
     * The call every test provider receives.
     */
    private static final ServiceCall CALL = ServiceCall.of("project-1", new ServiceCaller("person-1", NPC),
            ProjectDocuments.none());

    @Test
    @DisplayName("a reference has an id with its major, compares by id and interface, and checks its parts")
    void references() {
        assertThat(ATLAS.id()).isEqualTo("acme.maps/atlas@1");
        assertThat(ATLAS.owner()).isEqualTo(MAPS);
        assertThat(ATLAS.name()).isEqualTo("atlas");
        assertThat(ATLAS.major()).isEqualTo(1);
        assertThat(ATLAS.type()).isEqualTo(Atlas.class);
        assertThat(ATLAS).isEqualTo(ServiceRef.of(MAPS, "atlas", 1, Atlas.class))
                .hasSameHashCodeAs(ServiceRef.of(MAPS, "atlas", 1, Atlas.class))
                .isNotEqualTo(ServiceRef.of(MAPS, "atlas", 1, Region.class))
                .isNotEqualTo(ServiceRef.of(MAPS, "atlas", 2, Atlas.class))
                .hasToString("ServiceRef[acme.maps/atlas@1 " + Atlas.class.getName() + "]");
        assertThatThrownBy(() -> ServiceRef.of(MAPS, "Atlas", 1, Atlas.class))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("Invalid service name \"Atlas\"");
        assertThatThrownBy(() -> ServiceRef.of(MAPS, "atlas", 0, Atlas.class))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("majors start at 1");
        assertThatThrownBy(() -> ServiceRef.of(MAPS, "atlas", 1, String.class))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("The type of service acme.maps/atlas@1 is java.lang.String; a service is an interface of "
                        + "the module's API");
        assertThatThrownBy(() -> ServiceRef.of(null, "atlas", 1, Atlas.class)).isInstanceOf(NullPointerException.class);
    }

    @Test
    @DisplayName("a definition takes a version of its major, with or without the patch")
    void definitions() {
        final ServiceDefinition<Atlas> definition = ServiceDefinition.of(ATLAS, "1.2", call -> fixed());

        assertThat(definition.ref()).isEqualTo(ATLAS);
        assertThat(definition.version()).hasToString("1.2.0");
        assertThat(ServiceDefinition.of(ATLAS, "1.2.3", call -> fixed()).version()).hasToString("1.2.3");
        assertThat(definition).hasToString("ServiceDefinition[acme.maps/atlas@1 1.2.0]");
        assertThatThrownBy(() -> ServiceDefinition.of(ATLAS, "2.0", call -> fixed()))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("The service acme.maps/atlas@1 is published in version 2.0; its version starts with its "
                        + "major, 1");
        assertThatThrownBy(() -> ServiceDefinition.of(ATLAS, "one", call -> fixed()))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> ServiceDefinition.of(ATLAS, "1.0", null)).isInstanceOf(NullPointerException.class);
    }

    @Test
    @DisplayName("the provider receives the call, and a guard, not the host's object, reaches the caller")
    void opensForTheCall() {
        final List<ServiceCall> calls = new ArrayList<>();
        final Atlas host = fixed();
        final Atlas atlas = ServiceDefinition.of(ATLAS, "1.0", call -> {
            calls.add(call);
            return host;
        }).open(CALL, failure -> {
            throw new AssertionError(failure.message());
        }).orElseThrow();
        final Object same = atlas;

        assertThat(calls).containsExactly(CALL);
        assertThat(atlas).isNotSameAs(host).hasToString("Service[acme.maps/atlas@1 of acme.maps]");
        assertThat(atlas.equals(same)).isTrue();
        assertThat(atlas.count()).isEqualTo(3);
        assertThat(atlas.names()).containsExactly("Harbor", "Mill");
        assertThat(atlas.hashCode()).isEqualTo(host.hashCode());
        assertThat(CALL.project()).isEqualTo("project-1");
        assertThat(CALL.caller()).isEqualTo(new ServiceCaller("person-1", NPC));
    }

    @Test
    @DisplayName("a provider that throws, returns null or returns another type gives no service and blames the host")
    void containsProviders() {
        final List<ServiceFailure> failures = new ArrayList<>();

        assertThat(ServiceDefinition.of(ATLAS, "1.0", call -> {
            throw new IllegalStateException("no maps");
        }).open(CALL, failures::add)).isEmpty();
        assertThat(ServiceDefinition.of(ATLAS, "1.0", call -> {
            throw new NoClassDefFoundError("acme/maps/Atlas");
        }).open(CALL, failures::add)).isEmpty();
        assertThat(ServiceDefinition.of(ATLAS, "1.0", call -> null).open(CALL, failures::add)).isEmpty();
        assertThat(unchecked().open(CALL, failures::add)).isEmpty();

        assertThat(failures).extracting(ServiceFailure::message).containsExactly(
                "The service acme.maps/atlas@1 of acme.maps failed in open: java.lang.IllegalStateException: no maps",
                "The service acme.maps/atlas@1 of acme.maps failed in open: java.lang.NoClassDefFoundError: "
                        + "acme/maps/Atlas",
                "The service acme.maps/atlas@1 of acme.maps failed in open: java.lang.NullPointerException: the "
                        + "provider returned null",
                "The service acme.maps/atlas@1 of acme.maps failed in open: java.lang.ClassCastException: the "
                        + "provider returned a java.lang.String, not a " + Atlas.class.getName());
        assertThat(failures).allSatisfy(failure -> {
            assertThat(failure.provider()).isEqualTo(MAPS);
            assertThat(failure.service()).isEqualTo("acme.maps/atlas@1");
            assertThat(failure.call()).isEqualTo("open");
        });
    }

    @Test
    @DisplayName("a failing method gives the empty value of its return type and is reported against the host")
    void containsMethods() {
        final List<ServiceFailure> failures = new ArrayList<>();
        final Atlas atlas = open(failing(() -> new IllegalStateException("broken")), failures);

        assertThat(atlas.names()).isEmpty();
        assertThat(atlas.tags()).isEmpty();
        assertThat(atlas.sizes()).isEmpty();
        assertThat(atlas.find("Harbor")).isEmpty();
        assertThat(atlas.biggest()).isEmpty();
        assertThat(atlas.stream()).isEmpty();
        atlas.touch();
        assertThat(failures).extracting(ServiceFailure::call)
                .containsExactly("names", "tags", "sizes", "find", "biggest", "stream", "touch");
        assertThat(failures).allSatisfy(failure -> assertThat(failure.provider()).isEqualTo(MAPS));
    }

    @Test
    @DisplayName("a failing method without an empty value throws a service exception that names the host")
    void throwsWithoutEmptyValue() {
        final List<ServiceFailure> failures = new ArrayList<>();
        final Atlas atlas = open(failing(() -> new NoClassDefFoundError("acme/maps/Grid")), failures);

        assertThatThrownBy(atlas::count).isInstanceOfSatisfying(ServiceException.class, exception -> {
            assertThat(exception.failure()).isEqualTo(failures.getFirst());
            assertThat(exception).hasMessage("The service acme.maps/atlas@1 of acme.maps failed in count: "
                    + "java.lang.NoClassDefFoundError: acme/maps/Grid")
                    .hasCauseInstanceOf(NoClassDefFoundError.class);
        });
        assertThatThrownBy(() -> atlas.region("north")).isInstanceOf(ServiceException.class);
        assertThat(failures).hasSize(2);
    }

    @Test
    @DisplayName("null results and null elements are failures of the host")
    void treatsNullsAsFailures() {
        final List<ServiceFailure> failures = new ArrayList<>();
        final Atlas atlas = open(host((name, arguments) -> switch (name) {
            case "tags" -> new HashSet<>(Arrays.asList("coast", null));
            case "regions" -> Arrays.asList(region("north"), null);
            default -> null;
        }), failures);

        assertThat(atlas.names()).isEmpty();
        assertThat(atlas.tags()).isEmpty();
        assertThat(atlas.regions()).isEmpty();
        assertThatThrownBy(() -> atlas.region("north")).isInstanceOf(ServiceException.class);
        assertThat(failures).extracting(failure -> failure.cause().getMessage()).containsExactly(
                "names returned null", "a collection, map or stream of the result holds null",
                "a collection, map or stream of the result holds null", "region returned null");
    }

    @Test
    @DisplayName("results are snapshots: collections are copied and unmodifiable, streams run inside the guard")
    void snapshotsResults() {
        final List<String> names = new ArrayList<>(List.of("Harbor", "Mill"));
        final Atlas atlas = open(host((name, arguments) -> name.equals("names") ? names : fixedAnswer(name,
                arguments)), new ArrayList<>());

        final List<String> read = atlas.names();
        names.add("Quarry");
        assertThat(read).containsExactly("Harbor", "Mill");
        assertThatThrownBy(() -> read.add("Quarry")).isInstanceOf(UnsupportedOperationException.class);
        assertThatThrownBy(() -> atlas.tags().add("x")).isInstanceOf(UnsupportedOperationException.class);
        assertThatThrownBy(() -> atlas.sizes().put("x", 1)).isInstanceOf(UnsupportedOperationException.class);
        assertThat(atlas.sizes()).containsExactly(Map.entry("Harbor", 4), Map.entry("Mill", 2));
        assertThat(atlas.tags()).containsExactly("coast", "farm");

        final List<ServiceFailure> failures = new ArrayList<>();
        final Atlas lazy = open(host((name, arguments) -> Stream.of("Harbor", "Mill").map(each -> {
            throw new IllegalStateException("lazy " + each);
        })), failures);
        assertThat(lazy.stream()).isEmpty();
        assertThat(failures).singleElement().satisfies(failure -> assertThat(failure.call()).isEqualTo("stream"));
    }

    @Test
    @DisplayName("an interface of the host's API that a method returns is guarded in turn")
    void guardsReturnedViews() {
        final List<ServiceFailure> failures = new ArrayList<>();
        final Atlas atlas = open(fixed(), failures);

        final Region north = atlas.region("north");
        assertThat(north.name()).isEqualTo("north");
        assertThat(north.width()).isEmpty();
        assertThat(atlas.find("Harbor")).get().satisfies(region -> assertThat(region.width()).isEmpty());
        assertThat(atlas.regions()).allSatisfy(region -> assertThat(region.width()).isEmpty());
        assertThat(failures).hasSize(4).allSatisfy(failure -> {
            assertThat(failure.call()).isEqualTo("width");
            assertThat(failure.provider()).isEqualTo(MAPS);
        });
    }

    @Test
    @DisplayName("checked exceptions the interface declares and virtual machine errors pass, a stack overflow does not")
    void passesOtherThrowables() {
        final List<ServiceFailure> failures = new ArrayList<>();
        final Atlas checked = open(failing(() -> new IOException("disk full")), new ArrayList<>());
        final Atlas overflowing = open(failing(StackOverflowError::new), failures);
        final Atlas asserting = open(failing(() -> new AssertionError("assumed")), failures);
        final Atlas exhausted = open(failing(() -> new OutOfMemoryError("heap")), new ArrayList<>());

        assertThatThrownBy(checked::export).isInstanceOf(IOException.class).hasMessage("disk full");
        assertThat(overflowing.names()).isEmpty();
        assertThat(asserting.names()).isEmpty();
        assertThat(failures).extracting(failure -> (Object) failure.cause().getClass())
                .containsExactly(StackOverflowError.class, AssertionError.class);
        assertThatThrownBy(exhausted::names).isInstanceOf(OutOfMemoryError.class);
    }

    @Test
    @DisplayName("services find a definition by reference and version range, and nothing otherwise")
    void findsByRange() {
        final AtomicInteger opened = new AtomicInteger();
        final Services services = Services.of(CALL, List.of(ServiceDefinition.of(ATLAS, "1.2", call -> {
            opened.incrementAndGet();
            return fixed();
        })));

        assertThat(services.find(ATLAS)).isPresent();
        assertThat(services.find(ATLAS, "^1.2")).isPresent();
        assertThat(services.find(ATLAS, "^1.3")).isEmpty();
        assertThat(services.find(ATLAS, ">=1.0.0 <1.2.0")).isEmpty();
        assertThat(services.find(ServiceRef.of(MAPS, "atlas", 1, Region.class))).isEmpty();
        assertThat(services.find(ServiceRef.of(MAPS, "atlas", 2, Atlas.class))).isEmpty();
        assertThat(services.find(ServiceRef.of(NPC, "atlas", 1, Atlas.class))).isEmpty();
        assertThat(opened).hasValue(2);
        assertThat(Services.none().find(ATLAS)).isEmpty();
        assertThat(services).hasToString("Services[ServiceDefinition[acme.maps/atlas@1 1.2.0]]");
        assertThatThrownBy(() -> services.find(ATLAS, "1.x")).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> Services.none().find(ATLAS, "1.x")).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> services.find(null)).isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> Services.of(CALL, List.of(ServiceDefinition.of(ATLAS, "1.0", call -> fixed()),
                ServiceDefinition.of(ATLAS, "1.1", call -> fixed()))))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("The service acme.maps/atlas@1 is given twice");
    }

    /**
     * A provider reaches other modules' services through {@link ServiceCall#services()}, called as its own module.
     */
    @Test
    @DisplayName("a provider reaches the services of other modules through its call, called as its own module")
    void providersReachOtherServices() {
        final ServiceRef<Region> region = ServiceRef.of(WORLD, "region", 1, Region.class);
        final List<ServiceCaller> asked = new ArrayList<>();
        final Services services = Services.of(CALL, List.of(ServiceDefinition.of(ATLAS, "1.0", call -> {
            asked.add(call.caller());
            return fixed();
        }), ServiceDefinition.of(region, "1.0", AtlasRegion::new)));

        assertThat(services.find(region).orElseThrow().name()).isEqualTo("Map of 3");
        assertThat(asked).containsExactly(new ServiceCaller("person-1", WORLD));
        assertThat(CALL.services().find(ATLAS)).as("a call made without services finds none").isEmpty();
        final ServiceCall given = CALL.withServices(services);
        assertThat(given.services()).isSameAs(services);
        assertThat(given.project()).isEqualTo(CALL.project());
        assertThat(given.caller()).isEqualTo(CALL.caller());
        assertThat(given.documents()).isSameAs(CALL.documents());
        assertThat(given.extensions()).isSameAs(CALL.extensions());
        assertThatThrownBy(() -> CALL.withServices(null)).isInstanceOf(NullPointerException.class);
    }

    @Test
    @DisplayName("a contribution that fails because a service failed is not blamed")
    void doesNotBlameContributorsForServices() {
        final List<ContributionFailure> blamed = new ArrayList<>();
        final ExtensionPoint<Counter> point = ExtensionPoint.of(MAPS, "counters", 1, Counter.class);
        final Atlas atlas = open(failing(() -> new IllegalStateException("broken")), new ArrayList<>());
        final Contributed<Counter> contribution = Contributed.of(point, NPC, (Counter) atlas::count)
                .reportingTo(blamed::add);

        assertThat(contribution.call(Counter::count)).isEmpty();
        assertThat(blamed).isEmpty();
    }

    /**
     * Opens a host's object as the guard every caller receives.
     *
     * @param host     the host's object
     * @param failures receives the failures
     * @return the guard
     */
    @NotNull
    private static Atlas open(@NotNull final Atlas host, @NotNull final List<ServiceFailure> failures) {
        return ServiceDefinition.of(ATLAS, "1.0", call -> host).open(CALL, failures::add).orElseThrow();
    }

    /**
     * Returns a test host that answers each method by its name.
     *
     * @param answers the answers
     * @return the host
     */
    @NotNull
    private static Atlas host(@NotNull final Answers answers) {
        return (Atlas) Proxy.newProxyInstance(Atlas.class.getClassLoader(), new Class<?>[] {Atlas.class},
                (proxy, method, arguments) -> method.getDeclaringClass() == Object.class
                        ? identity(proxy, method.getName(), arguments) : answers.answer(method.getName(), arguments));
    }

    /**
     * Answers the methods of {@link Object} for a test proxy by identity.
     *
     * @param proxy     the proxy
     * @param name      the method's name
     * @param arguments the arguments
     * @return the answer
     */
    @NotNull
    @SuppressWarnings("ReferenceEquality") // Test proxies are equal only to themselves.
    static Object identity(@NotNull final Object proxy,
                           @NotNull final String name,
                           @Nullable final Object[] arguments) {
        return switch (name) {
            case "equals" -> arguments != null && proxy == arguments[0];
            case "hashCode" -> System.identityHashCode(proxy);
            default -> "test proxy";
        };
    }

    /**
     * Returns a working test host.
     *
     * @return the host
     */
    @NotNull
    private static Atlas fixed() {
        return host(ServicesTest::fixedAnswer);
    }

    /**
     * Answers a method of the working test host.
     *
     * @param name      the method's name
     * @param arguments the arguments
     * @return the answer
     */
    @Nullable
    private static Object fixedAnswer(@NotNull final String name, @Nullable final Object[] arguments) {
        final Map<String, Integer> sizes = new LinkedHashMap<>();
        sizes.put("Harbor", 4);
        sizes.put("Mill", 2);
        return switch (name) {
            case "count" -> 3;
            case "names" -> new ArrayList<>(List.of("Harbor", "Mill"));
            case "tags" -> new LinkedHashSet<>(List.of("coast", "farm"));
            case "sizes" -> sizes;
            case "find" -> Optional.of(region(String.valueOf(arguments == null ? "" : arguments[0])));
            case "region" -> region(String.valueOf(arguments == null ? "" : arguments[0]));
            case "regions" -> List.of(region("north"), region("south"));
            case "biggest" -> OptionalInt.of(4);
            case "stream" -> Stream.of("Harbor", "Mill");
            default -> null;
        };
    }

    /**
     * Returns a test host whose every method throws.
     *
     * @param failure makes what every method throws
     * @return the host
     */
    @NotNull
    private static Atlas failing(@NotNull final Supplier<? extends Throwable> failure) {
        return (Atlas) Proxy.newProxyInstance(Atlas.class.getClassLoader(), new Class<?>[] {Atlas.class},
                (proxy, method, arguments) -> {
                    if (method.getDeclaringClass() == Object.class) {
                        return identity(proxy, method.getName(), arguments);
                    }
                    throw failure.get();
                });
    }

    /**
     * Returns a region of the test host whose width fails.
     *
     * @param name the region's name
     * @return the region
     */
    @NotNull
    private static Region region(@NotNull final String name) {
        return (Region) Proxy.newProxyInstance(Region.class.getClassLoader(), new Class<?>[] {Region.class},
                (proxy, method, arguments) -> {
                    if (method.getDeclaringClass() == Object.class) {
                        return identity(proxy, method.getName(), arguments);
                    }
                    if (method.getName().equals("name")) {
                        return name;
                    }
                    throw new IllegalStateException("no width");
                });
    }

    /**
     * Returns a definition whose provider returns an object of another type, as a host built against another version
     * of its own API could.
     *
     * @return the definition
     */
    @NotNull
    @SuppressWarnings({"unchecked", "rawtypes"})
    private static ServiceDefinition<Atlas> unchecked() {
        final ServiceProvider provider = call -> "not an atlas";
        return ServiceDefinition.of(ATLAS, "1.0", (ServiceProvider<Atlas>) provider);
    }

    /**
     * Answers the methods of a test host by name.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @FunctionalInterface
    private interface Answers {

        /**
         * Answers one call.
         *
         * @param name      the method's name
         * @param arguments the arguments, or {@code null} for none
         * @return the answer
         * @throws Throwable what the host throws
         */
        @Nullable
        Object answer(@NotNull final String name, @Nullable final Object[] arguments) throws Throwable;
    }

    /**
     * The test service.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public interface Atlas {

        /**
         * Returns a count without an empty value.
         *
         * @return the count
         */
        int count();

        /**
         * Returns names.
         *
         * @return the names
         */
        @NotNull
        List<String> names();

        /**
         * Returns tags.
         *
         * @return the tags
         */
        @NotNull
        Set<String> tags();

        /**
         * Returns sizes by name.
         *
         * @return the sizes
         */
        @NotNull
        Map<String, Integer> sizes();

        /**
         * Finds a region.
         *
         * @param name the name
         * @return the region
         */
        @NotNull
        Optional<Region> find(@NotNull final String name);

        /**
         * Returns a region without an empty value.
         *
         * @param name the name
         * @return the region
         */
        @NotNull
        Region region(@NotNull final String name);

        /**
         * Returns every region.
         *
         * @return the regions
         */
        @NotNull
        List<Region> regions();

        /**
         * Returns the biggest size.
         *
         * @return the size
         */
        @NotNull
        OptionalInt biggest();

        /**
         * Streams the names.
         *
         * @return the names
         */
        @NotNull
        Stream<String> stream();

        /**
         * Does something without a result.
         */
        void touch();

        /**
         * Declares a checked exception.
         *
         * @throws IOException when the test host throws it
         */
        void export() throws IOException;
    }

    /**
     * A contribution that counts through a service.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public interface Counter {

        /**
         * Counts.
         *
         * @return the count
         */
        int count();
    }

    /**
     * A view the test service returns.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public interface Region {

        /**
         * Returns the name.
         *
         * @return the name
         */
        @NotNull
        String name();

        /**
         * Returns the width.
         *
         * @return the width
         */
        @NotNull
        OptionalInt width();
    }

    /**
     * A region that names itself after the atlas its call finds among other modules' services.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class AtlasRegion implements Region {

        /**
         * The call that opened the region.
         */
        @NotNull
        private final ServiceCall opened;

        /**
         * Creates the region.
         *
         * @param opened the call that opened the region
         */
        private AtlasRegion(@NotNull final ServiceCall opened) {
            this.opened = opened;
        }

        /**
         * Names the region after the atlas it finds.
         *
         * @return the name
         */
        @NotNull
        @Override
        public String name() {
            return "Map of " + this.opened.services().find(ATLAS).map(Atlas::count).orElse(0);
        }

        /**
         * Answers no width.
         *
         * @return nothing
         */
        @NotNull
        @Override
        public OptionalInt width() {
            return OptionalInt.empty();
        }
    }
}
