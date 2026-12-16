package tv.miqat.companion;

import android.content.Context;
import tv.miqat.companion.lan.*;
import java.net.InetAddress;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.*;
import javax.net.ssl.SSLServerSocket;
import static tv.miqat.companion.LanCheck.*;

@SuppressWarnings("try")
final class PeerVersionCheck implements AutoCloseable {
    private final SSLServerSocket listener;
    private final FutureTask<Void> worker;
    private volatile String header = "", profile = "android", name = "Fixture TV", missingRemote;
    private volatile int version = 1, status = 200, afterAck = 200, posts;
    private volatile String commands = "[\"device.home\",\"fixture.new-command\"]";

    private PeerVersionCheck(TlsIdentity identity, String credential, String settings) throws Exception {
        listener = (SSLServerSocket) identity.context().getServerSocketFactory()
                .createServerSocket(0, 4, InetAddress.getByName("127.0.0.1"));
        worker = new FutureTask<>(() -> {
            try {
                while (!listener.isClosed()) try (var socket = listener.accept()) {
                    socket.setSoTimeout(5000);
                    var input = new java.io.DataInputStream(socket.getInputStream());
                    byte[] prefix = new byte["POST /v2/".length()];
                    input.readFully(prefix);
                    boolean candidatePost = "POST /v2/".equals(new String(prefix, StandardCharsets.US_ASCII));
                    byte[] route = candidatePost ? "POST /v1/".getBytes(StandardCharsets.US_ASCII) : prefix;
                    Http.Request request = Http.read(new java.io.SequenceInputStream(new java.io.ByteArrayInputStream(route), input), 65536);
                    check(("Bearer " + credential).equals(request.headers.get("authorization")));
                    if (request.method.equals("POST")) posts++;
                    String body = switch (request.path) {
                        case "/v1/info" -> Json.object("protocol", version).put("name", name).put("profile", profile).toString();
                        case "/v1/remote" -> "{\"inputs\":[],\"commands\":" + commands + "}";
                        case "/v1/command" -> "{\"status\":\"accepted\"}";
                        case "/v1/pair-complete" -> {
                            check(candidatePost && "2".equals(request.headers.get("miqat-protocol")));
                            status = 200;
                            yield "{\"state\":\"paired\"}";
                        }
                        case "/v1/settings" -> Json.read(settings).put("customAdhanSync", true).toString();
                        default -> throw new AssertionError("Unexpected route " + request.path);
                    };
                    if (status != 200) body = status == 409 ? "{\"error\":\"protocol-mismatch\"}" : "{\"error\":\"failed\"}";
                    boolean missing = missingRemote != null && request.path.equals("/v1/remote");
                    String response = "HTTP/1.1 " + (missing ? 404 : status) + " Result\r\n" + (missing ? missingRemote : header) + "Content-Type: application/json\r\nContent-Length: "
                            + body.getBytes(StandardCharsets.UTF_8).length + "\r\n\r\n" + body;
                    socket.getOutputStream().write(response.getBytes(StandardCharsets.UTF_8));
                    if (request.path.equals("/v1/pair-complete")) status = afterAck;
                }
            } catch (java.net.SocketException ended) {
                if (!listener.isClosed()) throw ended;
            }
            return null;
        });
        new Thread(worker, "paired-peer-fixture").start();
    }

    @Override public void close() throws Exception {
        listener.close();
        worker.get(8, TimeUnit.SECONDS);
    }

