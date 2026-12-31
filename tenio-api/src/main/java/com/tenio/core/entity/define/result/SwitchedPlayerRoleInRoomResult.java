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

package com.tenio.core.entity.define.result;

/**
 * Describes the outcome of switching a room member between participant and spectator roles.
 * The requested direction identifies the target role; capacity and slot failures are distinct.
 */
public enum SwitchedPlayerRoleInRoomResult {

    /**
     * The role switch completed successfully.
     */
    SUCCESS,
    /**
     * The supplied Player instance is no longer a registered member of the room.
     *
     * @since 2.0.0
     */
    PLAYER_NOT_IN_ROOM,
    /**
     * The requested participant or spectator role has reached its configured capacity.
     *
     * @since 2.0.0
     */
    TARGET_ROLE_FULL,
    /**
     * The requested explicit participant slot is invalid or occupied, even though participant
     * capacity remains available.
     *
     * @since 2.0.0
     */
    TARGET_SLOT_UNAVAILABLE
}
