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

package solarsys.model;

/** The asteroid spectral classes — the Tholen taxonomy (the real catalog uses them all). */
public enum AsteroidSpectralType {
    C,          // carbonaceous — the dark outer-belt majority
    S,          // silicaceous — the stony inner-belt bodies
    M,          // metallic
    X,          // the mixed/metal-rich remainder
    E,          // enstatite achondrites — the high-albedo Hungaria/Nysa kin
    B,          // the blue C-subclass (Bennu, Chariklo)
    D,          // the red Trojans/Hildas — the organics-rich
    P,          // the primitive Cybele/Hilda kin
    K,          // the Eos family kin
    T,          // the low-albedo transition class
    Q,          // the fresh NEA surfaces
    G           // the hydrated C-subclass
}
