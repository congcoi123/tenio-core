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

package com.tenio.core.network.entity.outbound.packet;

import com.tenio.common.data.DataType;
import com.tenio.common.utility.TimeUtility;
import com.tenio.core.network.define.TransportKind;
import com.tenio.core.network.entity.connection.ReliableConnection;
import java.util.Collection;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Represents the smallest unit of data transfer from the server to clients.
 * This class encapsulates network communication data with support for different
 * transport types and queued-message behavior.
 *
 * <p>Key features:
 * <ul>
 *   <li>Stream, Message and Datagram framing kinds</li>
 *   <li>Transport-based queue admission</li>
 *   <li>ReliableConnection association</li>
 *   <li>Deep copy capabilities</li>
 *   <li>Last packet marking for connection closure</li>
 * </ul>
 *
 * <p>Thread safety: This class is not thread-safe and should be used
 * within the runtime transmission lifecycle.
 *
 * @see TransportKind
 * @see ReliableConnection
 */
public final class Packet implements Comparable<Packet> {

    private static final AtomicLong ID_COUNTER = new AtomicLong(1L);

    /**
     * Carries the options and deadline used to select the packet delivery policy.
     */
    private record Delivery(DeliveryOptions options, long deadline) {
    }

    private final long id;
    private final long createdTime;
    private byte[] data;
    private DataType dataType;
    private boolean encrypted;
    private boolean lengthPrefixed;
    private TransportKind transportKind;
    private Delivery delivery;
    private int originalSize;
    private Collection<ReliableConnection> recipients;
    private byte[] fragmentBuffer;
    private boolean last;

    /**
     * Creates packet.
     *
     */
    public Packet() {
        id = ID_COUNTER.getAndIncrement();
        createdTime = TimeUtility.currentTimeMillis();
        transportKind = TransportKind.UNKNOWN;
    }


    /**
     * Retrieves the unique ID of packet.
     *
     * @return the unique {@code long} value ID of packet
     */
    public long getId() {
        return id;
    }

    /**
     * Retrieves data of binaries conveyed by the packet.
     *
     * @return data of {@code byte} array conveyed by the packet
     */
    public byte[] getData() {
        return data;
    }

    /**
     * Puts data of binaries into the packet.
     *
     * @param binaries data of {@code byte} array conveyed by the packet
     */
    public void setData(byte[] binaries) {
        data = binaries;
        originalSize = binaries.length;
    }

    /**
     * Retrieves the data type of packet.
     *
     * @return the {@link DataType} using by the packet
     * @since 0.6.7
     */
    public DataType getDataType() {
        return dataType;
    }

    /**
     * Sets data type of packet.
     *
     * @param dataType the {@link DataType} using by the packet
     * @since 0.6.7
     */
    public void setDataType(DataType dataType) {
        this.dataType = dataType;
    }

    /**
     * Returns the resolved framing kind of a queued packet.
     *
     * @return the {@link TransportKind} using by the packet
     */
    public TransportKind getTransportKind() {
        return transportKind;
    }

    /**
     * Sets the framing kind selected by the owning endpoint, not the wire header.
     *
     * @param type the {@link TransportKind} using by the packet
     */
    public void setTransportKind(TransportKind type) {
        transportKind = type;
    }

    /**
     * Determines whether the packet data is encrypted.
     *
     * @return {@code true} if the packet data is encrypted, otherwise returns {@code false}
     */
    public boolean needsEncrypted() {
        return encrypted;
    }

    /**
     * Marks the packet data is encrypted or not.
     *
     * @param encrypted is set to {@code true} if the packet data is encrypted, otherwise
     *                  {@code false}
     */
    public void needsEncrypted(boolean encrypted) {
        this.encrypted = encrypted;
    }

    /**
     * Determines whether the packet needs length prefixed value for its data.
     *
     * @return {@code true} if the packet needs length prefixed value for its data,
     * otherwise returns {@code false}
     * @since 0.6.7
     */
    public boolean hasLengthPrefixed() {
        return lengthPrefixed;
    }

    /**
     * Marks the packet to have data length prefixed or not.
     *
     * @param lengthPrefixed is set to {@code true} if the packet has length prefixed, otherwise
     *                       {@code false}
     * @since 0.6.7
     */
    public void hasLengthPrefixed(boolean lengthPrefixed) {
        this.lengthPrefixed = lengthPrefixed;
    }

    /**
     * Retrieves a collection of connections which play roles as recipients.
     *
     * @return an unmodifiable collection of {@link ReliableConnection}s and this can be empty
     * @see Collection
     */
    public Collection<ReliableConnection> getRecipients() {
        return recipients;
    }

    /**
     * Sets a collection of connections which play roles as recipients.
     *
     * @param recipients a collection of {@link ReliableConnection}s and this can be empty
     * @see Collection
     */
    public void setRecipients(Collection<ReliableConnection> recipients) {
        this.recipients = recipients;
    }

    /**
     * Retrieves the creation time of packet in milliseconds.
     *
     * @return the creation time in milliseconds ({@code long} value)
     */
    public long getCreatedTime() {
        return createdTime;
    }

