package tv.miqat.companion;

import android.content.Context;
import android.security.keystore.KeyGenParameterSpec;
import android.security.keystore.KeyProperties;
import android.util.AtomicFile;
import android.util.Log;
import org.json.JSONArray;
import org.json.JSONObject;
import tv.miqat.companion.lan.Json;
import tv.miqat.companion.lan.LanClient;
import tv.miqat.companion.lan.Pairing;
import java.io.File;
import java.io.FileNotFoundException;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.security.KeyStore;
import java.util.*;
import javax.crypto.Cipher;
import javax.crypto.KeyGenerator;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;

/** Phone credentials are encrypted together; cached settings never enter this store. */
final class Phones {
    static final class Phone {
        final String url,pin,certificate,id,secret,name,profile;
        final boolean pending;
        final int pendingProtocol;
        Phone(String url,String pin,String certificate,String id,String secret,String name,String profile,boolean pending) {
            this(url, pin, certificate, id, secret, name, profile, pending, 0);
        }
        Phone(String url,String pin,String certificate,String id,String secret,String name,String profile,boolean pending,int pendingProtocol) {
            if (pendingProtocol < 0 || pendingProtocol > 2 || !pending && pendingProtocol != 0)
                throw new IllegalArgumentException("Invalid pending protocol");
            this.pendingProtocol = pendingProtocol;
            if(!pin.matches("[0-9a-f]{64}") || !Pairing.tokenShape(id) || !Pairing.tokenShape(secret) || name.trim().isEmpty() || name.length()>64 ||
                !Arrays.asList("","android","lg").contains(profile) || certificate.length()>4096 || url.length()>80)throw new IllegalArgumentException("Invalid paired TV");
            this.url=url;this.pin=pin;this.certificate=certificate;this.id=id;this.secret=secret;this.name=name;this.profile=profile;this.pending=pending;
        }
        String credential(){return id+"."+secret;}
        boolean samePairing(Phone other) {
            return other != null && pin.equals(other.pin) && Pairing.equal(credential(), other.credential())
                    && url.equals(other.url) && profile.equals(other.profile)
                    && pending == other.pending && pendingProtocol == other.pendingProtocol;
        }
        Phone withPendingProtocol(int version) {
            return new Phone(url, pin, certificate, id, secret, name, profile, pending, version);
        }
        JSONObject json()throws Exception{return new JSONObject().put("url",url).put("pin",pin).put("certificate",certificate).put("id",id).put("secret",secret).put("name",name).put("profile",profile).put("pending",pending);}
        static Phone read(JSONObject value)throws Exception {
            Json.keys(value,"url","pin","certificate","id","secret","name","profile","pending");
            if(!(value.get("pending") instanceof Boolean))throw new IllegalArgumentException("Invalid grant state");
            return new Phone(Json.string(value,"url"),Json.string(value,"pin"),Json.string(value,"certificate"),Json.string(value,"id"),Json.string(value,"secret"),Json.string(value,"name"),Json.string(value,"profile"),value.getBoolean("pending"));
        }
    }
    private static final String ALIAS="companion-phone-credentials";
    // Activities overlap during recreation; AtomicFile supplies no lock.
    private static final Object LOCK=new Object();
    private static final byte[] AAD="Miqat paired TVs v1".getBytes(StandardCharsets.UTF_8);
    private final AtomicFile file;
    private final File protocols;
    Phones(Context context) throws IOException {
        File directory = context.getFilesDir();
        if (directory == null) throw new IOException("Paired TV storage unavailable");
        file = new AtomicFile(new File(directory, "paired-tvs.bin"));
        protocols = new File(directory, "paired-tv-pending");
    }
    private SecretKey key(boolean create)throws Exception {
        KeyStore store=KeyStore.getInstance("AndroidKeyStore");store.load(null);
        if(!store.containsAlias(ALIAS)) {
            if(!create)throw new java.security.KeyStoreException("Paired TV key unavailable");
            KeyGenerator generator=KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES,"AndroidKeyStore");
            generator.init(new KeyGenParameterSpec.Builder(ALIAS,KeyProperties.PURPOSE_ENCRYPT|KeyProperties.PURPOSE_DECRYPT).setKeySize(256)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).setRandomizedEncryptionRequired(true).build());
            generator.generateKey();
        }
        return (SecretKey)store.getKey(ALIAS,null);
    }
    List<Phone> read()throws Exception {synchronized(LOCK){return load();}}
    private byte[] aad(AtomicFile source) {
        return source == file ? AAD : source.getBaseFile().getName().getBytes(StandardCharsets.UTF_8);
    }
    private JSONObject decrypt(AtomicFile file)throws Exception {
        byte[] data;
        try {
            data = file.readFully();
        } catch (FileNotFoundException unavailable) {
            Path path = file.getBaseFile().toPath();
            if (!Files.notExists(path, LinkOption.NOFOLLOW_LINKS)
                    || file == this.file && !Files.isDirectory(path.getParent())) throw unavailable;
            return null;
        }
        if(data.length<30 || data.length>262144 || data[0]!=1)throw new java.io.StreamCorruptedException("Invalid paired TV store");
        Cipher cipher=Cipher.getInstance("AES/GCM/NoPadding");cipher.init(Cipher.DECRYPT_MODE,key(false),new GCMParameterSpec(128,Arrays.copyOfRange(data,1,13)));cipher.updateAAD(aad(file));
        return Json.read(new String(cipher.doFinal(data,13,data.length-13),StandardCharsets.UTF_8));
    }
    private List<Phone> load()throws Exception {
        JSONObject plain = decrypt(file);
        if (plain == null) return new ArrayList<>();
        Json.keys(plain,"phones");
        JSONArray entries=plain.getJSONArray("phones");if(entries.length()>64)throw new IllegalStateException("Paired TV store too large");
        List<Phone> phones=new ArrayList<>();Set<String> pins=new HashSet<>();
        for(int i=0;i<entries.length();i++){Phone phone=Phone.read(entries.getJSONObject(i));if(!pins.add(phone.pin))throw new IllegalStateException("Duplicate paired TV");phones.add(phone);}
        return phones;
    }
    private AtomicFile stage(Phone original, boolean replacement) {
        String identity = original.pin + "." + original.credential();
        if (replacement) identity += "." + original.url + "." + original.profile + "." + original.pending;
        return new AtomicFile(new File(protocols, Pairing.hash(identity)));
    }
    boolean hasStage(Phone original) {
        Path path = stage(original, true).getBaseFile().toPath();
        return !Files.notExists(path, LinkOption.NOFOLLOW_LINKS)
                || !Files.notExists(path.resolveSibling(path.getFileName() + ".bak"), LinkOption.NOFOLLOW_LINKS);
    }
    Phone recovery(Phone original, boolean replacement) throws Exception { synchronized (LOCK) {
        if (!replacement && !original.pending) return original;
        AtomicFile metadata = stage(original, replacement);
        JSONObject saved;
        try {
            saved = decrypt(metadata);
        } catch (java.io.StreamCorruptedException | javax.crypto.AEADBadTagException damaged) {
            if (!replacement) throw damaged;
            Log.w("MiqatPairing", "Damaged replacement for saved TV", damaged);
            metadata.delete();
            return null;
        }
        if (saved == null) return replacement ? null : original;
        int version = saved.getInt("version");
        if (!replacement) return original.withPendingProtocol(version);
        return new Phone(Json.string(saved, "url"), original.pin, original.certificate, Json.string(saved, "id"),
                Json.string(saved, "secret"), original.name, original.profile, true, version);
    }}
    Phone rejectedGrant(Phone rejected, boolean revoked) throws Exception { synchronized (LOCK) {
        for (Phone current : load()) if (current.pin.equals(rejected.pin)) {
            Phone staged = recovery(current, true);
            if (rejected.samePairing(staged)) {
                if (!revoked) return staged;
                stage(current, true).delete();
                return current;
            }
            if (revoked && staged == null && rejected.samePairing(recovery(current, false))) { remove(current); return null; }
        }
        throw new LanClient.PairingRejected("TV pairing or platform changed");
    }}
    Phone putPending(Phone expected, Phone granted) throws Exception { synchronized (LOCK) {
        if (!granted.pending || granted.pendingProtocol == 0) throw new IllegalArgumentException("Missing pending protocol");
        Phone current = load().stream().filter(phone -> phone.pin.equals(granted.pin)).findFirst().orElse(null);
        Phone previous = current == null ? null : recovery(current, true);
        if (previous == null) previous = current;
        if (previous == null ? expected != null : !previous.samePairing(expected))
            throw new IllegalStateException("Saved TV pairing changed");
        boolean replacing = current != null;
        Phone visible = replacing ? current : granted.withPendingProtocol(0);
        if (replacing || granted.pendingProtocol == 2) {
            Files.createDirectories(protocols.toPath());
            JSONObject entry = replacing ? granted.json() : new JSONObject();
            encrypt(stage(visible, replacing), entry.put("version", granted.pendingProtocol));
        }
        if (!replacing) put(visible);
        return recovery(visible, replacing);
    }}
    void put(Phone phone)throws Exception {synchronized(LOCK){
        List<Phone> phones=load();int index=-1;
        for(int i=0;i<phones.size();i++)if(phones.get(i).pin.equals(phone.pin))index=i;
        if(index>=0&&phone.pending&&!phones.get(index).pending&&Pairing.equal(phones.get(index).credential(),phone.credential()))return;
        if(index<0){if(phones.size()>=64)throw new IllegalStateException("Paired TV limit reached");phones.add(phone);}else phones.set(index,phone);
        write(phones);
    }}
    void remove(Phone expected)throws Exception {synchronized(LOCK){
        List<Phone> phones=load();
        for(int i=0;i<phones.size();i++)if(phones.get(i).pin.equals(expected.pin)) {
            Phone current=phones.get(i);
            if(!Pairing.equal(current.id,expected.id)||!Pairing.equal(current.secret,expected.secret))throw new IllegalStateException("TV grant changed");
            phones.remove(i);write(phones);return;
        }
    }}
    Phone update(Phone expected,java.util.function.UnaryOperator<Phone> change)throws Exception {synchronized(LOCK){
        List<Phone> phones=load();
        for(int i=0;i<phones.size();i++)if(phones.get(i).pin.equals(expected.pin)) {
            Phone current=phones.get(i);
            if (!Pairing.equal(current.credential(), expected.credential())) {
                current = recovery(current, true);
                if (!expected.samePairing(current)) throw new IllegalStateException("TV grant changed");
            } else if (current.pending && expected.pendingProtocol != 0) current = recovery(current, false);
            Phone next=change.apply(current);
            if(!next.pin.equals(current.pin)||!next.id.equals(current.id)||!Pairing.equal(next.secret,current.secret))throw new IllegalArgumentException("Metadata cannot replace credentials");
            if (next != current && next.pending && current != phones.get(i))
                throw new IllegalStateException("TV replacement needs confirmation");
            if(next!=current){phones.set(i,next);write(phones);}return next;
        }
        throw new IllegalStateException("TV grant unavailable");
    }}
    private void write(List<Phone> phones)throws Exception {
        JSONArray entries=new JSONArray();for(Phone item:phones)entries.put(item.json());
        encrypt(file, Json.object("phones",entries));
        cleanMarkers(phones);
    }
    private void encrypt(AtomicFile file, JSONObject contents)throws Exception {
        byte[] plain=contents.toString().getBytes(StandardCharsets.UTF_8);
        Cipher cipher=Cipher.getInstance("AES/GCM/NoPadding");cipher.init(Cipher.ENCRYPT_MODE,key(true));cipher.updateAAD(aad(file));
        byte[] encrypted=cipher.doFinal(plain),iv=cipher.getIV();
        if(iv.length!=12 || encrypted.length+13>262144)throw new IllegalStateException("Invalid encrypted TV store size");
        byte[] data = ByteBuffer.allocate(13 + encrypted.length).put((byte) 1).put(iv).put(encrypted).array();
        FileOutputStream out = file.startWrite();
        try {
            out.write(data);
            out.getFD().sync();
        } catch (Exception error) {
            file.failWrite(out);
            throw error;
        }
        file.finishWrite(out);
        if (!Arrays.equals(data, file.readFully())) throw new IOException("Paired TV save could not be confirmed");
    }
    private void cleanMarkers(List<Phone> phones) {
        File[] markers = protocols.listFiles();
        if (markers == null || markers.length == 0) return;
        Set<String> retained = new HashSet<>();
        for (Phone phone : phones) {
            retained.add(stage(phone, true).getBaseFile().getName());
            if (phone.pending) retained.add(stage(phone, false).getBaseFile().getName());
        }
        for (File marker : markers)
            if (!retained.contains(marker.getName().replaceFirst("\\.(bak|new)$", "")) && !marker.delete())
                Log.w("MiqatPairing", "Could not remove obsolete pairing metadata");
    }
}
