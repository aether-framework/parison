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

package de.splatgames.parison.server.common.web;

import static org.assertj.core.api.Assertions.assertThat;

import java.lang.annotation.Annotation;
import java.lang.reflect.Method;
import java.lang.reflect.Parameter;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.config.BeanDefinition;
import org.springframework.context.annotation.ClassPathScanningCandidateComponentProvider;
import org.springframework.core.annotation.AnnotationUtils;
import org.springframework.core.type.filter.AnnotationTypeFilter;
import org.springframework.http.HttpHeaders;
import org.springframework.stereotype.Controller;
import org.springframework.util.ClassUtils;
import org.springframework.util.MultiValueMap;
import org.springframework.web.bind.annotation.CookieValue;
import org.springframework.web.bind.annotation.MatrixVariable;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestAttribute;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.SessionAttribute;

/**
 * Requires every request value a controller method binds by name to name it in its annotation.
 *
 * <p>Without a name, Spring reads the Java parameter's name, and Spring Framework 7.1.0 caches that name without a
 * memory barrier: the first requests that reach a handler at the same time can see the cache cleared before the name
 * is written, and fail with "Name for argument ... not specified". An explicit name is never looked up. Parameters
 * of a map type are exempt: there an annotation without a name means all values, not one.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class NamedRequestParametersTest {

    /**
     * The annotations whose value Spring binds by the parameter's name when the annotation names none.
     */
    private static final List<Class<? extends Annotation>> NAMED = List.of(PathVariable.class, RequestParam.class,
            RequestHeader.class, CookieValue.class, MatrixVariable.class, RequestAttribute.class,
            SessionAttribute.class);

    @Test
    @DisplayName("every controller names the request values it binds")
    void controllersNameTheirValues() {
        final ClassPathScanningCandidateComponentProvider scanner =
                new ClassPathScanningCandidateComponentProvider(false);
        scanner.addIncludeFilter(new AnnotationTypeFilter(Controller.class));
        final List<String> unnamed = new ArrayList<>();
        int controllers = 0;
        for (final BeanDefinition definition : scanner.findCandidateComponents("de.splatgames.parison.server")) {
            controllers++;
            unnamed.addAll(unnamed(ClassUtils.resolveClassName(
                    Objects.requireNonNull(definition.getBeanClassName()), null)));
        }
        assertThat(controllers).as("controllers found").isGreaterThan(20);
        assertThat(unnamed).as("parameters bound without a name").isEmpty();
    }

    @Test
    @DisplayName("the rule reports a parameter bound without a name and accepts named ones and maps")
    void reportsUnnamed() {
        assertThat(unnamed(Invented.class)).containsExactly(
                "Invented.get(id) @PathVariable", "Invented.get(page) @RequestParam");
    }

    /**
     * Lists the parameters of a class's methods that are bound by name without naming it.
     *
     * @param type the class to check
     * @return one entry per parameter, with its method and annotation
     */
    @NotNull
    private static List<String> unnamed(@NotNull final Class<?> type) {
        final List<String> found = new ArrayList<>();
        for (final Method method : type.getDeclaredMethods()) {
            for (final Parameter parameter : method.getParameters()) {
                for (final Class<? extends Annotation> kind : NAMED) {
                    final Annotation annotation = parameter.getAnnotation(kind);
                    if (annotation != null && !named(annotation) && !isMap(parameter.getType())) {
                        found.add(type.getSimpleName() + "." + method.getName() + "(" + parameter.getName() + ") @"
                                + kind.getSimpleName());
                    }
                }
            }
        }
        found.sort(null);
        return found;
    }

    /**
     * Tells whether an annotation names its value, as {@code name} or as {@code value}.
     *
     * @param annotation the annotation
     * @return whether either attribute is set
     */
    private static boolean named(@NotNull final Annotation annotation) {
        final Map<String, Object> attributes = AnnotationUtils.getAnnotationAttributes(annotation);
        return !"".equals(attributes.getOrDefault("name", "")) || !"".equals(attributes.getOrDefault("value", ""));
    }

    /**
     * Tells whether a parameter type takes all values rather than one.
     *
     * @param type the parameter's type
     * @return whether it is a map or the request's headers
     */
    private static boolean isMap(@NotNull final Class<?> type) {
        return Map.class.isAssignableFrom(type) || MultiValueMap.class.isAssignableFrom(type)
                || HttpHeaders.class.isAssignableFrom(type);
    }

    /**
     * A controller with each case the rule tells apart.
     */
    private static final class Invented {

        /**
         * Binds unnamed, named and map values.
         *
         * @param id     unnamed
         * @param page   unnamed, with other attributes
         * @param name   named
         * @param size   named by value
         * @param header named
         * @param all    a map, which needs no name
         */
        @SuppressWarnings("unused")
        void get(@NotNull @PathVariable final String id, @Nullable @RequestParam(required = false) final String page,
                 @NotNull @PathVariable(name = "name") final String name, @RequestParam("size") final int size,
                 @NotNull @RequestHeader(name = "X-Header") final String header,
                 @NotNull @RequestParam final Map<String, String> all) {
            // only the annotations matter
        }
    }
}
