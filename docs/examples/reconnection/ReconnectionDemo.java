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

package example.reconnection;

import com.tenio.common.data.DataCollection;
import com.tenio.common.data.DataType;
import com.tenio.common.data.DataUtility;
import com.tenio.common.data.zero.ZeroMap;
import com.tenio.common.data.zero.utility.ZeroUtility;
import com.tenio.core.ApplicationLauncher;
import com.tenio.core.bootstrap.annotation.Component;
import com.tenio.core.bootstrap.annotation.EventHandler;
import com.tenio.core.entity.Player;
import com.tenio.core.entity.define.result.ConnectionAdmission;
import com.tenio.core.handler.AbstractHandler;
import com.tenio.core.handler.event.EventConnectionEstablishedResult;
import com.tenio.core.handler.event.EventPlayerConnectionReplacing;
import com.tenio.core.handler.event.EventPlayerConnectionResumed;
import com.tenio.core.handler.event.EventPlayerConnectionRetry;
import com.tenio.core.handler.event.EventPlayerLogin;
import com.tenio.core.network.entity.connection.ReliableConnection;
import com.tenio.core.recovery.RecoveryManager;
import com.tenio.core.recovery.RecoveryPolicy;

import java.io.ByteArrayOutputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.WebSocket;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;
import java.util.function.Supplier;

/**
 * Local-only exercise of both recovery mechanisms over real loopback Message connections.
 * An ephemeral demonstration account secret substitutes for a real account service.
 * No credential is stored on disk or printed. Plain loopback transport is not a deployment model.
 */
public final class ReconnectionDemo {

    /** Serializes this demonstration account's snapshot and mutations. */
    private static final Object DEMO_STATE_LOCK = new Object();

    /** Demonstration account identity. */
    private static final String IDENTITY = "demo-player";
    /** Property that proves the registered Player survived rather than being recreated. */
    private static final String STATE_ID = "state-id";
    /** Number of random bytes for the disposable demonstration credential. */
    private static final int CREDENTIAL_BYTES = 32;
    /** Maximum time for an individual local verification operation. */
    private static final Duration WAIT = Duration.ofSeconds(10);
    /** Delay between bounded checks of the server-side binding. */
    private static final long POLL_MILLIS = 20;
    /** Maximum number of received replies held by one demonstration client. */
    private static final int REPLY_CAPACITY = 8;
    /** Maximum incoming bytes for one demonstration reply. */
    private static final int MESSAGE_BYTES = 64 * 1024;

    private ReconnectionDemo() {
    }

