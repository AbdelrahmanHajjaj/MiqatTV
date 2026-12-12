package tv.miqat.companion;

import android.content.Context;
import android.content.ContextWrapper;
import android.content.SharedPreferences;
import org.json.JSONArray;
import org.json.JSONObject;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.KeyStore;
import javax.crypto.Cipher;
import javax.crypto.spec.GCMParameterSpec;
import java.io.File;
import java.io.FileOutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import tv.miqat.companion.lan.*;

/** Separate encrypted test store; never removes the phone app's real records/key. */
final class PhoneFixture implements AutoCloseable {
    final File directory,file;
    final Phones store;
    final Context isolated;
    PhoneFixture(Context context)throws Exception {
        directory=Files.createTempDirectory(context.getCacheDir().toPath(),"phone-vault-").toFile();file=new File(directory,"paired-tvs.bin");
        isolated = new ContextWrapper(context) {
            @Override public File getFilesDir() { return directory; }
            @Override public SharedPreferences getSharedPreferences(String name, int mode) {
                return super.getSharedPreferences(name.equals(Phones.PROTOCOL_PREFERENCES) ? directory.getName() : name, mode);
            }
        };
        store=new Phones(isolated);
    }
    void verify(TlsIdentity identity,String url,Pairing pairing)throws Exception {
        Phones.Phone phone=new Phones.Phone(url,identity.pin,identity.encodedCertificate(),pairing.token(),pairing.token(),"Fixture TV","android",true);
        store.put(phone);byte[] first=Files.readAllBytes(file.toPath());
        LanCheck.check(store.read().size()==1&&store.read().get(0).secret.equals(phone.secret));
        LanCheck.check(first[0]==1&&!new String(first,java.nio.charset.StandardCharsets.ISO_8859_1).contains(phone.secret));
        store.put(phone);byte[] second=Files.readAllBytes(file.toPath());LanCheck.check(!Arrays.equals(first,second));
        Path original = directory.toPath();
        Path unavailable = original.resolveSibling(directory.getName() + "-unavailable");
        Files.move(original, unavailable);
        try {
            LanCheck.rejects(store::read);
            LanCheck.rejects(() -> store.put(phone));
        } finally {
            Files.move(unavailable, original);
        }
        LanCheck.check(Arrays.equals(second, Files.readAllBytes(file.toPath())));
        LanCheck.check(file.setReadable(false,false));
        try{LanCheck.rejects(store::read);LanCheck.rejects(()->store.put(phone));}finally{LanCheck.check(file.setReadable(true,true));}
        LanCheck.check(Arrays.equals(second,Files.readAllBytes(file.toPath())));
        byte[] tampered=second.clone();tampered[tampered.length-1]^=1;write(tampered);
        LanCheck.rejects(store::read);LanCheck.rejects(()->store.put(phone));LanCheck.rejects(()->store.remove(phone));LanCheck.check(Arrays.equals(tampered,Files.readAllBytes(file.toPath())));
        write(second);LanCheck.check(store.read().get(0).id.equals(phone.id));
        store.update(phone,current->new Phones.Phone(current.url,current.pin,current.certificate,current.id,current.secret,"Renamed TV",current.profile,false));
        store.put(phone);LanCheck.check(!store.read().get(0).pending&&store.read().get(0).name.equals("Renamed TV"));
        LanCheck.rejects(()->store.update(phone,current->new Phones.Phone(current.url,current.pin,current.certificate,pairing.token(),current.secret,current.name,current.profile,false)));
        verifyRollback(pairing, store.read().get(0));
        Phones another=new Phones(isolated);java.util.concurrent.atomic.AtomicReference<Throwable> error=new java.util.concurrent.atomic.AtomicReference<>();
        java.util.concurrent.CountDownLatch start=new java.util.concurrent.CountDownLatch(1);
        Thread[] writers=new Thread[2];
        for(int i=0;i<writers.length;i++) {
            final int index=i;writers[i]=new Thread(()->{try{start.await();Phones writer=index==0?store:another;
                Phones.Phone extra=new Phones.Phone(url,Pairing.hash("fixture-"+index),phone.certificate,pairing.token(),pairing.token(),"Concurrent fixture "+index,"android",false);
                for(int j=0;j<4;j++)writer.put(extra);
            }catch(Throwable failure){error.set(failure);}});writers[i].start();
        }
        start.countDown();for(Thread writer:writers){writer.join(12000);LanCheck.check(!writer.isAlive());}
        if(error.get()!=null)throw new AssertionError(error.get());LanCheck.check(store.read().size()==3&&another.read().size()==3);
        TrustStore tvStore=new TrustStore(isolated);tvStore.write(java.util.Collections.singletonList(new Pairing.Client(phone.id,"Fixture",Pairing.hash(phone.secret))));
        File tvFile=new File(directory,"companion-phones.json");LanCheck.check(tvFile.setReadable(false,false));
        try{LanCheck.rejects(tvStore::read);LanCheck.rejects(()->new Pairing(tvStore,300000,16));}finally{LanCheck.check(tvFile.setReadable(true,true));}
        LanCheck.check(tvStore.read().get(0).id.equals(phone.id));
        LanCheck.rejects(()->store.remove(new Phones.Phone(url,phone.pin,phone.certificate,pairing.token(),phone.secret,"Stale grant","android",false)));
        LanCheck.check(store.read().size()==3);
        store.remove(phone);LanCheck.check(store.read().size()==2&&store.read().stream().noneMatch(record->record.pin.equals(phone.pin)));
        store.remove(phone);LanCheck.check(store.read().size()==2);
        if(!file.delete())throw new IllegalStateException("Fixture cleanup failed");
    }
    private void verifyRollback(Pairing pairing, Phones.Phone confirmed) throws Exception {
        int version = new LanConfig(isolated).version;
        Phones.Phone pending = new Phones.Phone(confirmed.url, Pairing.hash("rollback fixture"), confirmed.certificate,
                pairing.token(), pairing.token(), "Pending fixture", "", true, version);
        store.put(pending);
        JSONObject contents = vaultContents();
        Json.keys(contents, "phones");
        JSONArray entries = contents.getJSONArray("phones");
        LanCheck.check(entries.length() == 2);
        for (int i = 0; i < entries.length(); i++) {
            JSONObject entry = entries.getJSONObject(i);
            Json.keys(entry, "url", "pin", "certificate", "id", "secret", "name", "profile", "pending");
            Phones.Phone previous = Phones.Phone.read(entry);
            Phones.Phone expected = i == 0 ? confirmed : pending;
            LanCheck.check(previous.pin.equals(expected.pin) && previous.pending == expected.pending
                    && previous.credential().equals(expected.credential()) && previous.profile.equals(expected.profile));
        }
        Phones reopened = new Phones(isolated);
        LanCheck.check(reopened.read().get(1).pendingProtocol == version);
        SharedPreferences metadata = isolated.getSharedPreferences(Phones.PROTOCOL_PREFERENCES, Context.MODE_PRIVATE);
        LanCheck.check(metadata.getAll().size() == 1);
        String issued = metadata.getAll().keySet().iterator().next();
        LanCheck.check(metadata.edit().putInt(issued, version + 1).commit());
        LanCheck.check(reopened.read().get(1).pendingProtocol == tv.miqat.core.CompanionProtocol.NO_VERSION);
        LanCheck.check(metadata.edit().clear().commit());
        entries.getJSONObject(1).put("pendingProtocol", version);
        writeVaultContents(contents);
        LanCheck.check(reopened.read().get(1).pendingProtocol == version);
        LanCheck.check(!vaultContents().getJSONArray("phones").getJSONObject(1).has("pendingProtocol"));
        JSONObject replacement = pending.json().put("id", pairing.token()).put("secret", pairing.token());
        entries.put(1, replacement);
        writeVaultContents(contents);
        Phones.Phone differentGrant = reopened.read().get(1);
        LanCheck.check(differentGrant.pending && differentGrant.pendingProtocol == tv.miqat.core.CompanionProtocol.NO_VERSION);
        reopened.remove(differentGrant);
        LanCheck.check(reopened.read().size() == 1 && reopened.read().get(0).credential().equals(confirmed.credential())
                && metadata.getAll().isEmpty());
    }

