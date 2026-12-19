package tv.miqat.companion;

import android.util.Log;
import com.jcraft.jsch.*;
import org.json.*;
import tv.miqat.core.WebOsRelease;
import tv.miqat.companion.core.LgInstallSlot;
import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.*;
import java.util.concurrent.TimeUnit;
import java.util.function.LongSupplier;

/** Foreground Developer Mode transport. No root, arbitrary commands or saved SSH private keys. */
final class LgInstall implements AutoCloseable {
    private static final String TAG = "MiqatLgInstall";
    private static final long COMMAND_TIMEOUT_NANOS = TimeUnit.MINUTES.toNanos(3);
    private final LongSupplier nanoTime;

    LgInstall() { this(System::nanoTime); }

    LgInstall(LongSupplier nanoTime) { this.nanoTime = nanoTime; }

    enum Stage {
        SEND("lg_sending"), CHECK_TRANSFER("lg_checking_transfer"),
        INSTALL("lg_installing"), CHECK_VERSION("lg_verifying_install");

        final String label;
        Stage(String label) { this.label = label; }
    }

    interface UpdateCheck { String verify() throws Exception; }
    interface Progress { void on(Stage stage, int percent); }
    private final JSch ssh=new JSch();
    private volatile Session session;
    private volatile boolean closed;
    static final int PORT=9922;
    static final class Trust extends IOException {
        final String key;
        private static final long serialVersionUID=1L;
        Trust(String key){super("Confirm the TV SSH identity");this.key=key;}
    }
    static boolean rejectedCredentials(Exception failure) {
        if (failure instanceof JSchHostKeyException) return true;
        return failure instanceof JSchException && !connectionLost(failure);
    }
    static boolean connectionLost(Exception failure) {
        for (Throwable cause = failure; cause != null; cause = cause.getCause()) {
            if (cause instanceof SocketException || cause instanceof SocketTimeoutException
                    || cause instanceof EOFException || cause instanceof UnknownHostException) return true;
        }
        return false;
    }
    static String host(String value)throws IOException {
        if(value==null||!value.matches("(?:0|[1-9][0-9]{0,2})(?:\\.(?:0|[1-9][0-9]{0,2})){3}"))throw new IOException("Use the TV's private IPv4 address");
        for(String part:value.split("\\."))if(Integer.parseInt(part)>255)throw new IOException("Invalid address");
        if(!InetAddress.getByName(value).isSiteLocalAddress())throw new IOException("Home-network address required");return value;
    }
    static String fingerprint(String key)throws Exception {
        return "SHA256:"+Base64.getEncoder().withoutPadding().encodeToString(MessageDigest.getInstance("SHA-256").digest(Base64.getDecoder().decode(key)));
    }
    void connect(String address,String expectedKey,byte[] passphrase)throws Exception {
        byte[] key = new byte[0];
        try {
            if (!expectedKey.isEmpty()) key = downloadKey(address);
            connect(address, expectedKey, passphrase, key);
        } finally {
            Arrays.fill(key, (byte) 0);
            Arrays.fill(passphrase, (byte) 0);
        }
    }
    void connect(String address,String expectedKey,byte[] passphrase,byte[] privateKey)throws Exception {
        host(address);final byte[][] observed={null};
        byte[] expected=expectedKey.isEmpty()?null:Base64.getDecoder().decode(expectedKey);
        ssh.setHostKeyRepository(new HostKeyRepository(){
            public int check(String name,byte[] key){observed[0]=key.clone();return expected==null?NOT_INCLUDED:MessageDigest.isEqual(expected,key)?OK:CHANGED;}
            public void add(HostKey key,UserInfo user){}
            public void remove(String host,String type){}
            public void remove(String host,String type,byte[] key){}
            public String getKnownHostsRepositoryID(){return "Miqat LG setup";}
            public HostKey[] getHostKey(){return new HostKey[0];}
            public HostKey[] getHostKey(String host,String type){return new HostKey[0];}
        });
        if(expected!=null) {
            byte[] workingKey = privateKey.clone();
            try { ssh.addIdentity("LG Developer Mode",workingKey,null,passphrase); }
            finally { Arrays.fill(workingKey, (byte) 0); }
        }
        Session next=ssh.getSession("prisoner",address,PORT);session=next;
        next.setConfig("StrictHostKeyChecking","yes");
        next.setConfig("PreferredAuthentications","publickey");
        // Old LG Developer Mode SSH needs these algorithms; ordinary companion TLS is unchanged.
        next.setConfig("server_host_key",JSch.getConfig("server_host_key")+",ssh-rsa");
        next.setConfig("PubkeyAcceptedAlgorithms",JSch.getConfig("PubkeyAcceptedAlgorithms")+",ssh-rsa");
        next.setConfig("kex",JSch.getConfig("kex")+",diffie-hellman-group14-sha1,diffie-hellman-group1-sha1");
        next.setTimeout(30000);
        try{if(closed)throw new IOException("Setup closed");next.connect(15000);}
        catch(Exception failure) {
            next.disconnect();
            if(expected==null&&observed[0]!=null)throw new Trust(Base64.getEncoder().encodeToString(observed[0]));
            throw failure;
        } finally {Arrays.fill(passphrase,(byte)0);}
    }
    static byte[] downloadKey(String host)throws Exception {
        host(host);
        HttpURLConnection c=(HttpURLConnection)new URL("http://"+host+":9991/webos_rsa").openConnection();
        c.setInstanceFollowRedirects(false);c.setConnectTimeout(10000);c.setReadTimeout(10000);
        try {
            if(c.getResponseCode()!=200)throw new IOException("Enable Key Server in LG Developer Mode");
            ByteArrayOutputStream out=new ByteArrayOutputStream();
            try(InputStream in=c.getInputStream()){byte[] b=new byte[2048];int n;while((n=in.read(b))!=-1){if(out.size()+n>16384)throw new IOException("Invalid LG key");out.write(b,0,n);}}
            byte[] key=out.toByteArray();String text=new String(key,StandardCharsets.US_ASCII);
            if(!text.startsWith("-----BEGIN ")||!text.contains("PRIVATE KEY-----"))throw new IOException("Invalid LG key server response");return key;
        } finally {c.disconnect();}
    }
    static final class VersionReadFailed extends IOException {
        private static final long serialVersionUID = 1L;
        VersionReadFailed(Exception cause) { super("Could not verify the LG TV or its installed version", cause); }
    }