    /**
     * Runs exactly one configured mode in a JVM, including server startup and shutdown.
     *
     * @param args application or token, XML path, and a loopback port
     * @throws Exception if a connection, recovery or verification step fails
     */
    public static void main(String[] args) throws Exception {
        if (args.length != 3 || !List.of("application", "token").contains(args[0])) {
            throw new IllegalArgumentException("Expected application|token, configuration XML and port");
        }
        boolean tokenMode = "token".equals(args[0]);
        int port = Integer.parseInt(args[2]);
        byte[] random = new byte[CREDENTIAL_BYTES];
        new SecureRandom().nextBytes(random);
        String secret = Base64.getUrlEncoder().withoutPadding().encodeToString(random);
        var components = new ArrayList<Object>();
        components.add(new Login(secret));
        components.add(new Replacement());
        if (tokenMode) {
            components.add(new TokenRecovery());
        } else {
            components.add(new ApplicationRecovery(secret));
        }

        var server = ApplicationLauncher.startEmbedded(args[1], components,
                Map.of("transport.web.port", Integer.toString(port)));
        var api = server.getApi();
        URI uri = URI.create("ws://127.0.0.1:" + port + "/websocket");
        try (var http = HttpClient.newBuilder().connectTimeout(WAIT).build()) {
            require((api.getRecoveryManager() != null) == tokenMode, "Unexpected recovery policy selection");
            try (var first = new Peer(http, uri)) {
                first.send(account("login", secret));
                var welcome = first.receive("welcome");
                String stateId = welcome.getZeroMap("snapshot").getString(STATE_ID);
                Player original = api.getPlayerByIdentity(IDENTITY).orElseThrow();
                ReliableConnection old = original.getConnection().orElseThrow();
                String token = tokenMode ? welcome.getString("resume-token") : null;

                // Simulate network loss, not an explicit application logout.
                first.socket.abort();
                await(() -> api.getPlayerByIdentity(IDENTITY).orElse(null) == original
                        && !original.containsConnection(), "The original Player was not retained");
                System.out.println("PASS: unexpected loss retained the original Player with no connection");

                try (var denied = new Peer(http, uri)) {
                    denied.send(tokenMode ? resume("not-a-valid-token", 0) : account("resume", secret + "-wrong"));
                    if (!tokenMode) {
                        denied.receive("rejected");
                    }
                    denied.awaitClosed();
                    require(api.getPlayerByIdentity(IDENTITY).orElse(null) == original
                            && !original.containsConnection(), "Invalid recovery altered the retained Player");
                }
                System.out.println("PASS: invalid credentials refused without creating another Player");

                try (var second = new Peer(http, uri)) {
                    second.send(tokenMode ? resume(token, welcome.getLong("sequence")) : account("resume", secret));
                    var restored = second.receive("resumed");
                    require(api.getPlayerByIdentity(IDENTITY).orElse(null) == original,
                            "Recovery created a different Player");
                    ReliableConnection current = original.getConnection().orElseThrow();
                    require(current != old, "Recovery did not replace the ReliableConnection");
                    require(stateId.equals(restored.getZeroMap("snapshot").getString(STATE_ID)),
                            "Recovery lost application state");
                    System.out.println("PASS: new connection, same Player and application state");

                    if (tokenMode) {
                        require(!token.equals(restored.getString("resume-token")), "Token was not rotated");
                        try (var stale = new Peer(http, uri)) {
                            stale.send(resume(token, restored.getLong("sequence")));
                            stale.awaitClosed();
                            require(original.getConnection().orElse(null) == current, "Stale token evicted the owner");
                        }
                        token = restored.getString("resume-token");
                        System.out.println("PASS: rotated token and rejected old token");
                    }

                    try (var third = new Peer(http, uri)) {
                        third.send(tokenMode ? resume(token, restored.getLong("sequence")) : account("resume", secret));
                        var replaced = third.receive("resumed");
                        second.receive("replaced");
                        second.awaitClosed();
                        require(original.getConnection().orElse(null) != current
                                && api.getPlayerByIdentity(IDENTITY).orElse(null) == original
                                && stateId.equals(replaced.getZeroMap("snapshot").getString(STATE_ID)),
                                "Active replacement changed the Player or state");
                        System.out.println("PASS: old active route notified and retired; replacement owns the Player");
                    }
                }
            }
        } finally {
            server.shutdown();
        }
        System.out.println("PASS: " + args[0] + " reconnection walkthrough");
    }

    private static ZeroMap account(String kind, String secret) {
        return ZeroUtility.newZeroMap().putString("kind", kind).putString("identity", IDENTITY)
                .putString("credential", secret);
    }

    private static ZeroMap resume(String token, long sequence) {
        return ZeroUtility.newZeroMap().putString("kind", "resume").putString("identity", IDENTITY)
                .putString("resume-token", token).putLong("sequence", sequence);
    }

    private static String text(ZeroMap request, String key) {
        return request.containsKey(key) ? request.getString(key) : null;
    }

    private static boolean verified(ZeroMap request, String secret) {
        String supplied = text(request, "credential");
        return IDENTITY.equals(text(request, "identity")) && supplied != null
                && MessageDigest.isEqual(secret.getBytes(StandardCharsets.UTF_8),
                supplied.getBytes(StandardCharsets.UTF_8));
    }

    private static ZeroMap snapshotOf(Player player) {
        var data = ZeroUtility.newZeroMap().putString("identity", player.getIdentity())
                .putString(STATE_ID, (String) player.getProperty(STATE_ID));
        player.getCurrentRoom().ifPresent(room -> data.putLong("room", room.getId()));
        return data;
    }

    private static void require(boolean condition, String reason) {
        if (!condition) {
            throw new IllegalStateException(reason);
        }
    }

