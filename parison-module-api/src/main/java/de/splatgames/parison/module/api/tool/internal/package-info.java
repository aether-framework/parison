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
 * The machinery behind tools, prompts, resources and scopes: the recorders of their declarations, the description
 * check of their records, the recorded edits of a call, and the contract of applying edits that the server and the
 * module test kit share.
 *
 * <p>The package is internal to Parison and not for modules. Its types may change or disappear in any release, and no
 * public type of the module API names one of them in its signature.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ApiStatus.Internal
package de.splatgames.parison.module.api.tool.internal;

import org.jetbrains.annotations.ApiStatus;
