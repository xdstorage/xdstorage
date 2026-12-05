/*
 * Copyright 2026 Evgeny Korolev
 *
 * Licensed under the Apache License, Version 2.0 (the "License"); you may not use
 * this file except in compliance with the License. You may obtain a copy of the
 * License at http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software distributed
 * under the License is distributed on an "AS IS" BASIS, WITHOUT WARRANTIES OR
 * CONDITIONS OF ANY KIND, either express or implied. See the License for the
 * specific language governing permissions and limitations under the License.
 */

package io.github.xdstorage.resource;

/**
 * W-4c (docs/tasks/2.1.0/48): a resource is a persistent storage unit (one file or file group)
 * managed by the engine. An {@code IResource} is a public-facing handle over one
 * {@link IXdStorageResourceObject}; the {@code allResources()} method on
 * {@link XdStorageAbstractResourcesManager} returns unmodifiable collections of these.
 *
 * <p>This is the public alias of the engine-internal {@link IXdStorageResourceObject};
 * it exists so shutdown- and checkpoint-related APIs can reference "a resource" without
 * leaking internal interfaces.
 */
public interface IResource extends IXdStorageResourceObject {
}