    static void run(Context context, TlsIdentity identity, Phones.Phone grant, Catalog catalog, String snapshot) throws Exception {
        try (PeerVersionCheck peer = new PeerVersionCheck(identity, grant.credential(), snapshot);
                PhoneFixture fixture = new PhoneFixture(context)) {
            int port = peer.listener.getLocalPort();
            Phones.Phone phone = new Phones.Phone("https://127.0.0.1:" + port, grant.pin,
                    grant.certificate, grant.id, grant.secret, grant.name, grant.profile, false);
            fixture.store.put(phone);
            LanConfig wire = new LanConfig(LanConfig.read(context).put("port", port).put("version", 2));
            LanTv tv = new LanTv(context, fixture.store, phone, catalog, wire);
            check(tv.connect());
            rejects(tv::read);
            check("pairProtocolUpdate".equals(tv.peerMessage));
            check(tv.readRemote().getJSONArray("commands").toString().equals("[\"device.home\"]"));
            check(tv.command("device.home", "").getString("status").equals("accepted"));
            peer.commands = "[]";
            rejects(() -> tv.command("device.home", ""));
            peer.version = 2;
            peer.header = "Miqat-Protocol: 2\r\n";
            var baseline = tv.read().getValues();
            peer.header = "";
            peer.version = 1;
            rejects(() -> tv.apply(baseline, java.util.Collections.singletonMap("display.size", "110")));
            java.io.File recording = new java.io.File(fixture.directory, "recording");
            java.nio.file.Files.write(recording.toPath(), new byte[]{1});
            rejects(() -> tv.syncRecording("reminders.voice", recording, null));
            check("pairProtocolUpdate".equals(tv.peerMessage));
            peer.version = 2;
            for (String invalid : new String[]{"", "Miqat-Protocol: 02\r\n",
                    "Miqat-Protocol: 2\r\nmiqat-protocol: 2\r\n", "Miqat-Protocol: 3\r\n"}) {
                peer.header = invalid;
                check(!tv.connect() && tv.peerMessage == null);
            }
            peer.header = "";
            peer.version = 1;
            for (String invalid : new String[]{"Miqat-Protocol: 01\r\n", "Miqat-Protocol: 1\r\nmiqat-protocol: 1\r\n"}) {
                peer.missingRemote = invalid;
                rejects(tv::readRemote);
            }
            peer.name = "";
            check(!tv.connect() && tv.peerMessage == null);
            peer.name = "Fixture TV";
            peer.profile = "lg";
            check(!tv.connect() && "pairing_rejected".equals(tv.peerMessage));
            peer.profile = "android";
            peer.status = 403;
            check(!tv.connect() && "pairing_rejected".equals(tv.peerMessage));
            peer.status = 503;
            check(!tv.connect() && tv.peerMessage == null);
            peer.status = 200;
            peer.version = 3;
            peer.header = "Miqat-Protocol: 3\r\n";
            rejects(tv::readRemote);
            check("pairPhoneProtocolUpdate".equals(tv.peerMessage) && peer.posts == 1);
            peer.status = 409;
            rejects(tv::read);
            check("pairPhoneProtocolUpdate".equals(tv.peerMessage));
            fixture.store.remove(phone);
            peer.version = 2;
            peer.header = "Miqat-Protocol: 2\r\n";
            peer.status = 403;
            Phones.Phone legacy = new Phones.Phone(phone.url, phone.pin, phone.certificate, phone.id, phone.secret, phone.name, "", true);
            fixture.store.put(legacy);
            LanConfig v1 = new LanConfig(LanConfig.read(context).put("port", port).put("version", 1));
            check(!new LanTv(context, fixture.store, legacy, catalog, v1).connect() && peer.posts == 1);
            fixture.store.remove(legacy);
            Phones.Phone pending = fixture.store.putPending(null, legacy.withPendingProtocol(2));
            LanTv recovered = new LanTv(context, fixture.store, pending, catalog, wire);
            peer.header = "";
            check(!recovered.connect() && peer.posts == 1);
            peer.header = "Miqat-Protocol: 2\r\n";
            peer.afterAck = 403;
            check(!recovered.connect() && peer.posts == 2 && fixture.store.read().size() == 1
                    && pending.json().toString().equals(fixture.store.read().get(0).json().toString()));
            peer.afterAck = 200;
            check(recovered.connect() && peer.posts == 3 && !fixture.store.read().get(0).pending);
        }
    }
}
