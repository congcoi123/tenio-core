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

import com.tenio.common.data.DataCollection;
import com.tenio.core.bootstrap.annotation.EventHandler;
import com.tenio.core.entity.Player;
import com.tenio.core.entity.define.result.AccessDatagramChannelResult;
import com.tenio.core.entity.define.result.ConnectionAdmission;
import com.tenio.core.entity.define.result.ConnectionEstablishedResult;
import com.tenio.core.handler.AbstractHandler;
import com.tenio.core.handler.event.EventAccessDatagramChannelRequestValidationResult;
import com.tenio.core.handler.event.EventConnectionEstablishedResult;
import java.util.concurrent.atomic.LongAdder;
import com.tenio.core.network.entity.connection.DatagramConnection;

/**
 * Demonstrates a nonblocking application-specific admission saturation metric.
 * Integrate these branches into existing connection and Datagram result handlers,
 * retaining the application's normal successful login and Datagram flow.
 *
 * @since 2.0.0
 */
@EventHandler(profile = "admission-capacity-example")
public final class AdmissionCapacityObserver extends AbstractHandler
    implements EventConnectionEstablishedResult<DataCollection>,
        EventAccessDatagramChannelRequestValidationResult<Player> {

    private final LongAdder reliable;
    private final LongAdder datagram;

    /** Creates the example observer. */
    public AdmissionCapacityObserver() {
        this.reliable = new LongAdder();
        this.datagram = new LongAdder();
    }

    @Override
    public void onConnectionEstablishedResult(ConnectionAdmission<DataCollection> admission) {
        if (admission.result() == ConnectionEstablishedResult.REACHED_MAX_CONCURRENT_ADMISSIONS) {
            reliable.increment();
        }
        // The real application continues login only for SUCCESS.
    }

    @Override
    public void onAccessDatagramChannelRequestValidationResult(Player player, DatagramConnection datagramConnection,
                                                               AccessDatagramChannelResult result) {
        if (result == AccessDatagramChannelResult.REACHED_MAX_CONCURRENT_ADMISSIONS) {
            datagram.increment();
        }
    }

    /** @return observed reliable admission-capacity refusals */
    public long reliableCapacityRefusals() {
        return reliable.sum();
    }

    /** @return observed Datagram admission-capacity refusals */
    public long datagramCapacityRefusals() {
        return datagram.sum();
    }
}
