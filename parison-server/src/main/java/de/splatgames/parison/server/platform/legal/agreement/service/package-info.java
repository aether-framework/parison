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
 * Agreements to the operator's legal documents and the gate that asks for them.
 *
 * <p>A person must agree to the current version of every document that needs agreement; a version published without
 * asking again keeps earlier agreements valid. Until then
 * {@link de.splatgames.parison.server.platform.legal.agreement.service.LegalGate} refuses browser requests outside
 * the legal, sign-in and session endpoints; API tokens and agents only when the operator switched that on.
 * Without such a document the gate does nothing.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
package de.splatgames.parison.server.platform.legal.agreement.service;
