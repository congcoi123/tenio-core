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

package com.tenio.core.command.client;

import com.tenio.core.entity.Player;
import com.tenio.core.network.entity.connection.Connection;
import com.tenio.core.server.session.SessionManager;
import com.tenio.core.session.internal.LogicalSessionRegistry.Binding;
import com.tenio.core.api.session.Session;

import java.util.Objects;
import java.util.Optional;

/**
 * Captured authenticated command ownership for synchronous response construction on the executing
 * thread. A response to the same player/session may not follow an intervening replacement.
 *
 * <p>Scopes are not inherited by independently scheduled tasks; those tasks must capture their
 * response address before crossing the asynchronous boundary or intentionally address a fresh
 * logical owner. No thread retains a scope once its invocation returns or throws.
 *
 * @since 2.0.0
 */
public final class AuthenticatedCommandScope {

    /**
     * Captures the player and its exact connection binding for the duration of a command invocation.
     */
    private record Context(Player player, Binding binding) {
    }

    private static final ThreadLocal<Context> CURRENT = new ThreadLocal<>();

    private AuthenticatedCommandScope() {
        // Static runtime scope operations only.
    }

    /**
     * Retrieves the original authenticated generation when addressing the same player object.
     *
     * @param player the response target
     * @return the command's original ownership token, if it belongs to that player
     */
    public static Optional<Binding> forPlayer(Player player) {
        Context context = CURRENT.get();
        return context != null && context.player() == player ? Optional.of(context.binding()) : Optional.empty();
    }

    /**
     * Retrieves the original authenticated generation when addressing the same logical session.
     *
     * @param session the response target
     * @return the command's original ownership token, if it belongs to that incarnation
     */
    public static Optional<Binding> forSession(Session session) {
        Context context = CURRENT.get();
        return context != null && context.binding().session() == session
                ? Optional.of(context.binding()) : Optional.empty();
    }

    /**
     * Runs a synchronous authenticated event callback only for the actual captured sender.
     * Responses addressed within this invocation are fenced to that sender's generation.
     *
     * @param manager the runtime session authority
     * @param player the authenticated player
     * @param connection the actual sending connection
     * @param binding the captured owner token
     * @param invocation the synchronous callback
     * @return whether the invocation ran
     * @since 2.0.0
     */
    public static boolean runIfCurrent(SessionManager manager, Player player, Connection connection,
            Binding binding, Runnable invocation) {
        Objects.requireNonNull(invocation, "invocation");
        if (!manager.isCurrent(player, connection, binding)) {
            return false;
        }
        run(player, binding, invocation);
        return true;
    }

    static void run(Player player, Binding binding, Runnable invocation) {
        Context previous = CURRENT.get();
        CURRENT.set(new Context(player, binding));
        try {
            invocation.run();
        } finally {
            if (previous == null) {
                CURRENT.remove();
            } else {
                CURRENT.set(previous);
            }
        }
    }
}