    static class OperationUnconfirmed extends IOException {
        private static final long serialVersionUID = 1L;
        OperationUnconfirmed(String message) { super(message); }
        OperationUnconfirmed(String message, Exception cause) { super(message, cause); }
    }

    static final class InstallBusy extends OperationUnconfirmed {
        private static final long serialVersionUID = 1L;
        InstallBusy() { super("An LG installation is still pending"); }
    }

    private static final class ReservationExpired extends OperationUnconfirmed {
        private static final long serialVersionUID = 1L;
        ReservationExpired() { super("LG reservation expired before installation"); }
    }

    String installedVersion() throws IOException, JSchException, JSONException, InterruptedException {
        JSONObject result;
        try {
            result = luna("com.webos.applicationManager/dev/listApps", new JSONObject().put("subscribe", false), "");
        } catch (OperationUnconfirmed | SocketTimeoutException error) {
            throw new VersionReadFailed(error);
        }
        JSONArray apps=result.optJSONArray("apps");if(apps==null)throw new IOException("LG did not return its app list");
        String installed = "";
        for (int i = 0; i < apps.length(); i++) {
            JSONObject app = apps.getJSONObject(i);
            if (LgPackage.ID.equals(app.optString("id"))) {
                String version = app.getString("version");
                if (!WebOsRelease.INSTANCE.validVersion(version)) throw new IOException("Invalid installed LG version");
                if (!installed.isEmpty()) throw new IOException("Duplicate LG application");
                installed = version;
            }
        }
        return installed;
    }
    void launch()throws Exception {luna("com.webos.applicationManager/launch",new JSONObject().put("id",LgPackage.ID),"");}
    private String requireEligible(LgPackage pkg, boolean updateOnly) throws IOException, JSchException, JSONException, InterruptedException {
        String installed = installedVersion();
        if (!WebOsRelease.INSTANCE.canInstallPackage(installed, pkg.version, updateOnly))
            throw new IOException("Selected IPK is ineligible for the installed LG version");
        return installed;
    }
    void install(LgPackage pkg, UpdateCheck paired, Progress progress)throws Exception {
        boolean updateOnly = paired != null;
        LgPackage checked=LgPackage.read(pkg.file);
        if(!checked.version.equals(pkg.version))throw new IOException("Selected IPK changed");
        requireEligible(pkg, updateOnly);
        LgInstallSlot slot = new LgInstallSlot(UUID.randomUUID().toString());
        String remote = slot.getPackagePath();
        boolean cleanup = false;
        boolean release = false;
        try {
            if (!command(slot.getPrepare(), null, false).equals("ready")) throw new InstallBusy();
            long size = pkg.file.length();
            progress.on(Stage.SEND, 0);
            try (InputStream file = new FileInputStream(pkg.file) {
                private long read;
                private int percent;

                @Override public int read(byte[] bytes, int offset, int length) throws IOException {
                    int count = super.read(bytes, offset, length);
                    if (count > 0) {
                        read += count;
                        int next = (int) Math.min(99, 100 * read / size);
                        if (next != percent) progress.on(Stage.SEND, next);
                        percent = next;
                    }
                    return count;
                }
            }) {
                command("cat > "+remote,file,false);
            }
            cleanup = updateOnly;
            progress.on(Stage.SEND, 100);
            progress.on(Stage.CHECK_TRANSFER, -1);
            String md5=command("md5sum "+remote,null,false).trim().split("\\s+",2)[0];
            MessageDigest digest=MessageDigest.getInstance("MD5");
            try(InputStream in=new FileInputStream(pkg.file)){byte[] b=new byte[65536];int n;while((n=in.read(b))!=-1)digest.update(b,0,n);}
            StringBuilder hash=new StringBuilder();for(byte b:digest.digest())hash.append(String.format(Locale.ROOT,"%02x",b&255));
            if(!hash.toString().equals(md5))throw new IOException("LG package transfer did not match");
            if (paired != null) paired.verify();
            cleanup = true;
            release = true;
            if (!command(slot.getReserve(), null, false).equals("ready")) throw new InstallBusy();
            String installed = requireEligible(pkg, updateOnly);
            if (paired != null && !Integer.valueOf(0).equals(WebOsRelease.INSTANCE.compareVersions(installed, paired.verify())))
                throw new IOException("Paired LG version changed before installation");
            progress.on(Stage.INSTALL, -1);
            cleanup = false;
            release = false;
            try {
                luna("com.webos.appInstallService/dev/install",
                        new JSONObject().put("id", LgPackage.ID).put("ipkUrl", remote).put("subscribe", true), slot.getBegin());
                release = true;
            } catch (ReservationExpired expired) {
                cleanup = true;
                release = true;
                throw expired;
            } catch (InstallRefused refused) {
                release = true;
                throw refused;
            }
            progress.on(Stage.CHECK_VERSION, -1);
            if(!pkg.version.equals(installedVersion()))throw new IOException("LG has not confirmed the selected version; check status before retrying");
            cleanup = true;
        } finally {
            if (cleanup || release) {
                try {
                    String unlock = release ? slot.getRelease() : "";
                    String remove = cleanup ? "rm -f " + remote : "";
                    command(unlock + (release && cleanup ? "; " : "") + remove, null, false);
                } catch (InterruptedException interrupted) {
                    Thread.currentThread().interrupt();
                    Log.w(TAG, "Temporary LG package cleanup interrupted", interrupted);
                } catch (IOException | JSchException | JSONException failure) {
                    Log.w(TAG, "Temporary LG package cleanup failed", failure);
                }
            }
        }
    }
    private static final class InstallRefused extends IOException {
        private static final long serialVersionUID = 1L;
        InstallRefused(String message) { super(message); }
    }

