package tv.miqat.companion.lan;

import org.json.JSONObject;
import android.util.Log;
import java.io.IOException;
import java.io.InputStream;
import java.io.File;
import java.io.FileInputStream;
import java.net.Proxy;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.security.cert.X509Certificate;
import java.security.cert.CertificateFactory;
import java.security.KeyStore;
import java.io.ByteArrayInputStream;
import java.util.Base64;
import tv.miqat.core.CompanionProtocol;
import javax.net.ssl.HttpsURLConnection;
import javax.net.ssl.SSLContext;
import javax.net.ssl.SSLSocketFactory;
import javax.net.ssl.TrustManagerFactory;

/** The TV's scanned certificate is the trust anchor for this client only. */
public final class LanClient {
    public static final class PairingRejected extends IOException {
        private static final long serialVersionUID = 1L;
        public PairingRejected(String message) { super(message); }
    }

    public static final class ProtocolMismatch extends IOException {
        private static final long serialVersionUID = 1L;
        public final String messageKey;
        public ProtocolMismatch(int local, int peer) {
            super("TV companion protocol differs");
            messageKey = CompanionProtocol.INSTANCE.updateMessage(local, peer, true);
        }
    }

    public String postRoute(String name) { return "/v" + config.version + "/" + name; }

    public Result identity(String credential) throws Exception {
        if (credential == null) throw new PairingRejected("Missing paired TV credential");
        return request("GET", "/v1/info", null, null, credential, null, 0);
    }

    public int pairedVersion(String credential, String profile) throws Exception {
        return pairedIdentity(credential, profile).protocol();
    }

    public record Peer(int protocol, String version) {}

    public Peer pairedIdentity(String credential, String profile) throws Exception {
        Result info = identity(credential).paired();
        if (info.status != 200) throw new IOException("TV identity unavailable");
        if (!profile.equals(info.body.opt("profile"))) throw new PairingRejected("TV platform changed");
        return new Peer(info.body.getInt("protocol"), info.body.optString("version", ""));
    }

    public static final class InventoryUnavailable extends IOException {
        private static final long serialVersionUID = 1L;
        private InventoryUnavailable(String message, Throwable cause) { super(message, cause); }
    }

    public final class Remote {
        public final int version;
        private final String credential;
        private Remote(int version, String credential) { this.version = version; this.credential = credential; }
        private LanClient owner() { return LanClient.this; }
        public boolean canReuse(Remote previous, String action) {
            return previous != null && previous.owner() == LanClient.this && Pairing.equal(credential, previous.credential)
                    && CompanionProtocol.INSTANCE.canUseAdvertisedStop(action, config.version, version, previous.version);
        }
        public Result read() throws Exception {
            return request("GET", "/v1/remote", null, null, credential, null, version).paired();
        }
        public Result command(JSONObject body) throws Exception {
            return request("POST", "/v" + version + "/command", body, null, credential, null, version).paired();
        }
    }