    /**
     * Retrieves the real size of packet's data in bytes.
     *
     * @return the real packet's data size in {@code integer} value of bytes
     */
    public int getOriginalSize() {
        return originalSize;
    }

    /**
     * Reports whether this packet uses ordered stream framing.
     *
     * @return {@code true} if the framing kind is STREAM, otherwise
     * {@code false}
     */
    public boolean isStream() {
        return transportKind == TransportKind.STREAM;
    }

    /**
     * Reports whether this packet uses datagram delivery.
     *
     * @return {@code true} if the framing kind is DATAGRAM, otherwise
     * {@code false}
     */
    public boolean isDatagram() {
        return transportKind == TransportKind.DATAGRAM;
    }

    /**
     * Retrieves the rest of sending binaries from the packet's data.
     *
     * @return the rest of sending {@code byte} array from the packet's data
     */
    public byte[] getFragmentBuffer() {
        return fragmentBuffer;
    }

    /**
     * Updates the rest of sending binaries from the packet's data. The data may not be sent at
     * once, but it is split to some parts according to the sending process.
     *
     * @param binaries the rest of sending {@code byte} array from the packet's data
     */
    public void setFragmentBuffer(byte[] binaries) {
        fragmentBuffer = binaries;
    }

    /**
     * Determines whether the packet's data is fragmented.
     *
     * @return {@code true} if there is fragmented binaries data waiting to send (In case, the
     * packet's data could not be sent at once), otherwise returns {@code false}
     */
    public boolean isFragmented() {
        return fragmentBuffer != null;
    }

    /**
     * Determines whether the packet is the last one or not. In case this is the last sent packet,
     * it will close the connection.
     *
     * @return {@code true} if the packet is the last sent one, otherwise returns {@code false}
     * @since 0.5.0
     */
    public boolean isMarkedAsLast() {
        return last;
    }

    /**
     * Marks this packet as the last one. After sending it, the connection will be closed.
     *
     * @param markedAsLast determines if the packet is the last one or not
     * @since 0.5.0
     */
    public void setMarkedAsLast(boolean markedAsLast) {
        this.last = markedAsLast;
    }

    /**
     * Returns the delivery policy for this packet while it waits for transmission.
     *
     * @return queued-message behavior, or null for basic FIFO without expiry or replacement;
     * congestion admission is determined separately by the outbound queue policy
     */
    public DeliveryOptions getDeliveryOptions() {
        return delivery == null ? null : delivery.options();
    }

    /**
     * Sets delivery options before publishing this packet to writers. A nonzero TTL starts
     * immediately at this call, before serialization, encoding and queue admission. Packet copies
     * preserve the deadline; they do not extend it. Passing null clears the options and deadline.
     *
     * @param options the delivery options, or null to retain basic FIFO behavior
     */
    public void setDeliveryOptions(DeliveryOptions options) {
        delivery = options == null
                ? null
                : new Delivery(options, options.timeToLive().isZero()
                ? 0
                : System.nanoTime() + options.timeToLive().toNanos()
        );
    }

    /**
     * Returns the expiration deadline in nanoseconds on the monotonic clock.
     *
     * @return monotonic expiry deadline, or zero for no expiry
     */
    public long getDeliveryDeadlineNanos() {
        return delivery == null ? 0 : delivery.deadline();
    }

    @Override
    public boolean equals(Object object) {
        return (object instanceof Packet packet) && (getId() == packet.getId());
    }

    /**
     * It is generally necessary to override the <b>hashCode</b> method whenever
     * equals method is overridden, to maintain the general contract for the
     * hashCode method, which states that equal objects must have equal hash codes.
     *
     * @see <a href="https://imgur.com/x6rEAZE">Formula</a>
     */
    @Override
    public int hashCode() {
        return Long.hashCode(id);
    }

    @Override
    public int compareTo(Packet packet2) {
        Packet packet1 = this;
        return Long.compare(packet2.getId(), packet1.getId());
    }

    @Override
    public String toString() {
        return "Packet{" +
                "id=" + id +
                ", createdTime=" + createdTime +
                ", data(bytes)=" + (data != null ? data.length : "null") +
                ", dataType=" + dataType +
                ", encrypted=" + encrypted +
                ", lengthPrefixed=" + lengthPrefixed +
                ", transportKind=" + transportKind +
                ", delivery=" + delivery +
                ", originalSize=" + originalSize +
                ", recipientCount=" + (recipients == null ? 0 : recipients.size()) +
                ", last=" + last +
                ", fragmentBuffer(bytes)=" + (fragmentBuffer != null ? fragmentBuffer.length : "null") +
                '}';
    }

    /**
     * Creates a new packet identity carrying the same outgoing payload and delivery metadata.
     * The payload and recipient buffers are shared; callers must preserve their ownership.
     *
     * @return the new packet instance
     */
    public Packet deepCopy() {
        Packet packet = new Packet();
        packet.setDataType(dataType);
        packet.setData(data);
        packet.setFragmentBuffer(fragmentBuffer);
        packet.needsEncrypted(encrypted);
        packet.hasLengthPrefixed(lengthPrefixed);
        packet.setRecipients(recipients);
        packet.setTransportKind(transportKind);
        packet.setMarkedAsLast(last);
        packet.delivery = delivery;
        return packet;
    }
}
