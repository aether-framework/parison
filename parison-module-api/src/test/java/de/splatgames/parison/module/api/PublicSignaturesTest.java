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

package de.splatgames.parison.module.api;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.GenericArrayType;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.lang.reflect.ParameterizedType;
import java.lang.reflect.Type;
import java.lang.reflect.TypeVariable;
import java.lang.reflect.WildcardType;
import java.net.URISyntaxException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import java.util.stream.Stream;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Checks that no public type of the module API names a type of an {@code internal} package in a signature a module
 * can see: a super type, a public or protected field, constructor or method, with every type argument and bound.
 *
 * <p>Internal packages may change in any release; a module that compiles against one of their types through a public
 * signature breaks with it. Types inside internal packages are not checked, since modules do not use them.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class PublicSignaturesTest {

    /**
     * The package every checked class lives in.
     */
    private static final String ROOT = "de.splatgames.parison.module.api";

    @Test
    @DisplayName("no public signature of the module API names an internal type")
    void noPublicSignatureNamesInternal() throws ClassNotFoundException {
        final List<String> names = classNames();
        assertThat(names).as("the compiled module API").contains(ROOT + ".ModuleSpec");
        final Set<String> leaks = new TreeSet<>();
        for (final String name : names) {
            final Class<?> type = Class.forName(name, false, PublicSignaturesTest.class.getClassLoader());
            if (isInternal(type) || !isVisible(type)) {
                continue;
            }
            check(type, type.getGenericSuperclass(), "super class", leaks);
            for (final Type parent : type.getGenericInterfaces()) {
                check(type, parent, "super interface", leaks);
            }
            for (final Field field : type.getDeclaredFields()) {
                if (isExposed(field.getModifiers())) {
                    check(type, field.getGenericType(), "field " + field.getName(), leaks);
                }
            }
            for (final Constructor<?> constructor : type.getDeclaredConstructors()) {
                if (isExposed(constructor.getModifiers())) {
                    for (final Type parameter : constructor.getGenericParameterTypes()) {
                        check(type, parameter, "constructor", leaks);
                    }
                }
            }
            for (final Method method : type.getDeclaredMethods()) {
                if (!isExposed(method.getModifiers()) || method.isSynthetic() || method.isBridge()) {
                    continue;
                }
                check(type, method.getGenericReturnType(), "method " + method.getName(), leaks);
                for (final Type parameter : method.getGenericParameterTypes()) {
                    check(type, parameter, "method " + method.getName(), leaks);
                }
                for (final Type thrown : method.getGenericExceptionTypes()) {
                    check(type, thrown, "method " + method.getName(), leaks);
                }
                for (final TypeVariable<Method> variable : method.getTypeParameters()) {
                    for (final Type bound : variable.getBounds()) {
                        check(type, bound, "method " + method.getName(), leaks);
                    }
                }
            }
        }
        assertThat(leaks).as("public signatures that name an internal type").isEmpty();
    }

    /**
     * Records a leak if a type names an internal class anywhere in it.
     *
     * @param owner the class whose signature it is
     * @param type  the type in the signature, or {@code null} for a missing super class
     * @param where the member it belongs to
     * @param leaks receives each leak
     */
    private static void check(@NotNull final Class<?> owner,
                              @Nullable final Type type,
                              @NotNull final String where,
                              @NotNull final Set<String> leaks) {
        final List<Class<?>> named = new ArrayList<>();
        collect(type, named, new ArrayList<>());
        for (final Class<?> name : named) {
            if (isInternal(name)) {
                leaks.add(owner.getName() + " " + where + " names " + name.getName());
            }
        }
    }

    /**
     * Collects every class a type names, with its arguments and bounds.
     *
     * @param type    the type, or {@code null}
     * @param named   receives the classes
     * @param visited the type variables already entered, to stop at recursive bounds
     */
    private static void collect(@Nullable final Type type,
                                @NotNull final List<Class<?>> named,
                                @NotNull final List<TypeVariable<?>> visited) {
        switch (type) {
            case null -> {
            }
            case Class<?> plain -> named.add(plain.isArray() ? plain.componentType() : plain);
            case ParameterizedType parameterized -> {
                collect(parameterized.getRawType(), named, visited);
                collect(parameterized.getOwnerType(), named, visited);
                for (final Type argument : parameterized.getActualTypeArguments()) {
                    collect(argument, named, visited);
                }
            }
            case GenericArrayType array -> collect(array.getGenericComponentType(), named, visited);
            case WildcardType wildcard -> {
                for (final Type bound : wildcard.getUpperBounds()) {
                    collect(bound, named, visited);
                }
                for (final Type bound : wildcard.getLowerBounds()) {
                    collect(bound, named, visited);
                }
            }
            case TypeVariable<?> variable -> {
                if (!visited.contains(variable)) {
                    visited.add(variable);
                    for (final Type bound : variable.getBounds()) {
                        collect(bound, named, visited);
                    }
                }
            }
            default -> {
            }
        }
    }

    /**
     * Tells whether a class belongs to an internal package of the module API.
     *
     * @param type the class
     * @return whether its package has an {@code internal} segment below the API root
     */
    private static boolean isInternal(@NotNull final Class<?> type) {
        final String name = type.getPackageName();
        return name.startsWith(ROOT) && (name.endsWith(".internal") || name.contains(".internal."));
    }

    /**
     * Tells whether a class and every class enclosing it are public.
     *
     * @param type the class
     * @return whether a module can name it
     */
    private static boolean isVisible(@NotNull final Class<?> type) {
        for (Class<?> current = type; current != null; current = current.getEnclosingClass()) {
            if (!Modifier.isPublic(current.getModifiers()) || current.isAnonymousClass() || current.isLocalClass()) {
                return false;
            }
        }
        return true;
    }

    /**
     * Tells whether a member is part of a signature a module can see.
     *
     * @param modifiers the member's modifiers
     * @return whether it is public or protected
     */
    private static boolean isExposed(final int modifiers) {
        return Modifier.isPublic(modifiers) || Modifier.isProtected(modifiers);
    }

    /**
     * Lists the compiled classes of the module API.
     *
     * @return the binary names of every class under the API root of the main classes
     */
    @NotNull
    private static List<String> classNames() {
        try {
            final Path root = Path.of(ModuleSpec.class.getProtectionDomain().getCodeSource().getLocation().toURI());
            try (Stream<Path> files = Files.walk(root)) {
                return files.filter(file -> file.toString().endsWith(".class"))
                        .map(file -> root.relativize(file).toString())
                        .filter(file -> !file.endsWith("package-info.class"))
                        .map(file -> file.substring(0, file.length() - ".class".length())
                                .replace(file.contains("\\") ? '\\' : '/', '.'))
                        .filter(name -> name.startsWith(ROOT))
                        .sorted()
                        .toList();
            }
        } catch (final URISyntaxException exception) {
            throw new IllegalStateException(exception);
        } catch (final IOException exception) {
            throw new UncheckedIOException(exception);
        }
    }
}