    public Remote pairedRemote(String credential, String profile) throws Exception {
        int peer = pairedVersion(credential, profile);
        if (!CompanionProtocol.INSTANCE.supportsPairedRemote(config.version, peer)) throw new ProtocolMismatch(config.version, peer);
        return new Remote(peer, credential);
    }
    public static final class Result {
        public final int status;public final JSONObject body;
        Result(int status,JSONObject body){this.status=status;this.body=body;}
        public Result paired() throws PairingRejected {
            if (status == 401 || status == 403) throw new PairingRejected("TV refused paired credential");
            return this;
        }
    }
    private final Endpoint endpoint;
    private final LanConfig config;
    private final SSLSocketFactory factory;
    private final X509Certificate certificate;
    /** Fetch only the certificate; the scanned fingerprint must validate before any application data. */
    @android.annotation.SuppressLint("CustomX509TrustManager")
    public static String certificate(Endpoint endpoint,LanConfig config)throws Exception {
        SSLContext tls=SSLContext.getInstance("TLS");
        javax.net.ssl.X509TrustManager pinned=new javax.net.ssl.X509TrustManager(){
            public X509Certificate[] getAcceptedIssuers(){return new X509Certificate[0];}
            public void checkClientTrusted(X509Certificate[] chain,String type)throws java.security.cert.CertificateException{throw new java.security.cert.CertificateException("Not a client authority");}
            public void checkServerTrusted(X509Certificate[] chain,String type)throws java.security.cert.CertificateException{
                try{
                    if(chain==null||chain.length!=1||!Pairing.equal(endpoint.pin,Pairing.sha256(chain[0].getEncoded())))throw new java.security.cert.CertificateException("TV identity changed");
                    chain[0].checkValidity();chain[0].verify(chain[0].getPublicKey());
                }catch(Exception invalid){throw new java.security.cert.CertificateException("TV certificate does not match scanned identity",invalid);}
            }
        };
        tls.init(null,new javax.net.ssl.TrustManager[]{pinned},null);
        URL url=new URL(endpoint.url);
        try(java.net.Socket raw=new java.net.Socket(Proxy.NO_PROXY)){
            raw.connect(new java.net.InetSocketAddress(url.getHost(),url.getPort()),config.timeoutMillis);raw.setSoTimeout(config.timeoutMillis);
            try(javax.net.ssl.SSLSocket socket=(javax.net.ssl.SSLSocket)tls.getSocketFactory().createSocket(raw,url.getHost(),url.getPort(),true)){
                java.util.List<String> protocols=new java.util.ArrayList<>();
                for(String protocol:socket.getSupportedProtocols())if(protocol.equals("TLSv1.2")||protocol.equals("TLSv1.3"))protocols.add(protocol);
                socket.setEnabledProtocols(protocols.toArray(new String[0]));socket.setSoTimeout(config.timeoutMillis);socket.startHandshake();
                byte[] der=socket.getSession().getPeerCertificates()[0].getEncoded();
                if(!Pairing.equal(endpoint.pin,Pairing.sha256(der)))throw new java.security.cert.CertificateException("TV identity changed");
                return Base64.getEncoder().encodeToString(der);
            }
        }
    }
    public LanClient(Endpoint endpoint,LanConfig config,String encodedCertificate)throws Exception {
        this.endpoint=endpoint;this.config=config;SSLContext tls=SSLContext.getInstance("TLS");
        if(encodedCertificate.length()>4096)throw new IllegalArgumentException("TV certificate too large");
        byte[] der=Base64.getDecoder().decode(encodedCertificate);
        if(!Base64.getEncoder().encodeToString(der).equals(encodedCertificate) || !Pairing.equal(endpoint.pin,Pairing.sha256(der)))
            throw new java.security.cert.CertificateException("TV identity changed");
        try(ByteArrayInputStream in=new ByteArrayInputStream(der)) {
            certificate=(X509Certificate)CertificateFactory.getInstance("X.509").generateCertificate(in);
            if(in.available()!=0)throw new java.security.cert.CertificateException("Invalid certificate encoding");
        }
        if(!java.util.Arrays.equals(der,certificate.getEncoded()))throw new java.security.cert.CertificateException("Noncanonical TV certificate");
        certificate.checkValidity();certificate.verify(certificate.getPublicKey());
        KeyStore anchors=KeyStore.getInstance(KeyStore.getDefaultType());anchors.load(null);anchors.setCertificateEntry("tv",certificate);
        TrustManagerFactory trust=TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm());trust.init(anchors);
        tls.init(null,trust.getTrustManagers(),null);factory=tls.getSocketFactory();
    }
    public Result call(String method,String path,JSONObject body,String credential)throws Exception {
        boolean post = method.equals("POST");
        if (!(method.equals("GET") || post) || !path.matches("/v" + (post ? config.version : 1) + "/[a-z-]+")
                || post != (body != null)) throw new IllegalArgumentException("Invalid companion route");
        return request(method,path,body,null,credential,null,config.version);
    }
    public Result recording(boolean fajr,File file,String credential)throws Exception {
        return recording(fajr,file,credential,null);
    }
    public Result recording(boolean fajr,File file,String credential,java.util.function.IntConsumer progress)throws Exception {
        if(credential==null || file.length()<1 || file.length()>Http.MAX_RECORDING_BYTES)throw new IOException("Invalid recording");
        return request("POST",postRoute(fajr?"adhan-fajr":"adhan-default"),null,file,credential,progress,config.version);
    }
    private Result request(String method,String path,JSONObject body,File file,String credential,java.util.function.IntConsumer progress,int version)throws Exception {
        certificate.checkValidity();
        HttpsURLConnection connection=(HttpsURLConnection)new URL(endpoint.url+path).openConnection(Proxy.NO_PROXY);
        boolean inventory = method.equals("GET") && path.equals("/v1/remote");
        boolean allowTimeout = inventory;
        try {
            connection.setSSLSocketFactory(factory);
            connection.setHostnameVerifier((host,session)->{
                try{return Pairing.equal(endpoint.pin,Pairing.sha256(session.getPeerCertificates()[0].getEncoded()));}catch(Exception e){Log.w("MiqatLan","Could not verify the peer certificate",e);return false;}
            });
            connection.setInstanceFollowRedirects(false);connection.setUseCaches(false);
            connection.setConnectTimeout(config.timeoutMillis);
            connection.setReadTimeout(file==null?config.timeoutMillis:Http.RECORDING_TIMEOUT_MILLIS);
            connection.setRequestMethod(method);connection.setRequestProperty("Accept","application/json");
            connection.setRequestProperty("Connection","close");
            connection.setRequestProperty(CompanionProtocol.HEADER, Integer.toString(version == 0 ? config.version : version));
            if(credential!=null) {
                if(!credential.matches("[A-Za-z0-9_-]{43}\\.[A-Za-z0-9_-]{43}"))throw new IllegalArgumentException("Invalid credential");
                connection.setRequestProperty("Authorization","Bearer "+credential);
            }
            if(file!=null) {
                connection.setDoOutput(true);connection.setRequestProperty("Content-Type","application/octet-stream");
                long size=file.length();
                connection.setFixedLengthStreamingMode(size);
                try(InputStream input=new FileInputStream(file);java.io.OutputStream out=connection.getOutputStream()) {
                    byte[] buffer=new byte[65536];
                    long sent=0;
                    int lastPercent=-1;
                    for(int n;(n=input.read(buffer))!=-1;) {
                        if(Thread.currentThread().isInterrupted())throw new java.io.InterruptedIOException("Sync cancelled");
                        out.write(buffer,0,n);
                        sent+=n;
                        int percent=(int)(sent*100/size);
                        if(progress!=null && percent!=lastPercent) {
                            progress.accept(percent);
                            lastPercent=percent;
                        }
                    }
                }
            } else if(body!=null) {
                byte[] bytes=body.toString().getBytes(StandardCharsets.UTF_8);
                if(bytes.length>config.maxBodyBytes)throw new IOException("Request too large");
                connection.setDoOutput(true);connection.setRequestProperty("Content-Type","application/json");connection.setFixedLengthStreamingMode(bytes.length);
                try(java.io.OutputStream out=connection.getOutputStream()){out.write(bytes);}
            }
            int status=connection.getResponseCode();
            allowTimeout = false;
            long deadline = System.nanoTime() + java.util.concurrent.TimeUnit.MILLISECONDS.toNanos(config.timeoutMillis);
            long length = connection.getContentLengthLong();
            if (length > config.maxResponseBytes) throw new IOException("TV response too large");
            if (inventory) {
                String declared = singleHeader(connection, "Content-Length");
                if (declared != null && (length < 0 || !declared.matches("[0-9]+") || connection.getHeaderField("Transfer-Encoding") != null))
                    throw new IOException("Invalid inventory length");
            }
            if (inventory && status >= 500 && status < 600) {
                String header = singleHeader(connection, CompanionProtocol.HEADER);
                if (header != null && !Integer.toString(version).equals(header))
                    throw new IOException("Unexpected inventory protocol");
                try (InputStream input = connection.getErrorStream()) {
                    if (!Http.temporaryError(status, input, length, config.maxResponseBytes, deadline))
                        throw new IOException("Incomplete TV error response");
                }
                throw new InventoryUnavailable("TV inventory returned HTTP " + status, null);
            }
            if(status>=300 && status<400)throw new IOException("TV redirect refused");
            if(!"application/json".equalsIgnoreCase(connection.getContentType()))throw new IOException("Invalid TV response type");
            allowTimeout = inventory && status == 200 && Integer.toString(version).equals(singleHeader(connection, CompanionProtocol.HEADER));
            try(InputStream input=status>=400?connection.getErrorStream():connection.getInputStream()) {
                if(input==null)throw new IOException("Missing TV response");
                byte[] bytes = Http.readResponse(input, config.maxResponseBytes, deadline);
                allowTimeout = false;
                boolean complete = length == bytes.length;
                if (inventory && length >= 0 && !complete) throw new IOException("Incomplete TV inventory");
                JSONObject result = Json.read(StandardCharsets.UTF_8.newDecoder().decode(java.nio.ByteBuffer.wrap(bytes)).toString());
                boolean info = path.equals("/v1/info") && credential != null;
                boolean denied = info && (status == 401 || status == 403);
                boolean mismatch = status == 409 && result.length() == 1 && "protocol-mismatch".equals(result.opt("error"));
                if (status >= 200 && status < 300 || mismatch || denied || status == 404 && path.equals("/v1/remote")) {
                    if (!complete && path.equals(postRoute("pair-complete"))) throw new IOException("Incomplete TV acknowledgement");
                    String header = singleHeader(connection, CompanionProtocol.HEADER);
                    int peer = header == null ? 1 : CompanionProtocol.INSTANCE.advertisedVersion(header);
                    if (peer == 0 || mismatch && (!complete || header == null || peer == config.version)
                            || version != 0 && peer != version && peer == config.version)
                        throw new IOException("Invalid TV protocol response");
                    if (denied) {
                        if (!complete) throw new IOException("Incomplete TV refusal");
                        if (peer != config.version) throw new PairingRejected("TV refused grant on a different protocol");
                        return new Result(status,result);
                    }
                    if (info && !mismatch) {
                        Object profile = result.opt("profile"), name = result.opt("name");
                        if (!complete || status != 200 || !("android".equals(profile) || "lg".equals(profile))
                                || !(name instanceof String label) || label.trim().isEmpty() || label.getBytes(StandardCharsets.UTF_8).length > 256
                                || !(result.opt("protocol") instanceof java.math.BigDecimal number)
                                || java.math.BigDecimal.valueOf(peer).compareTo(number) != 0)
                            throw new IOException("Invalid paired TV identity");
                    } else if (header == null && (version != 1 || !complete)) {
                        throw new IOException("Missing TV protocol header");
                    }
                    if (mismatch || version != 0 && peer != version) throw new ProtocolMismatch(config.version, peer);
                }
                return new Result(status,result);
            }
        } catch (java.net.SocketTimeoutException timeout) {
            if (!allowTimeout) throw timeout;
            throw new InventoryUnavailable("TV inventory timed out", timeout);
        } finally{connection.disconnect();}
    }
    private static String singleHeader(HttpsURLConnection connection, String name) throws IOException {
        String header = null;
        for (var field : connection.getHeaderFields().entrySet()) {
            if (!name.equalsIgnoreCase(field.getKey())) continue;
            if (header != null || field.getValue().size() != 1) throw new IOException("Duplicate TV " + name + " header");
            header = field.getValue().get(0);
        }
        return header;
    }
}
