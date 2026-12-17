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


/**
 * Fields a person fills in: a {@link de.splatgames.parison.module.api.field.FieldSchema} of typed
 * {@link de.splatgames.parison.module.api.field.Field}s with reusable presets, and a check of the entered values that
 * never coerces.
 *
 * <p>A module uses a schema for data whose shape its users decide, such as the custom fields of a character; the
 * browser renders the fields from the same schema. Types other modules define, such as a condition, are named by id
 * with {@link de.splatgames.parison.module.api.field.FieldType#custom(String)}.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
package de.splatgames.parison.module.api.field;