    private static void await(BooleanSupplier condition, String failure) throws InterruptedException {
        long deadline = System.nanoTime() + WAIT.toNanos();
        while (!condition.getAsBoolean()) {
            require(System.nanoTime() < deadline, failure);
            Thread.sleep(POLL_MILLIS);
        }
    }

    /**
     * Initial login is shared by both modes; only successful authenticated login enrolls a Player.
     */
    @EventHandler
    public static final class Login extends AbstractHandler
            implements EventConnectionEstablishedResult<DataCollection>, EventPlayerLogin<Player> {

        private final String secret;

        /**
         * Creates an explicitly supplied local-only authentication component.
         *
         * @param secret disposable demonstration account credential
         */
        public Login(String secret) {
            this.secret = secret;
        }

        @Override
        public void onConnectionEstablishedResult(ConnectionAdmission<DataCollection> admission) {
            if (admission.isRefused()) {
                admission.connection().ifPresent(connection -> reject(connection));
                return;
            }
            ReliableConnection connection = admission.connection().orElseThrow();
            if (!(admission.message().orElse(null) instanceof ZeroMap request)
                    || !"login".equals(text(request, "kind")) || !verified(request, secret)) {
                // In particular, a failed application-managed resume must never create a new Player.
                reject(connection);
                return;
            }
            api().login(IDENTITY, connection);
        }

        private void reject(ReliableConnection connection) {
            connectionResponse().setContent(map().putString("kind", "rejected"))
                    .setRecipientConnection(connection).writeThenClose();
        }

        @Override
        public void onPlayerLogin(Player player) {
            player.setProperty(STATE_ID, UUID.randomUUID().toString());
            var welcome = map().putString("kind", "welcome").putZeroMap("snapshot", snapshotOf(player));
            var manager = api().getRecoveryManager();
            if (manager != null) {
                welcome.putString("resume-token", manager.issue(player)).putLong("sequence", 0);
            }
            connectionResponse().setContent(welcome).setRecipientConnection(player.getConnection().orElseThrow())
                    .write();
        }
    }

    /**
     * Reauthenticates against the application's own account credential; Core rebinds the Player.
     */
    @EventHandler(profile = "application-reconnect-example")
    public static final class ApplicationRecovery extends AbstractHandler
            implements EventPlayerConnectionRetry<Player, DataCollection>, EventPlayerConnectionResumed<Player> {

        private final String secret;

        /**
         * Creates a local application-managed recovery handler.
         *
         * @param secret demonstration account credential
         */
        public ApplicationRecovery(String secret) {
            this.secret = secret;
        }

        @Override
        public Optional<Player> onPlayerConnectionRetry(ReliableConnection connection, DataCollection message) {
            if (!(message instanceof ZeroMap request) || !"resume".equals(text(request, "kind"))
                    || !verified(request, secret)) {
                return Optional.empty();
            }
            return api().getPlayerByIdentity(IDENTITY).filter(player -> !player.isReconnectGracePeriodExpired());
        }

        @Override
        public void onPlayerConnectionResumed(Player player, ReliableConnection connection) {
            synchronized (DEMO_STATE_LOCK) {
                connectionResponse().setContent(map().putString("kind", "resumed")
                                .putZeroMap("snapshot", snapshotOf(player)))
                        .setRecipientConnection(connection).write();
            }
        }
    }

    /**
     * Token-based recovery with a current snapshot instead of an application-managed credential retry.
     */
    @Component(profile = "token-reconnect-example")
    public static final class TokenRecovery extends AbstractHandler implements RecoveryPolicy {

        /** Creates the snapshot policy. */
        public TokenRecovery() {
        }

        @Override
        public Credentials credentials(ReliableConnection connection, DataCollection message) {
            if (!(message instanceof ZeroMap request)
                    || (!"resume".equals(text(request, "kind")) && !request.containsKey("resume-token"))) {
                return null;
            }
            return new Credentials(text(request, "identity"), text(request, "resume-token"),
                    request.containsKey("sequence") ? request.getLong("sequence") : 0);
        }

        @Override
        public Snapshot snapshot(Player player, long sequence) {
            return new Snapshot(sequence, snapshotOf(player));
        }

