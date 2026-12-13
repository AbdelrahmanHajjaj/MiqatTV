package tv.miqat.companion;

import android.content.Context;
import android.content.SharedPreferences;
import android.security.keystore.KeyGenParameterSpec;
import android.security.keystore.KeyProperties;
import android.util.AtomicFile;
import android.util.Log;
import org.json.JSONArray;
import org.json.JSONObject;
import tv.miqat.companion.lan.Json;
import tv.miqat.companion.lan.Pairing;
import tv.miqat.core.CompanionProtocol;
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
            this(url, pin, certificate, id, secret, name, profile, pending, CompanionProtocol.NO_VERSION);
        }
        Phone(String url,String pin,String certificate,String id,String secret,String name,String profile,boolean pending,int pendingProtocol) {
            if (pendingProtocol < CompanionProtocol.NO_VERSION || !pending && pendingProtocol != CompanionProtocol.NO_VERSION) throw new IllegalArgumentException("Invalid pending protocol");
            this.pendingProtocol = pendingProtocol;
            if(!pin.matches("[0-9a-f]{64}") || !Pairing.tokenShape(id) || !Pairing.tokenShape(secret) || name.trim().isEmpty() || name.length()>64 ||
                !Arrays.asList("","android","lg").contains(profile) || certificate.length()>4096 || url.length()>80)throw new IllegalArgumentException("Invalid paired TV");
            this.url=url;this.pin=pin;this.certificate=certificate;this.id=id;this.secret=secret;this.name=name;this.profile=profile;this.pending=pending;
        }
        String credential(){return id+"."+secret;}
        String grantKey() { return Pairing.hash(url + "/" + pin + "/" + credential()); }
        String protocolKey(int version) { return Pairing.hash(pin + "." + credential() + "." + version); }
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
    static final String PROTOCOL_PREFERENCES = "paired-tv-pending-protocols";
    private static final String ALIAS="companion-phone-credentials";
    // Activities overlap during recreation; AtomicFile supplies no lock.
    private static final Object LOCK=new Object();
    // SharedPreferences can update its process-wide map even when commit reports a disk failure.
    private static final Map<SharedPreferences, Set<String>> UNFLUSHED_PROTOCOLS = new WeakHashMap<>();
    private static final byte[] AAD="Miqat paired TVs v1".getBytes(StandardCharsets.UTF_8);
    private final AtomicFile file;
    private final SharedPreferences protocols;
    Phones(Context context) throws IOException {
        File directory = context.getFilesDir();
        if (directory == null) throw new IOException("Paired TV storage unavailable");
        file = new AtomicFile(new File(directory, "paired-tvs.bin"));
        protocols = context.getSharedPreferences(PROTOCOL_PREFERENCES, Context.MODE_PRIVATE);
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
    private List<Phone> load()throws Exception {
        byte[] data;
        try {
            data = file.readFully();
        } catch (FileNotFoundException unavailable) {
            Path path = file.getBaseFile().toPath();
            if (!Files.isDirectory(path.getParent())
                    || !Files.notExists(path, LinkOption.NOFOLLOW_LINKS)) throw unavailable;
            return new ArrayList<>();
        }
        if(data.length<30 || data.length>262144 || data[0]!=1)throw new IllegalStateException("Invalid paired TV store");
        Cipher cipher=Cipher.getInstance("AES/GCM/NoPadding");cipher.init(Cipher.DECRYPT_MODE,key(false),new GCMParameterSpec(128,Arrays.copyOfRange(data,1,13)));cipher.updateAAD(AAD);
        JSONObject plain=Json.read(new String(cipher.doFinal(data,13,data.length-13),StandardCharsets.UTF_8));Json.keys(plain,"phones");
        JSONArray entries=plain.getJSONArray("phones");if(entries.length()>64)throw new IllegalStateException("Paired TV store too large");
        List<Phone> phones=new ArrayList<>();Set<String> pins=new HashSet<>();
        Map<String, ?> savedProtocols = protocols.getAll();
        Set<String> uncertain = UNFLUSHED_PROTOCOLS.getOrDefault(protocols, Collections.emptySet());
        Set<String> obsolete = new HashSet<>(savedProtocols.keySet());
        Set<Integer> versions = new HashSet<>();
        for (Object value : savedProtocols.values())
            if (value instanceof Integer version && version > CompanionProtocol.NO_VERSION) versions.add(version);
        boolean migrate = false;
        for (int i = 0; i < entries.length(); i++) {
            JSONObject entry = entries.getJSONObject(i);
            Object embedded = entry.remove("pendingProtocol");
            Phone phone = Phone.read(entry);
            if (!pins.add(phone.pin)) throw new IllegalStateException("Duplicate paired TV");
            if (embedded != null) {
                if (!(embedded instanceof Number number) || number.doubleValue() != number.intValue()
                        || number.intValue() <= CompanionProtocol.NO_VERSION)
                    throw new IllegalArgumentException("Invalid pending protocol");
                phone = phone.withPendingProtocol(number.intValue());
                migrate = true;
            } else if (phone.pending) {
                for (int version : versions) {
                    String key = phone.protocolKey(version);
                    if (!uncertain.contains(key) && Integer.valueOf(version).equals(savedProtocols.get(key))) {
                        obsolete.remove(key);
                        if (phone.pendingProtocol == CompanionProtocol.NO_VERSION) phone = phone.withPendingProtocol(version);
                    }
                }
            }
            phones.add(phone);
        }
        if (migrate) write(phones);
        else removeObsoleteProtocols(obsolete);
        return phones;
    }
    void put(Phone phone)throws Exception {synchronized(LOCK){
        List<Phone> phones=load();int index=-1;
        for(int i=0;i<phones.size();i++)if(phones.get(i).pin.equals(phone.pin))index=i;
        if(index>=0&&phone.pending&&!phones.get(index).pending&&phones.get(index).id.equals(phone.id))return;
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
            Phone current=phones.get(i);if(!Pairing.equal(current.id,expected.id)||!Pairing.equal(current.secret,expected.secret))throw new IllegalStateException("TV grant changed");
            Phone next=change.apply(current);
            if(!next.pin.equals(current.pin)||!next.id.equals(current.id)||!Pairing.equal(next.secret,current.secret))throw new IllegalArgumentException("Metadata cannot replace credentials");
            if(next!=current){phones.set(i,next);write(phones);}return next;
        }
        throw new IllegalStateException("TV grant unavailable");
    }}
    private void write(List<Phone> phones)throws Exception {
        JSONArray entries=new JSONArray();for(Phone item:phones)entries.put(item.json());
        byte[] plain=Json.object("phones",entries).toString().getBytes(StandardCharsets.UTF_8);
        Cipher cipher=Cipher.getInstance("AES/GCM/NoPadding");cipher.init(Cipher.ENCRYPT_MODE,key(true));cipher.updateAAD(AAD);
        byte[] encrypted=cipher.doFinal(plain),iv=cipher.getIV();
        if(iv.length!=12 || encrypted.length+13>262144)throw new IllegalStateException("Invalid encrypted TV store size");
        byte[] data = ByteBuffer.allocate(13 + encrypted.length).put((byte) 1).put(iv).put(encrypted).array();
        Map<String, ?> saved = protocols.getAll();
        Set<String> obsolete = new HashSet<>(saved.keySet());
        Set<String> uncertain = UNFLUSHED_PROTOCOLS.getOrDefault(protocols, Collections.emptySet());
        Map<String, Integer> additions = new HashMap<>();
        for (Phone phone : phones) {
            if (phone.pendingProtocol == CompanionProtocol.NO_VERSION) continue;
            String key = phone.protocolKey(phone.pendingProtocol);
            obsolete.remove(key);
            if (uncertain.contains(key) || !Integer.valueOf(phone.pendingProtocol).equals(saved.get(key)))
                additions.put(key, phone.pendingProtocol);
        }
        // SharedPreferences and AtomicFile do not share a transaction.
        if (!additions.isEmpty()) {
            SharedPreferences.Editor editor = protocols.edit();
            for (String key : uncertain) if (obsolete.contains(key)) editor.remove(key);
            additions.forEach(editor::putInt);
            UNFLUSHED_PROTOCOLS.computeIfAbsent(protocols, ignored -> new HashSet<>()).addAll(additions.keySet());
            if (!editor.commit()) throw new IOException("Cannot save pending pairing protocol");
            UNFLUSHED_PROTOCOLS.remove(protocols);
        }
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
        removeObsoleteProtocols(obsolete);
    }

    private void removeObsoleteProtocols(Set<String> obsolete) {
        if (obsolete.isEmpty() && !UNFLUSHED_PROTOCOLS.containsKey(protocols)) return;
        UNFLUSHED_PROTOCOLS.computeIfAbsent(protocols, ignored -> new HashSet<>());
        try {
            SharedPreferences.Editor removals = protocols.edit();
            for (String key : obsolete) removals.remove(key);
            if (removals.commit()) UNFLUSHED_PROTOCOLS.remove(protocols);
            else Log.w("MiqatPairing", "Obsolete pairing metadata could not be removed");
        } catch (IllegalStateException | SecurityException failure) {
            Log.w("MiqatPairing", "Could not remove obsolete pairing metadata", failure);
        }
    }
}
