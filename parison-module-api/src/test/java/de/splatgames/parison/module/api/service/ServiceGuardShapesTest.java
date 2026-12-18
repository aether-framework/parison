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
import de.splatgames.parison.module.api.format.ProjectDocuments;
import de.splatgames.parison.module.api.testing.Patience;
import java.lang.reflect.Proxy;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.NavigableSet;
import java.util.Set;
import java.util.SortedMap;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Supplier;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Tests the guard on the return shapes beyond plain collections: futures, functional interfaces, type variables and
 * wildcards, arrays and further collection kinds, equality and arguments passed back to the host, and the guard's
 * lifetime.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class ServiceGuardShapesTest {

    /**
     * The publishing test module.
     */
    private static final ModuleId MAPS = ModuleId.of("acme.maps");

    /**
     * The test service.
     */
    private static final ServiceRef<Shapes> SHAPES = ServiceRef.of(MAPS, "shapes", 1, Shapes.class);

    /**
     * The call every test provider receives.
     */
    private static final ServiceCall CALL = ServiceCall.of("project-1", new ServiceCaller("person-1",
            ModuleId.of("acme.npc")), ProjectDocuments.none());

    /**
     * The host's own array, which a caller must not reach.
     */
    private final Item[] shared = {new ItemRecord("Bram")};

    @Test
    @DisplayName("a future's failure is the host's and fails the caller's future, and its value is guarded")
    void guardsFutures() throws Exception {
        final List<ServiceFailure> failures = new ArrayList<>();
        final Shapes shapes = this.open(failures, new AtomicBoolean(true));

        assertThatThrownBy(() -> shapes.stage().toCompletableFuture().join()).isInstanceOf(CompletionException.class)
                .hasCauseInstanceOf(ServiceException.class);
        assertThat(failures).singleElement().satisfies(failure -> {
            assertThat(failure.call()).isEqualTo("stage");
            assertThat(failure.cause()).hasMessage("async boom");
        });
        final Item later = shapes.later().get(Patience.seconds(5), TimeUnit.SECONDS);
        assertThat(isGuard(later)).isTrue();
        assertThat(later.name()).isEqualTo("Later");
    }

    @Test
    @DisplayName("a functional interface the host returns is guarded, so its later failure is the host's")
    void guardsFunctionalInterfaces() {
        final List<ServiceFailure> failures = new ArrayList<>();
        final Supplier<String> lazy = this.open(failures, new AtomicBoolean(true)).lazy();

        assertThatThrownBy(lazy::get).isInstanceOf(ServiceException.class).hasMessageContaining("lazy boom");
        assertThat(failures).singleElement().satisfies(failure -> assertThat(failure.call()).isEqualTo("get"));
    }

    @Test
    @DisplayName("elements typed by wildcards, type variables and inherited generic methods are guarded")
    void resolvesTypeVariables() {
        final Shapes shapes = this.open(new ArrayList<>(), new AtomicBoolean(true));

        assertThat(shapes.wild()).allSatisfy(item -> assertThat(isGuard(item)).isTrue());
        assertThat(shapes.all()).allSatisfy(item -> assertThat(isGuard(item)).isTrue());
        assertThat(isGuard(shapes.box().get())).isTrue();
        assertThat(isGuard(shapes.anything())).isTrue();
        assertThat(((Item) shapes.anything()).name()).isEqualTo("Anything");
    }

    @Test
    @DisplayName("arrays are copied, so the caller never writes into the host's state, and their elements guarded")
    void copiesArrays() {
        final Shapes shapes = this.open(new ArrayList<>(), new AtomicBoolean(true));

        final Item[] array = shapes.array();
        array[0] = new ItemRecord("Mira");
        final int[] numbers = shapes.numbers();
        numbers[0] = 9;

        assertThat(this.shared[0].name()).isEqualTo("Bram");
        assertThat(isGuard(shapes.array()[0])).isTrue();
        assertThat(shapes.numbers()).containsExactly(1, 2);
    }

    @Test
    @DisplayName("deques, navigable sets and sorted maps are copied and their elements guarded")
    void copiesFurtherCollections() {
        final Shapes shapes = this.open(new ArrayList<>(), new AtomicBoolean(true));

        final Deque<Item> deque = shapes.deque();
        deque.clear();
        assertThat(shapes.deque()).singleElement().satisfies(item -> assertThat(isGuard(item)).isTrue());
        assertThat(shapes.names()).containsExactly("Attic", "Harbor");
        assertThatThrownBy(() -> shapes.names().add("Mill")).isInstanceOf(UnsupportedOperationException.class);
        assertThat(shapes.byName().values()).allSatisfy(item -> assertThat(isGuard(item)).isTrue());
        assertThatThrownBy(() -> shapes.byName().clear()).isInstanceOf(UnsupportedOperationException.class);
    }

    @Test
    @DisplayName("guards of equal host objects are equal, and a guard passed back reaches the host as its own object")
    void comparesAndUnwraps() {
        final Shapes shapes = this.open(new ArrayList<>(), new AtomicBoolean(true));

        final Item first = shapes.one();
        final Item second = shapes.one();

        assertThat(first).isEqualTo(second).hasSameHashCodeAs(second);
        assertThat(Set.of(first)).contains(second);
        assertThat(shapes.same(first)).isTrue();
    }

    @Test
    @DisplayName("a service and what it handed out stop working when their call ends, without blaming the host")
    void expiresWithItsCall() {
        final List<ServiceFailure> failures = new ArrayList<>();
        final AtomicBoolean active = new AtomicBoolean(true);
        final Shapes shapes = this.open(failures, active);
        final Item kept = shapes.one();

        active.set(false);

        assertThatThrownBy(shapes::one).isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("after the call it was opened for ended");
        assertThatThrownBy(kept::name).isInstanceOf(IllegalStateException.class);
        assertThat(failures).isEmpty();
    }

    /**
     * Opens the test host's service as the guard every caller receives.
     *
     * @param failures receives the failures
     * @param active   tells whether the call is active
     * @return the guard
     */
    @NotNull
    private Shapes open(@NotNull final List<ServiceFailure> failures, @NotNull final AtomicBoolean active) {
        final Shapes host = (Shapes) Proxy.newProxyInstance(Shapes.class.getClassLoader(),
                new Class<?>[] {Shapes.class}, (proxy, method, arguments) -> method.getDeclaringClass() == Object.class
                        ? ServicesTest.identity(proxy, method.getName(), arguments)
                        : this.answer(method.getName(), arguments));
        return ServiceDefinition.of(SHAPES, "1.0", call -> host).open(CALL, failures::add, active::get)
                .orElseThrow();
    }

    /**
     * Answers a method of the test host.
     *
     * @param name      the method's name
     * @param arguments the arguments
     * @return the answer
     */
    @Nullable
    private Object answer(@NotNull final String name, @Nullable final Object[] arguments) {
        final SortedMap<String, Item> byName = new TreeMap<>();
        byName.put("Bram", new ItemRecord("Bram"));
        return switch (name) {
            case "later" -> CompletableFuture.completedFuture(new ItemRecord("Later"));
            case "stage" -> CompletableFuture.failedFuture(new IllegalStateException("async boom"));
            case "array" -> this.shared;
            case "numbers" -> new int[] {1, 2};
            case "wild", "all" -> List.of(new ItemRecord("Wild"));
            case "box" -> (Box<Item>) () -> new ItemRecord("Boxed");
            case "one" -> new ItemRecord("One");
            case "deque" -> new ArrayDeque<>(List.of(new ItemRecord("Deque")));
            case "names" -> new TreeSet<>(List.of("Harbor", "Attic"));
            case "byName" -> byName;
            case "lazy" -> (Supplier<String>) () -> {
                throw new IllegalStateException("lazy boom");
            };
            case "anything" -> new ItemRecord("Anything");
            case "same" -> arguments != null && arguments[0] instanceof ItemRecord;
            default -> null;
        };
    }

    /**
     * Tells whether a value is a guard.
     *
     * @param value the value
     * @return {@code true} for a guard
     */
    private static boolean isGuard(@NotNull final Object value) {
        return Proxy.isProxyClass(value.getClass());
    }

    /**
     * A value the test service hands out behind an interface.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public interface Item {

        /**
         * Returns the name.
         *
         * @return the name
         */
        @NotNull
        String name();
    }

    /**
     * The host's implementation of {@link Item}.
     *
     * @param name the name
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record ItemRecord(@NotNull String name) implements Item {
    }

    /**
     * A generic holder.
     *
     * @param <T> the held type
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public interface Box<T> {

        /**
         * Returns the held value.
         *
         * @return the value
         */
        @NotNull
        T get();
    }

    /**
     * A generic super-interface.
     *
     * @param <T> the element type
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public interface Repo<T> {

        /**
         * Returns every element.
         *
         * @return the elements
         */
        @NotNull
        List<T> all();
    }

    /**
     * The test service, with one method per shape.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public interface Shapes extends Repo<Item> {

        /**
         * Returns a future of an item.
         *
         * @return the future
         */
        @NotNull
        CompletableFuture<Item> later();

        /**
         * Returns a stage that fails.
         *
         * @return the stage
         */
        @NotNull
        CompletionStage<String> stage();

        /**
         * Returns the host's own array.
         *
         * @return the array
         */
        @NotNull
        Item[] array();

        /**
         * Returns numbers.
         *
         * @return the numbers
         */
        @NotNull
        int[] numbers();

        /**
         * Returns items through a wildcard.
         *
         * @return the items
         */
        @NotNull
        List<? extends Item> wild();

        /**
         * Returns a box of an item.
         *
         * @return the box
         */
        @NotNull
        Box<Item> box();

        /**
         * Returns an item equal to every other one of this method.
         *
         * @return the item
         */
        @NotNull
        Item one();

        /**
         * Returns a deque.
         *
         * @return the deque
         */
        @NotNull
        Deque<Item> deque();

        /**
         * Returns sorted names.
         *
         * @return the names
         */
        @NotNull
        NavigableSet<String> names();

        /**
         * Returns items by name.
         *
         * @return the items
         */
        @NotNull
        SortedMap<String, Item> byName();

        /**
         * Returns a supplier that fails.
         *
         * @return the supplier
         */
        @NotNull
        Supplier<String> lazy();

        /**
         * Returns an item declared as an object.
         *
         * @return the item
         */
        @NotNull
        Object anything();

        /**
         * Tells whether the host receives its own object.
         *
         * @param item an item a caller got from the service
         * @return {@code true} if the host sees its own class
         */
        boolean same(@NotNull final Item item);
    }
}
