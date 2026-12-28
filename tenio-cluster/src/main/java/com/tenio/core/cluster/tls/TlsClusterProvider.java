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

package com.tenio.core.cluster.tls;

import com.tenio.core.cluster.ClusterProvider;
import com.tenio.core.cluster.ClusterService;
import com.tenio.core.handler.event.EventClusterRequest;
import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.GeneralSecurityException;
import java.security.KeyStore;
import java.security.cert.X509Certificate;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import javax.net.ssl.KeyManagerFactory;
import javax.net.ssl.SSLContext;
import javax.net.ssl.TrustManagerFactory;
import org.w3c.dom.Element;
import org.w3c.dom.Node;

/**
 * Builds a mutually authenticated TLS service from an explicit private peer directory.
 *
 * @since 2.0.0
 */
public final class TlsClusterProvider implements ClusterProvider {

    /**
     * XML cluster node identifier attribute.
     */
    private static final String ID_ATTRIBUTE = "id";

    /**
     * XML cluster node bind or peer address attribute.
     */
    private static final String ADDRESS_ATTRIBUTE = "address";

    /**
     * XML cluster node listener port attribute.
     */
    private static final String PORT_ATTRIBUTE = "port";

    /**
     * Maximum configured cluster queue capacity.
     */
    private static final int MAX_QUEUE_CAPACITY = 1024;

    /**
     * Maximum configured cluster message size in bytes.
     */
    private static final int MAX_MESSAGE_BYTES = 1048576;

    /**
     * Maximum configured cluster deadline in milliseconds.
     */
    private static final int MAX_TIMEOUT_MILLIS = 60000;

    /**
     * Maximum aggregate configured cluster buffer budget.
     */
    private static final long MAX_BUFFERED_BYTES = 67108864L;

    /**
     * Maximum configured remote cluster peers.
     */
    private static final int MAX_PEERS = 256;

    /**
     * Highest valid IP transport port.
     */
    private static final int MAX_PORT = 65535;

    /** Creates the provider without reading credentials or binding a socket. */
    public TlsClusterProvider() {
    }

    @Override
    public String id() {
        return "jdk-tls";
    }

    @Override
    public ClusterService prepare(Element root, EventClusterRequest responder) {
        try {
            return configure(root, responder);
        } catch (IOException | GeneralSecurityException | RuntimeException failure) {
            throw new IllegalArgumentException("Invalid Cluster settings. Check private IPs, ports, peer IDs, routes, "
                    + "capacity and PKCS12 aliases/password environment. See docs/cluster.md.");
        }
    }

    private ClusterService configure(Element root, EventClusterRequest responder)
            throws IOException, GeneralSecurityException {
        attributes(root, "enabled", "provider", ID_ATTRIBUTE, ADDRESS_ATTRIBUTE, PORT_ATTRIBUTE, "store", "password-env",
                "capacity", "max-bytes", "timeout-ms");
        String local = identifier(root.getAttribute(ID_ATTRIBUTE));
        InetSocketAddress bind = address(root);
        int capacity = limit(root, "capacity", MAX_QUEUE_CAPACITY);
        int bytes = limit(root, "max-bytes", MAX_MESSAGE_BYTES);
        int timeout = limit(root, "timeout-ms", MAX_TIMEOUT_MILLIS);
        require((long) capacity * bytes <= MAX_BUFFERED_BYTES);
        KeyStore keys = KeyStore.getInstance("PKCS12");
        KeyStore trust = KeyStore.getInstance("PKCS12");
        trust.load(null, null);
        var managers = KeyManagerFactory.getInstance(KeyManagerFactory.getDefaultAlgorithm());
        char[] password = System.getenv(root.getAttribute("password-env")).toCharArray();
        try (var stream = Files.newInputStream(Path.of(root.getAttribute("store")))) {
            require(password.length > 0);
            keys.load(stream, password);
            require(keys.isKeyEntry(local));
            managers.init(keys, password);
        } finally {
            Arrays.fill(password, '\0');
        }
        var peers = new HashMap<String, Peer>();
        var endpoints = new HashSet<InetSocketAddress>();
        endpoints.add(bind);
        var certificates = new HashSet<X509Certificate>();
        certificates.add(certificate(keys, local));
        for (Node node = root.getFirstChild(); node != null; node = node.getNextSibling()) {
            if (node instanceof Element child) {
                require(child.getTagName().equals("Peer") && child.getTextContent().isBlank()
                        && child.getElementsByTagName("*").getLength() == 0);
                attributes(child, ID_ATTRIBUTE, ADDRESS_ATTRIBUTE, PORT_ATTRIBUTE, "routes");
                String id = identifier(child.getAttribute(ID_ATTRIBUTE));
                var remote = address(child);
                require(!local.equals(id) && endpoints.add(remote) && keys.isCertificateEntry(id));
                X509Certificate certificate = certificate(keys, id);
                require(certificates.add(certificate));
                trust.setCertificateEntry(id, certificate);
                var routes = Set.of(child.getAttribute("routes").split(",", -1));
                routes.forEach(TlsClusterProvider::route);
                require(peers.putIfAbsent(id, new Peer(remote, certificate, routes)) == null);
            } else {
                require(node.getNodeType() == Node.COMMENT_NODE || node.getTextContent().isBlank());
            }
        }
        require(!peers.isEmpty() && peers.size() <= MAX_PEERS && keys.size() == peers.size() + 1);
        var trustManagers = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm());
        trustManagers.init(trust);
        var context = SSLContext.getInstance("TLSv1.3");
        context.init(managers.getKeyManagers(), trustManagers.getTrustManagers(), null);
        return new TlsCluster(context, bind, Map.copyOf(peers), responder, capacity, bytes, timeout);
    }

    private static X509Certificate certificate(KeyStore store, String id) throws GeneralSecurityException {
        var certificate = (X509Certificate) store.getCertificate(id);
        certificate.checkValidity();
        return certificate;
    }

    private static void attributes(Element element, String... required) {
        require(element.getAttributes().getLength() == required.length);
        for (String name : required) {
            require(!element.getAttribute(name).isBlank());
        }
    }

    private static String identifier(String value) {
        require(value.matches("[a-z][a-z0-9-]{0,62}"));
        return value;
    }

    static void route(String value) {
        require(value.matches("[A-Za-z0-9_./-]{1,128}"));
    }

    private static int limit(Element element, String name, int maximum) {
        int value = Integer.parseInt(element.getAttribute(name));
        require(value > 0 && value <= maximum);
        return value;
    }

    private static InetSocketAddress address(Element element) throws IOException {
        String literal = element.getAttribute(ADDRESS_ATTRIBUTE);
        require(literal.matches("[0-9]{1,3}(\\.[0-9]{1,3}){3}"));
        var address = InetAddress.getByName(literal);
        require(address.getHostAddress().equals(literal)
                && (address.isSiteLocalAddress() || address.isLoopbackAddress()));
        return new InetSocketAddress(address, limit(element, PORT_ATTRIBUTE, MAX_PORT));
    }

    private static void require(boolean valid) {
        if (!valid) {
            throw new IllegalArgumentException("Invalid peer configuration");
        }
    }

    /** Exact peer destination, pinned certificate and inbound route permissions. */
    record Peer(InetSocketAddress address, X509Certificate certificate, Set<String> routes) {
    }
}