        @Override
        public void recover(Player player, ReliableConnection connection, Supplier<RecoveryManager.Result> capture) {
            synchronized (DEMO_STATE_LOCK) {
                resumed(player, connection, capture.get());
            }
        }

        @Override
        public void resumed(Player player, ReliableConnection connection, RecoveryManager.Result result) {
            ZeroMap snapshot = (ZeroMap) DataUtility.binariesToCollection(result.snapshot().type(),
                    result.snapshot().bytes());
            connectionResponse().setContent(map().putString("kind", "resumed")
                            .putString("resume-token", result.token()).putLong("sequence", result.sequence())
                            .putZeroMap("snapshot", snapshot))
                    .setRecipientConnection(connection).write();
        }
    }

    /**
     * Optional final notification to the old physical route, never to the logical Player.
     */
    @EventHandler
    public static final class Replacement extends AbstractHandler
            implements EventPlayerConnectionReplacing<Player> {

        /** Creates the replacement observer. */
        public Replacement() {
        }

        @Override
        public void onPlayerConnectionReplacing(Player player, ReliableConnection oldConnection,
                                                 ReliableConnection replacementConnection) {
            connectionResponse().setContent(map().putString("kind", "replaced"))
                    .setRecipientConnection(oldConnection).writeThenClose();
        }
    }

    /**
     * Small bounded JDK Message client for the loopback example; production native clients can use the SDK.
     */
    private static final class Peer implements WebSocket.Listener, AutoCloseable {

        private final ArrayBlockingQueue<ZeroMap> messages;
        private final ByteArrayOutputStream fragments;
        private final CompletableFuture<Void> closed;
        private final WebSocket socket;

        private Peer(HttpClient http, URI uri) throws Exception {
            this.messages = new ArrayBlockingQueue<>(REPLY_CAPACITY);
            this.fragments = new ByteArrayOutputStream();
            this.closed = new CompletableFuture<>();
            socket = http.newWebSocketBuilder().connectTimeout(WAIT).buildAsync(uri, this)
                    .get(WAIT.toMillis(), TimeUnit.MILLISECONDS);
        }

        private void send(ZeroMap message) throws Exception {
            byte[] data = message.toBinaries();
            ByteBuffer packet = ByteBuffer.allocate(data.length + 1).put(DataType.ZERO.getValue()).put(data).flip();
            socket.sendBinary(packet, true).get(WAIT.toMillis(), TimeUnit.MILLISECONDS);
        }

        private ZeroMap receive(String kind) throws Exception {
            ZeroMap reply = messages.poll(WAIT.toMillis(), TimeUnit.MILLISECONDS);
            require(reply != null && kind.equals(reply.getString("kind")), "Expected reply: " + kind);
            return reply;
        }

        private void awaitClosed() throws Exception {
            closed.get(WAIT.toMillis(), TimeUnit.MILLISECONDS);
        }

        @Override
        public void onOpen(WebSocket webSocket) {
            webSocket.request(1);
        }

        @Override
        public CompletionStage<?> onBinary(WebSocket webSocket, ByteBuffer data, boolean last) {
            require(data.remaining() <= MESSAGE_BYTES - fragments.size(), "Oversized demonstration reply");
            byte[] chunk = new byte[data.remaining()];
            data.get(chunk);
            fragments.writeBytes(chunk);
            if (last) {
                byte[] packet = fragments.toByteArray();
                fragments.reset();
                require(packet.length > 1 && packet[0] == DataType.ZERO.getValue(), "Unexpected packet type");
                ZeroMap reply = (ZeroMap) DataUtility.binariesToCollection(DataType.ZERO,
                        Arrays.copyOfRange(packet, 1, packet.length));
                require(messages.offer(reply), "Demonstration receive queue is full");
            }
            webSocket.request(1);
            return CompletableFuture.completedFuture(null);
        }

        @Override
        public CompletionStage<?> onClose(WebSocket webSocket, int statusCode, String reason) {
            closed.complete(null);
            return CompletableFuture.completedFuture(null);
        }

        @Override
        public void onError(WebSocket webSocket, Throwable failure) {
            closed.completeExceptionally(failure);
        }

        @Override
        public void close() {
            socket.abort();
        }
    }
}
