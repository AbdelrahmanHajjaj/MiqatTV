package tv.miqat.companion.lan;

import org.json.JSONArray;
import org.json.JSONObject;
import android.util.Log;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InterruptedIOException;
import java.io.File;
import java.io.FileInputStream;
import java.math.BigDecimal;
import java.net.Proxy;
import java.net.URL;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.cert.X509Certificate;
import java.security.cert.CertificateFactory;
import java.security.KeyStore;
import java.io.ByteArrayInputStream;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import javax.net.ssl.HttpsURLConnection;
import javax.net.ssl.SSLContext;
import javax.net.ssl.SSLSocketFactory;
import javax.net.ssl.TrustManagerFactory;
import tv.miqat.core.CompanionProtocol;
import tv.miqat.core.CompanionProtocolMatch;

/** The TV's scanned certificate is the trust anchor for this client only. */
public final class LanClient {
    public static final class PairingRejected extends IOException {
        private static final long serialVersionUID = 1L;

        public PairingRejected(String message) { super(message); }
    }

    public static final class ProtocolMismatch extends IOException {
        private static final long serialVersionUID=1L;
        public final int localVersion,peerVersion;
        public ProtocolMismatch(int localVersion,int peerVersion){
            super("TV companion protocol differs");
            this.localVersion=localVersion;this.peerVersion=peerVersion;
        }
    }

    public static final class Result {
        public final int status;public final JSONObject body;
        Result(int status,JSONObject body){this.status=status;this.body=body;}
    }
    private enum Reply { CURRENT, PAIRED_IDENTITY, LEGACY_REMOTE }

    public static final class ReadUnavailable extends IOException {
        private static final long serialVersionUID = 1L;

        private ReadUnavailable(String message, Throwable cause) { super(message, cause); }
    }

    public final class Remote {
        private final String credential;
        private final int version;

        private Remote(String credential, int version) {
            this.credential = credential;
            this.version = version;
        }

        public boolean current() { return version == config.version; }

        public boolean canUseAdvertisement(Remote previous, String command) {
            return previous != null && previous.owner() == LanClient.this
                    && Pairing.equal(credential, previous.credential)
                    && CompanionProtocol.INSTANCE.canUseAdvertisedStop(command, config.version, version, previous.version);
        }

        private LanClient owner() { return LanClient.this; }

        public Result read() throws Exception {
            return request("GET", "/v1/remote", null, null, credential, null, responseMode());
        }

        public Result command(JSONObject command) throws Exception {
            return request("POST", "/v" + version + "/command", command, null, credential, null, responseMode());
        }

        private Reply responseMode() {
            return version == config.version ? Reply.CURRENT : Reply.LEGACY_REMOTE;
        }
    }

    public Result authenticatedIdentity(String credential) throws Exception {
        if (credential == null) throw new PairingRejected("Missing paired TV credential");
        Result info = request("GET", "/v1/info", null, null, credential, null, Reply.PAIRED_IDENTITY);
        if (info.status != 200 && info.status != 403) throw new IOException("Paired TV identity was not confirmed");
        return info;
    }

    public Result pairedIdentity(String credential, String profile) throws Exception {
        Result info = authenticatedIdentity(credential);
        if (info.status == 200 && !profile.equals(info.body.opt("profile"))) throw new PairingRejected("TV platform changed");
        return info;
    }

    public int pairedVersion(String credential, String profile) throws Exception {
        Result info = pairedIdentity(credential, profile);
        if (info.status != 200) throw new PairingRejected("Paired TV credential was not accepted");
        return info.body.getInt("protocol");
    }

