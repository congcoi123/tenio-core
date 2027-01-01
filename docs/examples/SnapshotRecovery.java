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
import com.tenio.common.data.DataUtility;
import com.tenio.common.data.zero.ZeroMap;
import com.tenio.core.bootstrap.annotation.Component;
import com.tenio.core.entity.Player;
import com.tenio.core.handler.AbstractHandler;
import com.tenio.core.network.entity.connection.ReliableConnection;
import com.tenio.core.recovery.RecoveryManager;
import com.tenio.core.recovery.RecoveryPolicy;

import java.util.function.Supplier;

/**
 * Application-specific recovery envelope. Add your authoritative gameplay fields to snapshot().
 * Enroll after successful login with api().getRecoveryManager().issue(player), and privately send
 * the returned token. Use the same application-owned state lock for all related mutations and broadcasts.
 */
@Component(profile = "recovery-example")
public final class SnapshotRecovery extends AbstractHandler implements RecoveryPolicy {

    /** Shared snapshot state lock for this standalone example; share it with the game service. */
    private final Object stateLock;

    /** Creates the lock protecting recovery snapshot state. */
    public SnapshotRecovery() {
        this.stateLock = new Object();
    }

    /**
     * @return the application context also used by the demo mutation service
     */
    public Object stateLock() {
        return stateLock;
    }

    @Override
    public Credentials credentials(ReliableConnection connection, DataCollection message) {
        if (!(message instanceof ZeroMap request) || !request.containsKey("resume-token")) {
            return null;
        }
        return new Credentials(
                request.getString("identity"),
                request.getString("resume-token"),
                request.containsKey("sequence") ? request.getLong("sequence") : 0
        );
    }

    @Override
    public Snapshot snapshot(Player player, long cursor) {
        var data = map().putString("identity", player.getIdentity());
        player.getCurrentRoom().ifPresent(room -> data.putLong("room", room.getId()));
        return new Snapshot(cursor, data);
    }

    @Override
    public void recover(Player player, ReliableConnection connection, Supplier<RecoveryManager.Result> capture) {
        synchronized (stateLock) {
            resumed(player, connection, capture.get());
        }
    }

    @Override
    public void resumed(Player player, ReliableConnection connection, RecoveryManager.Result result) {
        var snapshot = (ZeroMap) DataUtility.binariesToCollection(result.snapshot().type(), result.snapshot().bytes());
        var content = map()
                        .putString("resume-token", result.token())
                        .putLong("sequence", result.sequence())
                        .putZeroMap("snapshot", snapshot);
        connectionResponse().setContent(content).setRecipientConnection(connection).write();
    }
}
