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

package com.tenio.core.entity.discovery;

/**
 * Public room fields that a discovery service may read.
 * No room internals or private properties are exposed.
 *
 * @since 2.0.0
 */
public interface RoomSummarySource {

    /**
     * Identifies the room.
     *
     * @return room identifier
     */
    long getId();

    /**
     * Provides the room name.
     *
     * @return public room name
     */
    String getName();

    /**
     * Reports participant capacity.
     *
     * @return maximum participants
     */
    int getMaxParticipants();

    /**
     * Reports current participant count.
     *
     * @return current participant count
     */
    int getSnapshotParticipantCount();

    /**
     * Reports whether this room is active.
     *
     * @return active state
     */
    boolean isActivated();
}