    public Remote pairedRemote(String credential, String profile) throws Exception {
        int peer = pairedVersion(credential, profile);
        int version = CompanionProtocol.INSTANCE.remoteVersion(config.version, peer);
        if (version == CompanionProtocol.NO_VERSION) throw new ProtocolMismatch(config.version, peer);
        return new Remote(credential, version);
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
    public LanClient(Endpoint endpoint,LanConfig config,String encodedCertificate)throws IOException,java.security.GeneralSecurityException {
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
        boolean post=method.equals("POST");
        int routeVersion=post?config.version:CompanionProtocol.LEGACY_VERSION;
        if(!(method.equals("GET")||post)||!path.matches("/v"+routeVersion+"/[a-z-]+")||post!=(body!=null))
            throw new IllegalArgumentException("Invalid companion route");
        return request(method,path,body,null,credential,null,Reply.CURRENT);
    }
    public int protocolVersion(){return config.version;}
    public Result recording(boolean fajr,File file,String credential)throws Exception {
        return recording(fajr,file,credential,null);
    }
    public Result recording(boolean fajr,File file,String credential,java.util.function.IntConsumer progress)throws Exception {
        if(credential==null || file.length()<1 || file.length()>Http.MAX_RECORDING_BYTES)throw new IOException("Invalid recording");
        return request("POST","/v"+config.version+(fajr?"/adhan-fajr":"/adhan-default"),null,file,credential,progress,Reply.CURRENT);
    }
    private Result request(String method,String path,JSONObject body,File file,String credential,java.util.function.IntConsumer progress,Reply reply)throws Exception {
        certificate.checkValidity();
        HttpsURLConnection connection=(HttpsURLConnection)new URL(endpoint.url+path).openConnection(Proxy.NO_PROXY);
        boolean inventory = method.equals("GET") && path.equals("/v1/remote");
        boolean identity = reply == Reply.PAIRED_IDENTITY;
        boolean recoverableRead = inventory || identity;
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
            int wireVersion = reply == Reply.LEGACY_REMOTE ? CompanionProtocol.LEGACY_VERSION : config.version;
            connection.setRequestProperty(CompanionProtocol.HEADER,Integer.toString(wireVersion));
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
            if (recoverableRead && status >= 500 && status < 600)
                throw new ReadUnavailable("TV read returned HTTP " + status, null);
            recoverableRead = status == 200 && (identity || inventory
                    && Integer.toString(wireVersion).equals(connection.getHeaderField(CompanionProtocol.HEADER)));
            if(status>=300 && status<400)throw new IOException("TV redirect refused");
            if(!"application/json".equalsIgnoreCase(connection.getContentType()))throw new IOException("Invalid TV response type");
            long length=connection.getContentLengthLong();
            if(length>config.maxResponseBytes)throw new IOException("TV response too large");
            try(InputStream input=status>=400?connection.getErrorStream():connection.getInputStream()) {
                if(input==null)throw new IOException("Missing TV response");
                ByteArrayOutputStream bytes=new ByteArrayOutputStream();byte[] buffer=new byte[8192];int count;
                long deadline=System.nanoTime()+java.util.concurrent.TimeUnit.MILLISECONDS.toNanos(config.timeoutMillis);
                while((count=input.read(buffer))!=-1) {
                    if(System.nanoTime()>=deadline || bytes.size()+count>config.maxResponseBytes)throw new IOException("TV response limit exceeded");bytes.write(buffer,0,count);
                }
                JSONObject result=Json.read(StandardCharsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(bytes.toByteArray())).toString());
                if(!requiresLegacyIdentity(connection,method,path,credential,status,length==bytes.size(),result,reply))
                    return new Result(status,result);
            }
        } catch (java.net.SocketTimeoutException | java.net.SocketException | java.io.EOFException
                | java.net.UnknownHostException unavailable) {
            if (!recoverableRead) throw unavailable;
            throw new ReadUnavailable("TV connection failed during read", unavailable);
        } finally{connection.disconnect();}
        if(Thread.currentThread().isInterrupted())throw new InterruptedIOException("TV discovery cancelled");
        call("GET","/v1/info",null,credential);
        throw new IOException("Invalid TV protocol response");
    }

    private boolean requiresLegacyIdentity(HttpsURLConnection connection,String method,String path,String credential,
            int status,boolean complete,JSONObject result,Reply reply)throws IOException {
        boolean success=status>=200&&status<300;
        boolean refusal=status==CompanionProtocol.MISMATCH_STATUS&&result.length()==1
            &&CompanionProtocol.MISMATCH_ERROR.equals(result.opt("error"));
        if(!success&&!refusal)return false;
        String declared=null;
        for(Map.Entry<String,List<String>> entry:connection.getHeaderFields().entrySet()){
            if(!CompanionProtocol.HEADER.equalsIgnoreCase(entry.getKey()))continue;
            if(declared!=null||entry.getValue().size()!=1)throw new IOException("Invalid TV protocol header");
            declared=entry.getValue().get(0);
        }
        boolean legacyRead=declared==null&&status==200&&complete&&credential!=null&&method.equals("GET");
        boolean legacy=legacyRead&&path.equals("/v1/info")&&identity(result,CompanionProtocol.LEGACY_VERSION);
        if (success && reply == Reply.LEGACY_REMOTE) {
            if (status != 200 || !complete || declared != null && !declared.equals(Integer.toString(CompanionProtocol.LEGACY_VERSION)))
                throw new IOException("Invalid paired remote response");
            if (method.equals("GET") && !legacyRemote(result)) throw new IOException("Invalid paired remote controls");
            return false;
        }
        CompanionProtocolMatch match=CompanionProtocol.INSTANCE.response(config.version,declared,
            legacy?CompanionProtocol.LEGACY_VERSION:CompanionProtocol.NO_VERSION);
        if (success && reply == Reply.PAIRED_IDENTITY) {
            int peer = match.getAdvertised();
            if (status != 200 || !complete || peer == CompanionProtocol.NO_VERSION || !identity(result,peer))
                throw new IOException("Invalid paired TV identity");
            return false;
        }
        if(match.getMismatch())throw new ProtocolMismatch(config.version,match.getAdvertised());
        if(legacyRead&&(path.equals("/v1/settings")&&legacySettings(result)
                ||path.equals("/v1/remote")&&legacyRemote(result)))return true;
        if(refusal||!match.getAccepted())throw new IOException("Invalid TV protocol response");
        return false;
    }

    private static boolean identity(JSONObject result,int version){
        Object protocol=result.opt("protocol");
        return knownProfile(result)&&protocol instanceof BigDecimal
            &&BigDecimal.valueOf(version).compareTo((BigDecimal)protocol)==0
            &&result.opt("name") instanceof String name&&!name.trim().isEmpty()
            &&name.getBytes(StandardCharsets.UTF_8).length<=256;
    }

    private static boolean legacySettings(JSONObject result){
        JSONArray controls=result.optJSONArray("controls");
        JSONObject values=result.optJSONObject("values");
        if(!knownProfile(result)||!(result.opt("systemLanguage") instanceof String)
                ||!itemsOfType(controls,JSONObject.class)||values==null)return false;
        for(java.util.Iterator<String> keys=values.keys();keys.hasNext();)
            if(!(values.opt(keys.next()) instanceof String))return false;
        return true;
    }

    private static boolean legacyRemote(JSONObject result){
        return itemsOfType(result.optJSONArray("commands"),String.class)
            &&itemsOfType(result.optJSONArray("inputs"),JSONObject.class);
    }

    private static boolean itemsOfType(JSONArray items,Class<?> type){
        if(items==null)return false;
        for(int i=0;i<items.length();i++)if(!type.isInstance(items.opt(i)))return false;
        return true;
    }

    private static boolean knownProfile(JSONObject result){
        Object profile=result.opt("profile");
        return "android".equals(profile)||"lg".equals(profile);
    }

}
