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

package com.tenio.core.network.codec.encryption;

import com.tenio.core.exception.PacketEncryptorException;

/**
 * The APIs designed for encrypting and decrypting packets.
 * Register one application bean with a matching client codec. The same bean may
 * be invoked concurrently by the runtime; use thread-safe operations and avoid shared
 * mutable per-packet state.
 */
public interface BinaryPacketEncryptor {

    /**
     * Encrypts the binary data in a packet.
     *
     * @param binaries an array of {@code byte} data for encrypting
     * @return an array of encrypted {@code byte} data
     * @throws PacketEncryptorException when any issue emerged while encrypting process
     */
    byte[] encrypt(byte[] binaries) throws PacketEncryptorException;

    /**
     * Decrypts the binary data in a packet.
     *
     * @param binaries an array of {@code byte} data for decrypting
     * @return an array of decrypted {@code byte} data
     * @throws PacketEncryptorException when any issue emerged while decrypting process
     */
    byte[] decrypt(byte[] binaries) throws PacketEncryptorException;

    /**
     * Supports inbound decryption with an output ceiling enforced during allocation.
     *
     * @since 2.0.0
     */
    interface Bounded extends BinaryPacketEncryptor {

        /**
         * Decrypts within the supplied byte ceiling and fails before allocating excess output.
         *
         * @param binaries protected input
         * @param maximumOutputBytes positive maximum output size in bytes
         * @return decrypted output within the ceiling
         * @throws PacketEncryptorException if the input is invalid or exceeds the ceiling
         */
        byte[] decrypt(byte[] binaries, int maximumOutputBytes) throws PacketEncryptorException;
    }
}
