/*
The MIT License

Copyright (c) 2016-2027 kong <congcoi123@gmail.com>

Permission is hereby granted, free of charge, to any person obtaining a copy
of this software and associated documentation files (the "Software"), to deal
in the Software without restriction, including without limitation the rights
 to use, copy, modify, merge, publish, distribute, sublicense, and/or sell
copies of the Software, and to permit persons to whom the Software is
furnished to do so, subject to the following conditions:

The above copyright notice and this permission notice shall be included in
all copies or substantial portions of the Software.

THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR
IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF MERCHANTABILITY,
FITNESS FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT. IN NO EVENT SHALL THE
AUTHORS OR COPYRIGHT HOLDERS BE LIABLE FOR ANY CLAIM, DAMAGES OR OTHER
LIABILITY, WHETHER IN AN ACTION OF CONTRACT, TORT OR OTHERWISE, ARISING FROM,
OUT OF OR IN CONNECTION WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS IN
THE SOFTWARE.
*/

package com.tenio.core.transport.api;

import java.util.Collection;
import java.util.Optional;

/**
 * Registry of explicitly installed transport providers.
 *
 * @since 2.0.0
 */
public interface TransportRegistry {

    /**
     * Registers a provider. Duplicate IDs are rejected; providers are never
     * silently replaced.
     *
     * @param provider provider to register
     */
    void register(TransportProvider provider);

    /**
     * Looks up a transport provider by its stable identifier.
     *
     * @param id provider identifier
     * @return matching provider, if registered
     */
    Optional<TransportProvider> find(String id);

    /**
     * Reports providers in deterministic identifier order.
     *
     * @return providers in deterministic identifier order
     */
    Collection<TransportProvider> providers();
}