    private JSONObject luna(String endpoint,JSONObject params,String prefix)throws IOException,JSchException,JSONException,InterruptedException {
        boolean installation = !prefix.isEmpty();
        String raw=command(prefix + "/usr/bin/luna-send-pub "+(installation?"-i ":"-n 1 ")+"luna://"+endpoint+" '"+params.toString().replace("'","'\\''")+"'",null,installation);
        List<JSONObject> frames=frames(raw);if(frames.isEmpty() || !installation && frames.size() != 1)throw new IOException("Invalid LG response");
        JSONObject result=frames.get(frames.size()-1);if(!Boolean.TRUE.equals(result.opt("returnValue")))throw new IOException("LG refused the operation");return result;
    }
    private String command(String command,InputStream input,boolean installation)throws IOException,JSchException,JSONException,InterruptedException {
        Session s=session;
        if (closed || s == null || !s.isConnected()) throw new OperationUnconfirmed("Reconnect to LG Developer Mode");
        ChannelExec channel = null;
        try {
            channel = (ChannelExec)s.openChannel("exec");
            channel.setCommand(command);channel.setInputStream(input);
            InputStream in=channel.getInputStream();InputStream errors=channel.getErrStream();
            channel.connect(15000);ByteArrayOutputStream out=new ByteArrayOutputStream(),err=new ByteArrayOutputStream();
            long started = nanoTime.getAsLong();
            byte[] b=new byte[4096];
            while(true) {
                for(InputStream stream:new InputStream[]{in,errors})while(stream.available()>0){int n=stream.read(b);if(n<0)break;ByteArrayOutputStream dest=stream==in?out:err;if(dest.size()+n>1048576)throw new IOException("LG response too large");dest.write(b,0,n);}
                String raw=new String(out.toByteArray(),StandardCharsets.UTF_8);
                boolean acknowledged = false;
                if(installation)for(JSONObject frame:frames(raw, true)) {
                    if (!Boolean.TRUE.equals(frame.opt("returnValue"))) throw new InstallRefused("LG refused package installation");
                    String state=frame.optJSONObject("details")==null?"":frame.getJSONObject("details").optString("state");
                    if (state.equalsIgnoreCase("STARTING")) acknowledged = true;
                    if(state.toUpperCase(Locale.ROOT).contains("FAILED"))throw new InstallRefused("LG package installation failed");
                    if(state.equalsIgnoreCase("installed")||state.toUpperCase(Locale.ROOT).startsWith("SUCCESS"))return raw;
                }
                if (Thread.currentThread().isInterrupted()) throw new InterruptedException("LG operation cancelled");
                if (closed || !s.isConnected()) throw new OperationUnconfirmed("LG connection lost before confirmation");
                if (channel.isClosed() && in.available() == 0) {
                    int exit = channel.getExitStatus();
                    if (exit < 0) throw new OperationUnconfirmed("LG channel closed before confirmation");
                    if (installation && exit == LgInstallSlot.expiredExit && raw.isEmpty()) throw new ReservationExpired();
                    if (exit != 0) throw new IOException("LG command failed");
                    if (installation) {
                        frames(raw);
                        if (acknowledged) throw new OperationUnconfirmed("LG installation ended before confirmation");
                        throw new IOException("LG installation ended without a valid result");
                    }
                    return raw;
                }
                if (nanoTime.getAsLong() - started >= COMMAND_TIMEOUT_NANOS)
                    throw new OperationUnconfirmed("LG command timed out before the reply completed");
                Thread.sleep(20);
            }
        } catch (JSchException failure) {
            // JSch gives a silent open and SSH_MSG_CHANNEL_OPEN_FAILURE the same exception, but only a refusal sets the exit status.
            if (channel != null && channel.getExitStatus() != -1) throw failure;
            if (closed || !s.isConnected() || connectionLost(failure)
                    || "channel is not opened.".equals(failure.getMessage()) || "channel request: timeout".equals(failure.getMessage()))
                throw new OperationUnconfirmed("LG channel was not confirmed", failure);
            throw failure;
        } finally {
            if (channel != null) channel.disconnect();
        }
    }
    static List<JSONObject> frames(String value)throws IOException,JSONException {
        return frames(value, false);
    }

    private static List<JSONObject> frames(String value, boolean streaming) throws IOException, JSONException {
        List<JSONObject> out=new ArrayList<>();int start=-1,depth=0;boolean quoted=false,escape=false;
        for(int i=0;i<value.length();i++) {
            char c=value.charAt(i);
            if(start<0){if(Character.isWhitespace(c))continue;if(c!='{')throw new IOException("Invalid LG response");start=i;depth=1;continue;}
            if(quoted){if(escape)escape=false;else if(c=='\\')escape=true;else if(c=='\"')quoted=false;}
            else if(c=='\"')quoted=true;else if(c=='{'||c=='[')depth++;else if((c=='}'||c==']')&&--depth==0){out.add(new JSONObject(value.substring(start,i+1)));start=-1;}
            if(depth>32)throw new IOException("LG response nesting too deep");
        }
        if (!streaming && start >= 0) throw new IOException("Incomplete LG response");
        return out;
    }
    @Override public void close(){closed=true;Session s=session;if(s!=null)s.disconnect();try{ssh.removeAllIdentity();}catch(JSchException ignored){Log.w(TAG,"Releasing SSH identities failed",ignored); }}
}
