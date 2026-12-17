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

import de.splatgames.parison.module.api.ModuleId;
import java.io.Serializable;
import java.lang.reflect.Array;
import java.lang.reflect.GenericArrayType;
import java.lang.reflect.InvocationHandler;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.lang.reflect.ParameterizedType;
import java.lang.reflect.Proxy;
import java.lang.reflect.Type;
import java.lang.reflect.TypeVariable;
import java.lang.reflect.WildcardType;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.Comparator;
import java.util.Deque;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.NavigableMap;
import java.util.NavigableSet;
import java.util.Optional;
import java.util.OptionalDouble;
import java.util.OptionalInt;
import java.util.OptionalLong;
import java.util.Queue;
import java.util.SequencedCollection;
import java.util.SequencedMap;
import java.util.SequencedSet;
import java.util.Set;
import java.util.SortedMap;
import java.util.SortedSet;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.ExecutionException;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.stream.Stream;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * The guard Parison hands a caller instead of a host's service: it forwards every call, contains the host's
 * failures, takes a snapshot of what the host returns, and ends with the call it was opened for.
 *
 * <h2>Failures</h2>
 * Every {@link RuntimeException} the host throws, every {@link Error} but a {@link VirtualMachineError}, a
 * {@link StackOverflowError} included, and a {@code null} result of a method that is not {@code void} is reported
 * against the host and answered with the empty value of the return type: an empty {@link Optional} (also
 * {@link OptionalInt}, {@link OptionalLong} and {@link OptionalDouble}), collection, map, stream or array, or a future
 * that fails with a {@link ServiceException}. A return type without an empty value throws a {@link ServiceException};
 * a {@code void} method returns normally. A {@link VirtualMachineError} other than a stack overflow, such as an
 * {@link OutOfMemoryError}, means the whole server is in trouble and passes through, as do checked exceptions the
 * interface declares.
 *
 * <h2>Snapshots</h2>
 * What the host returns is copied or guarded before the caller sees it, by the method's declared return type, with
 * type variables resolved against the interface the guard implements and wildcards by their bounds:
 * <ul>
 *   <li>lists, collections, iterables, sets, sorted and navigable sets, deques, queues, maps and sorted, navigable and
 *       sequenced maps are copied into collections of the same kind, unmodifiable where the platform has such a
 *       view; a {@code null} element is a failure of the call;</li>
 *   <li>streams are drained into a list inside the guard and streamed again; arrays are copied;</li>
 *   <li>a {@link CompletionStage} or {@link CompletableFuture} becomes a new future that completes with the snapshot
 *       of the host's value, or fails with a {@link ServiceException} after the host's failure was reported;</li>
 *   <li>any other public interface, of the host's API or of the platform, such as a view, a {@link java.util.Iterator}
 *       or a {@link java.util.function.Supplier}, is guarded in turn; a value declared as {@link Object} is guarded
 *       with the public interfaces of the host's API it implements;</li>
 *   <li>records, strings and other values pass as they are: they are their own snapshot.</li>
 * </ul>
 *
 * <h2>Identity</h2>
 * Two guards are equal when the host's objects behind them are equal, and a guard's hash code is its object's, so
 * guarded records compare as records do. A guard a caller passes back to the host as an argument reaches the host as
 * the host's own object, not as the guard.
 *
 * <h2>Lifetime</h2>
 * A guard, and everything it hands out, works only while the call it was opened for is active; after that, any call
 * throws an {@link IllegalStateException}, which is the caller's mistake and not reported against the host.
 *
 * <p>Instances are thread-safe as far as the host's service and the listener are.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class ServiceGuard implements InvocationHandler {

    /**
     * The marker of a return type without an empty value.
     */
    private static final Object NO_EMPTY = new Object();

    /**
     * Interfaces that are never guarded: values of them are immutable values, not views.
     */
    private static final Set<Class<?>> VALUES = Set.of(CharSequence.class, Comparable.class, Serializable.class,
            Cloneable.class);

    /**
     * The module that publishes the service.
     */
    @NotNull
    private final ModuleId provider;

    /**
     * The id of the service.
     */
    @NotNull
    private final String service;

    /**
     * The host's object the guard forwards to.
     */
    @NotNull
    private final Object target;

    /**
     * The declared type the guard stands for, to resolve the type variables of its methods.
     */
    @NotNull
    private final Type declared;

    /**
     * Receives the failures.
     */
    @NotNull
    private final Consumer<? super ServiceFailure> failures;

    /**
     * Tells whether the call the guard was opened for is still active.
     */
    @NotNull
    private final BooleanSupplier active;

    /**
     * Creates a guard.
     *
     * @param provider the publishing module
     * @param service  the service id
     * @param target   the host's object
     * @param declared the declared type the guard stands for
     * @param failures receives the failures
     * @param active   tells whether the call is still active
     */
    private ServiceGuard(@NotNull final ModuleId provider,
                         @NotNull final String service,
                         @NotNull final Object target,
                         @NotNull final Type declared,
                         @NotNull final Consumer<? super ServiceFailure> failures,
                         @NotNull final BooleanSupplier active) {
        this.provider = provider;
        this.service = service;
        this.target = target;
        this.declared = declared;
        this.failures = failures;
        this.active = active;
    }

    /**
     * Returns a guard around a host's service.
     *
     * @param <T>      the interface
     * @param type     the interface the guard implements; the target implements it
     * @param target   the host's object
     * @param provider the publishing module
     * @param service  the service id
     * @param failures receives the failures
     * @param active   tells whether the call the service was opened for is still active
     * @return the guard
     */
    @NotNull
    static <T> T guard(@NotNull final Class<T> type,
                       @NotNull final Object target,
                       @NotNull final ModuleId provider,
                       @NotNull final String service,
                       @NotNull final Consumer<? super ServiceFailure> failures,
                       @NotNull final BooleanSupplier active) {
        return type.cast(Proxy.newProxyInstance(loader(List.of(type)), new Class<?>[] {type},
                new ServiceGuard(provider, service, target, type, failures, active)));
    }

    /**
     * Returns the host's object behind a guard, or the value itself if it is no guard.
     *
     * @param value any value
     * @return the host's object, or {@code value}
     */
    @Nullable
    static Object unwrap(@Nullable final Object value) {
        if (value != null && Proxy.isProxyClass(value.getClass())
                && Proxy.getInvocationHandler(value) instanceof final ServiceGuard guard) {
            return guard.target;
        }
        return value;
    }

    /**
     * Forwards one call to the host and contains it.
     *
     * @param proxy     the guard
     * @param method    the interface method
     * @param arguments the arguments, or {@code null} for none
     * @return the snapshot of the host's result, or the empty value after a failure
     * @throws Throwable a checked exception the host's method declares, or a {@link VirtualMachineError} other than
     *                   a stack overflow
     */
    @Nullable
    @Override
    public Object invoke(@NotNull final Object proxy,
                         @NotNull final Method method,
                         @Nullable final Object[] arguments) throws Throwable {
        if (method.getDeclaringClass() == Object.class) {
            return this.objectMethod(proxy, method, arguments);
        }
        if (!this.active.getAsBoolean()) {
            throw new IllegalStateException("The service " + this.service + " of " + this.provider + " was used "
                    + "after the call it was opened for ended, or from another thread; ask the context for the service "
                    + "again instead of keeping it");
        }
        final Object[] passed = arguments == null ? null : new Object[arguments.length];
        if (arguments != null) {
            for (int index = 0; index < arguments.length; index++) {
                passed[index] = unwrap(arguments[index]);
            }
        }
        final Object result;
        try {
            result = method.invoke(this.target, passed);
        } catch (final InvocationTargetException exception) {
            final Throwable cause = exception.getCause();
            if (isContained(cause)) {
                return this.failed(method.getName(), method.getReturnType(), cause);
            }
            throw cause;
        } catch (final IllegalAccessException | RuntimeException exception) {
            return this.failed(method.getName(), method.getReturnType(), exception);
        }
        if (method.getReturnType() == void.class) {
            return null;
        }
        if (result == null) {
            return this.failed(method.getName(), method.getReturnType(),
                    new NullPointerException(method.getName() + " returned null"));
        }
        try {
            return this.snapshot(method.getName(), this.resolve(method.getGenericReturnType()), result);
        } catch (final RuntimeException | Error failure) {
            if (!isContained(failure)) {
                throw failure;
            }
            return this.failed(method.getName(), method.getReturnType(), failure);
        }
    }

    /**
     * Answers {@code equals} and {@code hashCode} for the host's object, containing its failures, and
     * {@code toString} with the service, without the host's code.
     *
     * @param proxy     the guard
     * @param method    the method of {@link Object}
     * @param arguments the arguments
     * @return the answer
     */
    @NotNull
    @SuppressWarnings("ReferenceEquality") // A guard is always equal to itself.
    private Object objectMethod(@NotNull final Object proxy,
                                @NotNull final Method method,
                                @Nullable final Object[] arguments) {
        try {
            return switch (method.getName()) {
                case "equals" -> arguments != null && (proxy == arguments[0]
                        || this.target.equals(unwrap(arguments[0])));
                case "hashCode" -> this.target.hashCode();
                default -> "Service[" + this.service + " of " + this.provider + "]";
            };
        } catch (final RuntimeException | Error failure) {
            if (!isContained(failure)) {
                throw failure;
            }
            this.failures.accept(new ServiceFailure(this.provider, this.service, method.getName(), failure));
            return switch (method.getName()) {
                case "equals" -> arguments != null && proxy == arguments[0];
                case "hashCode" -> System.identityHashCode(proxy);
                default -> "Service[" + this.service + " of " + this.provider + "]";
            };
        }
    }

    /**
     * Tells whether a failure of the host is contained.
     *
     * @param failure what the host threw
     * @return {@code true} for runtime exceptions and errors, a stack overflow included, but not for other virtual
     *         machine errors
     */
    private static boolean isContained(@NotNull final Throwable failure) {
        if (failure instanceof StackOverflowError) {
            return true;
        }
        return failure instanceof RuntimeException
                || (failure instanceof Error && !(failure instanceof VirtualMachineError));
    }

    /**
     * Reports a failure and answers with the empty value of a return type.
     *
     * @param call the method that failed
     * @param type the return type
     * @param cause what went wrong
     * @return the empty value
     * @throws ServiceException if the return type has no empty value
     */
    @Nullable
    @SuppressWarnings("ReferenceEquality") // NO_EMPTY is a marker compared by identity.
    private Object failed(@NotNull final String call, @NotNull final Class<?> type, @NotNull final Throwable cause) {
        final ServiceFailure failure = this.report(call, cause);
        if (CompletionStage.class.isAssignableFrom(type) && type.isAssignableFrom(CompletableFuture.class)) {
            return CompletableFuture.failedFuture(new ServiceException(failure));
        }
        final Object empty = empty(type);
        if (empty == NO_EMPTY) {
            throw new ServiceException(failure);
        }
        return empty;
    }

    /**
     * Reports a failure against the host.
     *
     * @param call  the method that failed
     * @param cause what went wrong
     * @return the failure
     */
    @NotNull
    private ServiceFailure report(@NotNull final String call, @NotNull final Throwable cause) {
        final ServiceFailure failure = new ServiceFailure(this.provider, this.service, call, cause);
        this.failures.accept(failure);
        return failure;
    }

    /**
     * Returns the empty value of a return type.
     *
     * @param type the return type
     * @return the empty value, {@code null} for {@code void}, or {@link #NO_EMPTY}
     */
    @Nullable
    private static Object empty(@NotNull final Class<?> type) {
        if (type == void.class) {
            return null;
        }
        if (type.isArray()) {
            return Array.newInstance(type.getComponentType(), 0);
        }
        if (type == Optional.class) {
            return Optional.empty();
        }
        if (type == OptionalInt.class) {
            return OptionalInt.empty();
        }
        if (type == OptionalLong.class) {
            return OptionalLong.empty();
        }
        if (type == OptionalDouble.class) {
            return OptionalDouble.empty();
        }
        if (type == Stream.class) {
            return Stream.empty();
        }
        if (type == NavigableSet.class || type == SortedSet.class) {
            return Collections.emptyNavigableSet();
        }
        if (type == NavigableMap.class || type == SortedMap.class) {
            return Collections.emptyNavigableMap();
        }
        if (type == SequencedSet.class) {
            return Collections.unmodifiableSequencedSet(new LinkedHashSet<>());
        }
        if (type == SequencedMap.class) {
            return Collections.unmodifiableSequencedMap(new LinkedHashMap<>());
        }
        if (type == Deque.class || type == Queue.class) {
            return new ArrayDeque<>();
        }
        if (type == Set.class) {
            return Set.of();
        }
        if (type == Map.class) {
            return Map.of();
        }
        if (type == List.class || type == Collection.class || type == Iterable.class
                || type == SequencedCollection.class) {
            return List.of();
        }
        return NO_EMPTY;
    }

    /**
     * Takes the snapshot of a result.
     *
     * @param call  the method that returned it, for failures reported later, as by a future
     * @param type  the declared type of the result, resolved
     * @param value the result, not {@code null}
     * @return the snapshot
     * @throws NullPointerException if a collection, map or stream holds {@code null}
     */
    @NotNull
    private Object snapshot(@NotNull final String call, @NotNull final Type type, @NotNull final Object value) {
        final Object copy = this.copy(call, type, value);
        return copy != null ? copy : this.element(call, type, value);
    }

    /**
     * Copies a result of a kind the guard copies: an optional, an array, a future, a stream, or a collection or map of
     * a kind with a copy.
     *
     * @param call  the method that returned it
     * @param type  the declared type of the result, resolved
     * @param value the result, not {@code null}
     * @return the copy, or {@code null} if the result is of no such kind
     * @throws NullPointerException if a collection, map or stream holds {@code null}
     */
    @Nullable
    private Object copy(@NotNull final String call, @NotNull final Type type, @NotNull final Object value) {
        final Class<?> raw = raw(type);
        if (value instanceof final Optional<?> optional) {
            return optional.map(element -> this.element(call, argument(type, 0), element));
        }
        if (value.getClass().isArray()) {
            return this.array(call, type, value);
        }
        if (value instanceof final CompletionStage<?> stage && raw.isAssignableFrom(CompletableFuture.class)) {
            return this.future(call, argument(type, 0), stage);
        }
        if (raw == Stream.class && value instanceof final Stream<?> stream) {
            final List<Object> elements = new ArrayList<>();
            try (stream) {
                stream.forEachOrdered(element -> elements.add(this.element(call, argument(type, 0), element)));
            }
            return Collections.unmodifiableList(elements).stream();
        }
        if (value instanceof final Map<?, ?> map && Map.class.isAssignableFrom(raw)) {
            final Map<Object, Object> copy = mapLike(raw, map);
            if (copy != null) {
                for (final Map.Entry<?, ?> entry : map.entrySet()) {
                    copy.put(this.element(call, argument(type, 0), entry.getKey()),
                            this.element(call, argument(type, 1), entry.getValue()));
                }
                return frozenMap(raw, copy);
            }
        }
        if (value instanceof final Iterable<?> iterable && Iterable.class.isAssignableFrom(raw)) {
            final Collection<Object> copy = collectionLike(raw, value);
            if (copy != null) {
                for (final Object element : iterable) {
                    copy.add(this.element(call, argument(type, 0), element));
                }
                return frozenCollection(raw, copy);
            }
        }
        return null;
    }

    /**
     * Guards one value and passes values that need no guard as they are.
     *
     * @param call  the method that returned it
     * @param type  the declared type of the value
     * @param value the value
     * @return the guarded value, a snapshot, or the value itself
     * @throws NullPointerException if {@code value} is {@code null}
     */
    @NotNull
    private Object element(@NotNull final String call, @NotNull final Type type, @Nullable final Object value) {
        if (value == null) {
            throw new NullPointerException("a collection, map or stream of the result holds null");
        }
        final Type resolved = this.resolve(type);
        final Class<?> raw = raw(resolved);
        if (raw.isInterface() && (Iterable.class.isAssignableFrom(raw) || Map.class.isAssignableFrom(raw)
                || raw == CompletionStage.class || raw == Stream.class)) {
            final Object copy = this.copy(call, resolved, value);
            if (copy != null) {
                return copy;
            }
        }
        if (Proxy.isProxyClass(value.getClass()) && Proxy.getInvocationHandler(value) instanceof ServiceGuard) {
            return value;
        }
        final List<Class<?>> interfaces;
        if (raw != Object.class) {
            interfaces = guardable(raw) && raw.isInstance(value) ? List.of(raw) : List.of();
        } else {
            interfaces = apiInterfaces(value.getClass());
        }
        if (interfaces.isEmpty()) {
            return value;
        }
        return Proxy.newProxyInstance(loader(interfaces), interfaces.toArray(Class<?>[]::new),
                new ServiceGuard(this.provider, this.service, value, raw == Object.class ? interfaces.getFirst()
                        : resolved, this.failures, this.active));
    }

    /**
     * Copies an array and guards its elements; {@code null} elements stay.
     *
     * @param call  the method that returned it
     * @param type  the declared type of the array
     * @param value the array
     * @return the copy
     */
    @NotNull
    private Object array(@NotNull final String call, @NotNull final Type type, @NotNull final Object value) {
        final Class<?> component = value.getClass().getComponentType();
        final int length = Array.getLength(value);
        final Object copy = Array.newInstance(component, length);
        if (component.isPrimitive()) {
            System.arraycopy(value, 0, copy, 0, length);
            return copy;
        }
        final Type element = type instanceof final GenericArrayType generic ? generic.getGenericComponentType()
                : component;
        for (int index = 0; index < length; index++) {
            final Object item = Array.get(value, index);
            Array.set(copy, index, item == null ? null : this.element(call, element, item));
        }
        return copy;
    }

    /**
     * Turns a host's future into one whose value is a snapshot and whose failure is reported against the host.
     *
     * @param call    the method that returned it
     * @param element the declared type of the value
     * @param stage   the host's future
     * @return the new future
     */
    @NotNull
    private CompletableFuture<Object> future(@NotNull final String call,
                                             @NotNull final Type element,
                                             @NotNull final CompletionStage<?> stage) {
        final CompletableFuture<Object> guarded = new CompletableFuture<>();
        stage.whenComplete((value, error) -> {
            if (error != null) {
                final Throwable cause = error instanceof CompletionException || error instanceof ExecutionException
                        ? (error.getCause() == null ? error : error.getCause()) : error;
                guarded.completeExceptionally(isContained(cause) ? new ServiceException(this.report(call, cause))
                        : cause);
                return;
            }
            if (value == null) {
                guarded.complete(null);
                return;
            }
            try {
                guarded.complete(this.snapshot(call, element, value));
            } catch (final RuntimeException | Error failure) {
                guarded.completeExceptionally(isContained(failure) ? new ServiceException(this.report(call, failure))
                        : failure);
            }
        });
        return guarded;
    }

    /**
     * Returns an empty map of the kind a declared map type asks for, or {@code null} for kinds that are guarded
     * instead of copied.
     *
     * @param raw the declared type
     * @param map the host's map, whose comparator a sorted copy keeps
     * @return the empty copy
     */
    @Nullable
    @SuppressWarnings("unchecked")
    private Map<Object, Object> mapLike(@NotNull final Class<?> raw, @NotNull final Map<?, ?> map) {
        if (raw == NavigableMap.class || raw == SortedMap.class) {
            final Comparator<Object> comparator = map instanceof final SortedMap<?, ?> sorted
                    && sorted.comparator() != null ? (Comparator<Object>) this.element("comparator",
                    Comparator.class, sorted.comparator()) : null;
            return new TreeMap<>(comparator);
        }
        if (raw == Map.class || raw == SequencedMap.class) {
            return new LinkedHashMap<>();
        }
        return null;
    }

    /**
     * Returns an empty collection of the kind a declared collection type asks for, or {@code null} for kinds that are
     * guarded instead of copied.
     *
     * @param raw   the declared type
     * @param value the host's collection, whose comparator a sorted copy keeps
     * @return the empty copy
     */
    @Nullable
    @SuppressWarnings("unchecked")
    private Collection<Object> collectionLike(@NotNull final Class<?> raw, @NotNull final Object value) {
        if (raw == List.class || raw == Collection.class || raw == Iterable.class
                || raw == SequencedCollection.class) {
            return new ArrayList<>();
        }
        if (raw == NavigableSet.class || raw == SortedSet.class) {
            final Comparator<Object> comparator = value instanceof final SortedSet<?> sorted
                    && sorted.comparator() != null ? (Comparator<Object>) this.element("comparator",
                    Comparator.class, sorted.comparator()) : null;
            return new TreeSet<>(comparator);
        }
        if (raw == Set.class || raw == SequencedSet.class) {
            return new LinkedHashSet<>();
        }
        if (raw == Deque.class || raw == Queue.class) {
            return new ArrayDeque<>();
        }
        return null;
    }

    /**
     * Returns the unmodifiable view of a copied map, where the platform has one for its kind.
     *
     * @param raw  the declared type
     * @param copy the copy
     * @return the view
     */
    @NotNull
    private static Map<Object, Object> frozenMap(@NotNull final Class<?> raw, @NotNull final Map<Object, Object> copy) {
        if (copy instanceof final TreeMap<Object, Object> tree) {
            return Collections.unmodifiableNavigableMap(tree);
        }
        if (raw == SequencedMap.class) {
            return Collections.unmodifiableSequencedMap((LinkedHashMap<Object, Object>) copy);
        }
        return Collections.unmodifiableMap(copy);
    }

    /**
     * Returns the unmodifiable view of a copied collection, where the platform has one for its kind; a deque or a
     * queue stays a detached copy.
     *
     * @param raw  the declared type
     * @param copy the copy
     * @return the view
     */
    @NotNull
    private static Collection<Object> frozenCollection(@NotNull final Class<?> raw,
                                                       @NotNull final Collection<Object> copy) {
        if (copy instanceof final ArrayList<Object> list) {
            return Collections.unmodifiableList(list);
        }
        if (copy instanceof final TreeSet<Object> tree) {
            return Collections.unmodifiableNavigableSet(tree);
        }
        if (copy instanceof final LinkedHashSet<Object> set) {
            return raw == SequencedSet.class ? Collections.unmodifiableSequencedSet(set)
                    : Collections.unmodifiableSet(set);
        }
        return copy;
    }

    /**
     * Tells whether values of an interface are guarded.
     *
     * @param type the interface
     * @return {@code true} for public interfaces that are not values, such as {@link CharSequence}
     */
    private static boolean guardable(@NotNull final Class<?> type) {
        return type.isInterface() && !type.isAnnotation() && Modifier.isPublic(type.getModifiers())
                && !VALUES.contains(type);
    }

    /**
     * Returns the public interfaces of the host's API a value implements, for a value declared as {@link Object}.
     *
     * @param type the value's class
     * @return the interfaces outside the platform, each once
     */
    @NotNull
    private static List<Class<?>> apiInterfaces(@NotNull final Class<?> type) {
        final Set<Class<?>> found = new LinkedHashSet<>();
        for (Class<?> current = type; current != null; current = current.getSuperclass()) {
            for (final Class<?> candidate : current.getInterfaces()) {
                final String name = candidate.getName();
                if (guardable(candidate) && !name.startsWith("java.") && !name.startsWith("javax.")) {
                    found.add(candidate);
                }
            }
        }
        return List.copyOf(found);
    }

    /**
     * Returns a class loader that sees every interface of a guard.
     *
     * @param interfaces the interfaces
     * @return the loader of the first interface that has one, else the loader of the module API
     */
    @NotNull
    private static ClassLoader loader(@NotNull final List<Class<?>> interfaces) {
        for (final Class<?> type : interfaces) {
            if (type.getClassLoader() != null) {
                return type.getClassLoader();
            }
        }
        return ServiceGuard.class.getClassLoader();
    }

    /**
     * Resolves a declared type against the type this guard stands for: a type variable by the type argument the
     * guarded type or its super-interfaces give it, a wildcard by its upper bound.
     *
     * @param type the declared type
     * @return the resolved type; {@link Object} where nothing resolves it
     */
    @NotNull
    private Type resolve(@NotNull final Type type) {
        if (type instanceof final WildcardType wildcard) {
            return this.resolve(wildcard.getUpperBounds().length == 0 ? Object.class : wildcard.getUpperBounds()[0]);
        }
        if (type instanceof final TypeVariable<?> variable) {
            final Type found = resolveIn(this.declared, variable);
            if (found == null || found instanceof TypeVariable<?>) {
                final TypeVariable<?> left = found instanceof final TypeVariable<?> other ? other : variable;
                return left.getBounds().length == 0 || left.getBounds()[0].equals(variable) ? Object.class
                        : this.resolve(left.getBounds()[0]);
            }
            return this.resolve(found);
        }
        return type;
    }

    /**
     * Finds the type argument of a type variable as a declared type gives it, through its super-interfaces.
     *
     * @param declared the declared type, raw or parameterized
     * @param variable the type variable
     * @return the argument, which may be a type variable of {@code declared}'s own class, or {@code null}
     */
    @Nullable
    private static Type resolveIn(@NotNull final Type declared, @NotNull final TypeVariable<?> variable) {
        final Class<?> raw = raw(declared);
        if (raw == Object.class) {
            return null;
        }
        final Type found = variable.getGenericDeclaration() == raw ? variable : findIn(raw, variable);
        if (found instanceof final TypeVariable<?> own && own.getGenericDeclaration() == raw
                && declared instanceof final ParameterizedType parameterized) {
            final TypeVariable<?>[] parameters = raw.getTypeParameters();
            for (int index = 0; index < parameters.length; index++) {
                if (parameters[index].equals(own)) {
                    return parameterized.getActualTypeArguments()[index];
                }
            }
        }
        return found;
    }

    /**
     * Finds the type argument of a type variable in the generic super-types of a class.
     *
     * @param type     the class
     * @param variable the type variable, declared by a super-type
     * @return the argument, which may be a type variable of {@code type}, or {@code null} if no super-type declares it
     */
    @Nullable
    private static Type findIn(@NotNull final Class<?> type, @NotNull final TypeVariable<?> variable) {
        final List<Type> supers = new ArrayList<>(List.of(type.getGenericInterfaces()));
        if (type.getGenericSuperclass() != null) {
            supers.add(type.getGenericSuperclass());
        }
        for (final Type parent : supers) {
            final Class<?> parentRaw = raw(parent);
            if (parentRaw == Object.class) {
                continue;
            }
            final Type found = resolveIn(parent, variable);
            if (found != null) {
                return found;
            }
        }
        return null;
    }

    /**
     * Returns the class of a declared type.
     *
     * @param type the declared type
     * @return its raw class, or {@link Object} for a type variable or a wildcard
     */
    @NotNull
    private static Class<?> raw(@NotNull final Type type) {
        if (type instanceof final Class<?> plain) {
            return plain;
        }
        if (type instanceof final ParameterizedType parameterized
                && parameterized.getRawType() instanceof final Class<?> plain) {
            return plain;
        }
        if (type instanceof final GenericArrayType array) {
            return Array.newInstance(raw(array.getGenericComponentType()), 0).getClass();
        }
        return Object.class;
    }

    /**
     * Returns a type argument of a declared type.
     *
     * @param type  the declared type
     * @param index the index of the argument
     * @return the argument, or {@link Object} if the type has none at that index
     */
    @NotNull
    private static Type argument(@NotNull final Type type, final int index) {
        if (type instanceof final ParameterizedType parameterized
                && parameterized.getActualTypeArguments().length > index) {
            return parameterized.getActualTypeArguments()[index];
        }
        return Object.class;
    }
}
