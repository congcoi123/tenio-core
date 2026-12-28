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

package example;

import com.tenio.core.bootstrap.annotation.EventHandler;
import com.tenio.core.entity.Player;
import com.tenio.core.entity.define.result.PlayerRequestRejectionReason;
import com.tenio.core.handler.AbstractHandler;
import com.tenio.core.handler.event.EventPlayerRequestRejected;
import java.util.Optional;

/**
 * Demonstrates an application-defined response to command rate limiting or execution saturation.
 * Production handlers should throttle notifications when appropriate to avoid outbound congestion.
 *
 * @since 2.0.0
 */
@EventHandler(profile = "capabilities-example")
public final class RequestRejections extends AbstractHandler implements EventPlayerRequestRejected<Player> {

    /** Creates the example rejection observer. */
    public RequestRejections() {
    }

    @Override
    public void onPlayerRequestRejected(Player player, PlayerRequestRejectionReason reason,
                                        Optional<Short> commandCode) {
        var content = map().putString("error", reason.name());
        commandCode.ifPresent(code -> content.putShort("op", code));
        response().setContent(content).setRecipientPlayer(player).write();
    }
}