    private Cipher vaultCipher(int mode, byte[] iv) throws Exception {
        KeyStore keys = KeyStore.getInstance("AndroidKeyStore");
        keys.load(null);
        Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
        if (mode == Cipher.DECRYPT_MODE) cipher.init(mode, keys.getKey("companion-phone-credentials", null),
                new GCMParameterSpec(128, iv));
        else cipher.init(mode, keys.getKey("companion-phone-credentials", null));
        cipher.updateAAD("Miqat paired TVs v1".getBytes(StandardCharsets.UTF_8));
        return cipher;
    }

    private JSONObject vaultContents() throws Exception {
        byte[] data = Files.readAllBytes(file.toPath());
        LanCheck.check(data[0] == 1);
        Cipher cipher = vaultCipher(Cipher.DECRYPT_MODE, Arrays.copyOfRange(data, 1, 13));
        return Json.read(new String(cipher.doFinal(data, 13, data.length - 13), StandardCharsets.UTF_8));
    }

    private void writeVaultContents(JSONObject contents) throws Exception {
        Cipher cipher = vaultCipher(Cipher.ENCRYPT_MODE, null);
        byte[] encrypted = cipher.doFinal(contents.toString().getBytes(StandardCharsets.UTF_8));
        write(ByteBuffer.allocate(13 + encrypted.length).put((byte) 1).put(cipher.getIV()).put(encrypted).array());
    }

    private void write(byte[] bytes)throws Exception{try(FileOutputStream out=new FileOutputStream(file)){out.write(bytes);out.getFD().sync();}}
    @Override public void close() {
        if (!isolated.deleteSharedPreferences(directory.getName()))
            throw new IllegalStateException("Fixture protocol metadata cleanup failed");
        for (File child : directory.listFiles())
            if (!child.delete()) throw new IllegalStateException("Fixture cleanup failed");
        if (!directory.delete()) throw new IllegalStateException("Fixture directory cleanup failed");
    }
}
