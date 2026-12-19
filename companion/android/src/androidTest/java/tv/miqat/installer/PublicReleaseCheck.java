package tv.miqat.installer;

import android.content.Context;
import android.content.res.AssetFileDescriptor;
import android.os.CancellationSignal;
import android.os.Handler;
import android.os.Looper;
import android.os.ParcelFileDescriptor;
import java.io.*;
import java.nio.file.*;
import java.security.*;
import java.util.*;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import org.json.*;

/** Deterministic native parser and interrupted-download checks; no network or TV. */
public final class PublicReleaseCheck {
    private static void check(boolean value,String message){if(!value)throw new AssertionError(message);}
    interface Bad {void run()throws Exception;}
    private static void rejects(Bad bad)throws Exception{try{bad.run();}catch(IOException expected){return;}throw new AssertionError("Invalid release/download accepted");}
    private static JSONObject asset(String name,String digest)throws Exception{return new JSONObject().put("name",name).put("size",2048).put("state","uploaded").put("digest",digest).put("browser_download_url","https://github.com/AbdelrahmanHajjaj/MiqatTV/releases/download/v1.0.0-staging.1/"+name);}
    private static JSONObject release(JSONArray assets)throws Exception{return new JSONObject().put("draft",false).put("prerelease",true).put("published_at","2026-11-19T10:00:00Z").put("tag_name","v1.0.0-staging.1").put("assets",assets);}
    public static void run(Context context)throws Exception {
        String hash="a".repeat(64);JSONObject apk=asset("miqat.apk","sha256:"+hash);JSONObject r=release(new JSONArray().put(apk));
        check(PublicRelease.parse(new JSONArray().put(r).toString(),false,"staging").staging,"Staging release not labelled");
        rejects(()->PublicRelease.parse(new JSONArray().put(r).toString(),false));
        JSONObject productionApk=asset("miqat.apk","sha256:"+hash).put("browser_download_url",
                "https://github.com/AbdelrahmanHajjaj/MiqatTV/releases/download/v0.9.0/miqat.apk");
        JSONObject production=release(new JSONArray().put(productionApk)).put("prerelease",false)
                .put("tag_name","v0.9.0").put("published_at","2026-11-18T10:00:00Z");
        rejects(() -> PublicRelease.parse(new JSONArray().put(production).toString(), false));
        production.put("body", "[Verified Staging candidate](https://github.com/AbdelrahmanHajjaj/MiqatTV/releases/tag/v0.9.0-staging.7).");
        JSONObject oldPreview=release(new JSONArray().put(apk)).put("tag_name","v1.0.0-preview.1")
                .put("published_at","2026-11-20T10:00:00Z");
        String mixed=new JSONArray().put(production).put(r).put(oldPreview).toString();
        check(!PublicRelease.parse(mixed,false).staging,"Production must be the default");
        check(PublicRelease.parse(mixed,false,"staging").tag.equals("v1.0.0-staging.1"),"Staging must ignore old previews");
        PublicRelease.Asset staged = PublicRelease.parse(mixed, false, "staging");
        staged.verifyAndroidPackage(new PairedAndroidUpdate.Version("1.0.0", 100000001));
        rejects(() -> staged.verifyAndroidPackage(new PairedAndroidUpdate.Version("1.0.0", 100000002)));
        PublicRelease.Asset published = PublicRelease.parse(mixed, false);
        published.verifyAndroidPackage(new PairedAndroidUpdate.Version("0.9.0", 9000007));
        rejects(() -> published.verifyAndroidPackage(new PairedAndroidUpdate.Version("0.9.0", 9000006)));
        rejects(() -> published.verifyAndroidPackage(new PairedAndroidUpdate.Version("0.8.0", 9000007)));
        rejects(() -> PairedAndroidUpdate.archiveVersion(context, new File(context.getApplicationInfo().sourceDir)));
        rejects(()->PublicRelease.parse(mixed,false,"other"));
        rejects(()->PublicRelease.parse("[]",false));rejects(()->PublicRelease.parse("broken",false));
        r.put("draft",true);rejects(()->PublicRelease.parse(new JSONArray().put(r).toString(),false,"staging"));r.put("draft",false);
        apk.put("browser_download_url","https://github.com/another/project/releases/download/v1.0.0-staging.1/miqat.apk");rejects(()->PublicRelease.parse(new JSONArray().put(r).toString(),false,"staging"));
        apk.put("browser_download_url","http://github.com/AbdelrahmanHajjaj/MiqatTV/releases/download/v1.0.0-staging.1/miqat.apk");rejects(()->PublicRelease.parse(new JSONArray().put(r).toString(),false,"staging"));
        r.put("assets",new JSONArray().put(asset("miqat.apk","")));rejects(()->PublicRelease.parse(new JSONArray().put(r).toString(),false,"staging"));
        r.put("assets",new JSONArray().put(asset("miqat.apk","")).put(asset("SHA256SUMS","")));
        check(PublicRelease.parse(new JSONArray().put(r).toString(),false,"staging").digest.isEmpty(),"Checksums fallback unavailable");
        r.put("assets",new JSONArray().put(asset("tv.miqat.webos_0.2.28_all.ipk","sha256:"+hash)));
        check(PublicRelease.parse(new JSONArray().put(r).toString(),true,"staging").name.endsWith(".ipk"),"Versioned LG asset unavailable");
        r.getJSONArray("assets").put(asset("tv.miqat.webos_0.2.29_all.ipk","sha256:"+hash));rejects(()->PublicRelease.parse(new JSONArray().put(r).toString(),true,"staging"));
        check(PublicRelease.checksum(hash+"  ./miqat.apk\n","miqat.apk").equals(hash),"sha256sum path prefix");
        rejects(()->PublicRelease.checksum(hash+"  miqat.apk\n"+hash+" *miqat.apk","miqat.apk"));
        rejects(()->PublicRelease.checksum(hash+"  other.apk","miqat.apk"));
        File directory=Files.createTempDirectory(context.getCacheDir().toPath(),"release-check-").toFile();
        byte[] bytes=new byte[2048];new Random(7).nextBytes(bytes);StringBuilder digest=new StringBuilder();for(byte b:MessageDigest.getInstance("SHA-256").digest(bytes))digest.append(String.format(Locale.US,"%02x",b&255));
        File target=new File(directory,"miqat.apk");byte[] previous={1,2,3};Files.write(target.toPath(),previous);
        try {
            documentExport(target.toPath(), directory.toPath());
            stalledPipe(directory.toPath());
            rejects(()->PackageImport.copy(new ByteArrayInputStream(bytes),target,4096,file->{throw new IOException("Invalid package");}));
            check(Arrays.equals(previous,Files.readAllBytes(target.toPath())),"Invalid local package replaced the previous selection");
            rejects(()->PackageImport.copy(new ByteArrayInputStream(bytes),target,1024,file->{}));
            check(Arrays.equals(previous,Files.readAllBytes(target.toPath())),"Oversized local package replaced the previous selection");
            InputStream interrupted=new InputStream(){@Override public int read()throws IOException{throw new InterruptedIOException("Lost provider");}};
            rejects(()->PackageImport.copy(interrupted,target,4096,file->{}));
            check(Arrays.equals(previous,Files.readAllBytes(target.toPath())),"Interrupted local provider destroyed the selection");
            check(directory.list().length==1,"Local selection leaked a partial package");
            // Exercise Android's real APK parser before the atomic import publishes its temp file.
            File archive=new File(directory,"archive.apk");
            PackageImport.copy(new FileInputStream(context.getApplicationInfo().sourceDir),archive,100L*1024*1024,file->{
                android.content.pm.PackageInfo info=context.getPackageManager().getPackageArchiveInfo(file.getPath(),0);
                if(info==null||!context.getPackageName().equals(info.packageName))throw new IOException("Android rejected the staged APK");
            });
            check(archive.isFile()&&archive.length()>1024,"Native APK import was not committed");Files.delete(archive.toPath());
            try{Thread.currentThread().interrupt();rejects(()->PublicRelease.save(new ByteArrayInputStream(bytes),directory,"miqat.apk",bytes.length,digest.toString(),(done,total)->{}));}finally{Thread.interrupted();}
            check(Arrays.equals(previous,Files.readAllBytes(target.toPath())),"Cancelled download destroyed the previous package");
            rejects(()->PublicRelease.save(new ByteArrayInputStream(bytes),directory,"miqat.apk",bytes.length,hash,(done,total)->{}));
            check(Arrays.equals(previous,Files.readAllBytes(target.toPath())),"Bad digest destroyed previous file");
            rejects(()->PublicRelease.save(new ByteArrayInputStream(Arrays.copyOf(bytes,1000)),directory,"miqat.apk",bytes.length,digest.toString(),(done,total)->{}));
            check(Arrays.equals(previous,Files.readAllBytes(target.toPath())),"Truncation destroyed previous file");
            rejects(()->PublicRelease.save(new ByteArrayInputStream(bytes),directory,"../escape",bytes.length,digest.toString(),(done,total)->{}));
            List<Long> progress = new ArrayList<>();
            InputStream chunks = new ByteArrayInputStream(bytes) {
                @Override public synchronized int read(byte[] buffer, int offset, int length) {
                    return super.read(buffer, offset, Math.min(length, 512));
                }
            };
            PublicRelease.save(chunks,directory,"miqat.apk",bytes.length,digest.toString(),(done,total)->{
                check(total == bytes.length, "Progress must use the release size");
                progress.add(done);
            });
            check(progress.equals(Arrays.asList(512L, 1024L, 1536L, 2048L)), "Download progress must track bytes copied");
            check(Arrays.equals(bytes,Files.readAllBytes(target.toPath())),"Verified bytes did not replace file");
            check(directory.list().length==1,"Partial download leaked");
        }finally{for(File file:Objects.requireNonNull(directory.listFiles()))Files.delete(file.toPath());Files.delete(directory.toPath());}
    }

    private static void documentExport(Path source, Path directory) throws Exception {
        Path destination = directory.resolve("provider-document.apk");
        byte[] previous = {4, 5, 6, 7};
        Files.write(destination, previous);
        try {
            CancellationSignal duringOpen = new CancellationSignal();
            List<String> opens = new ArrayList<>();
            rejects(() -> ManualUpdatePackage.writeDocument(source, duringOpen, (mode, signal) -> {
                opens.add(mode);
                signal.cancel();
                return openDocument(destination, mode);
            }));
            check(opens.equals(Collections.singletonList("rw")) && Arrays.equals(previous, Files.readAllBytes(destination)),
                    "Leaving while the provider opened an existing file changed it or retried the open");
            opens.clear();
            CancellationSignal refused = new CancellationSignal();
            rejects(() -> ManualUpdatePackage.writeDocument(source, refused, (mode, signal) -> {
                opens.add(mode);
                signal.cancel();
                throw new FileNotFoundException("Provider does not support read/write access");
            }));
            check(opens.equals(Collections.singletonList("rw")), "A cancelled open retried with a truncating mode");
            CompletableFuture<IOException> provider = new CompletableFuture<>();
            ParcelFileDescriptor readOnly = ParcelFileDescriptor.open(destination.toFile(), ParcelFileDescriptor.MODE_READ_ONLY,
                    new Handler(Looper.getMainLooper()), provider::complete);
            rejects(() -> ManualUpdatePackage.writeDocument(source, new CancellationSignal(), (mode, signal) ->
                    new AssetFileDescriptor(readOnly, 0, AssetFileDescriptor.UNKNOWN_LENGTH)));
            IOException failure = provider.get(5, TimeUnit.SECONDS);
            check(failure != null && failure.getMessage().contains("Incomplete Miqat APK"),
                    "The provider received a successful close after a failed APK export");
            check(Arrays.equals(previous, Files.readAllBytes(destination)), "Failed export removed or changed a provider document");
            ManualUpdatePackage.writeDocument(source, new CancellationSignal(), (mode, signal) -> openDocument(destination, mode));
            byte[] expected = Files.readAllBytes(source);
            check(expected.length < previous.length && Arrays.equals(expected, Files.readAllBytes(destination)),
                    "A shorter saved APK retained bytes from the previous document");
            Files.write(destination, previous);
            CancellationSignal writeOnlyOpen = new CancellationSignal();
            rejects(() -> ManualUpdatePackage.writeDocument(source, writeOnlyOpen, (mode, signal) -> {
                if ("rw".equals(mode)) throw new UnsupportedOperationException("Write-only provider");
                signal.cancel();
                return openDocument(destination, mode);
            }));
            check(Arrays.equals(previous, Files.readAllBytes(destination)),
                    "Cancelling a write-only provider open damaged the previous document");
            rejects(() -> ManualUpdatePackage.writeDocument(source, new CancellationSignal(), (mode, signal) -> {
                if ("rw".equals(mode)) throw new UnsupportedOperationException("Write-only provider");
                return openDocument(destination, mode);
            }));
            check(Arrays.equals(previous, Files.readAllBytes(destination)),
                    "A write-only destination must not overwrite or append to an existing document");
            CancellationSignal afterWrite = new CancellationSignal();
            try (InputStream interrupted = new FilterInputStream(new ByteArrayInputStream(expected)) {
                private boolean started;
                @Override public int read(byte[] bytes) throws IOException {
                    if (started) {
                        check(Files.readAllBytes(destination)[0] == expected[0], "Save did not start before cancellation");
                        afterWrite.cancel();
                        Thread.currentThread().interrupt();
                    }
                    started = true;
                    return super.read(bytes, 0, 1);
                }
            }) {
                rejects(() -> ManualUpdatePackage.writeDocument(directory, interrupted, afterWrite,
                        (mode, signal) -> openDocument(destination, mode)));
            } finally {
                Thread.interrupted();
            }
            check(afterWrite.isCanceled() && Arrays.equals(previous, Files.readAllBytes(destination)),
                    "Cancellation after writing APK bytes did not restore the original document");
            Files.delete(destination);
            opens.clear();
            ManualUpdatePackage.writeDocument(source, new CancellationSignal(), (mode, signal) -> {
                opens.add(mode);
                if ("rw".equals(mode)) throw new UnsupportedOperationException("Write-only provider");
                return openDocument(destination, mode);
            });
            check(opens.equals(Arrays.asList("rw", "wa")) && Arrays.equals(expected, Files.readAllBytes(destination)),
                    "Could not save the complete APK to a write-only provider");
            ParcelFileDescriptor[] ordinary = ParcelFileDescriptor.createPipe();
            try (InputStream reader = new ParcelFileDescriptor.AutoCloseInputStream(ordinary[0]);
                    AssetFileDescriptor stream = new AssetFileDescriptor(ordinary[1], 0, AssetFileDescriptor.UNKNOWN_LENGTH)) {
                rejects(() -> ManualUpdatePackage.writeDocument(source, new CancellationSignal(), (mode, signal) -> stream));
                check(reader.read() == -1, "APK bytes reached a pipe that cannot report an interrupted save");
            }
            ParcelFileDescriptor[] pipe = ParcelFileDescriptor.createReliablePipe();
            try (DataInputStream reader = new DataInputStream(new ParcelFileDescriptor.AutoCloseInputStream(pipe[0]));
                    AssetFileDescriptor stream = new AssetFileDescriptor(pipe[1], 0, AssetFileDescriptor.UNKNOWN_LENGTH)) {
                ManualUpdatePackage.writeDocument(source, new CancellationSignal(), (mode, signal) -> {
                    if ("rw".equals(mode)) throw new UnsupportedOperationException("Pipe provider");
                    return stream;
                });
                byte[] actual = new byte[expected.length];
                reader.readFully(actual);
                check(reader.read() == -1 && Arrays.equals(expected, actual), "Could not stream the APK to a provider pipe");
            }
        } finally {
            Files.delete(destination);
        }
    }

    private static void stalledPipe(Path directory) throws Exception {
        Path staged = directory.resolve("staged.apk"), second = directory.resolve("second.apk");
        byte[] bytes = new byte[2 * 1024 * 1024];
        new Random(41).nextBytes(bytes);
        Files.write(staged, bytes);
        ManualUpdatePackage selection = new ManualUpdatePackage(staged, PublicRelease.fileDigest(staged),
                new PairedAndroidUpdate.Version("0.8.0", 8_000_001));
        CancellationSignal cancellation = new CancellationSignal();
        ParcelFileDescriptor[] pipe = ParcelFileDescriptor.createReliablePipe();
        var workers = java.util.concurrent.Executors.newFixedThreadPool(2);
        try (ParcelFileDescriptor reader = pipe[0]; ParcelFileDescriptor writer = pipe[1]) {
            var first = workers.submit(() -> {
                selection.export(cancellation, (mode, signal) ->
                        new AssetFileDescriptor(writer, 0, AssetFileDescriptor.UNKNOWN_LENGTH));
                return true;
            });
            var waiting = new android.system.StructPollfd();
            waiting.fd = reader.getFileDescriptor();
            waiting.events = (short) android.system.OsConstants.POLLIN;
            check(android.system.Os.poll(new android.system.StructPollfd[]{waiting}, 5000) == 1
                            && (waiting.revents & android.system.OsConstants.POLLIN) != 0,
                    "Writer never sent bytes to the stalled pipe");
            waiting.fd = writer.getFileDescriptor();
            waiting.events = (short) android.system.OsConstants.POLLOUT;
            long deadline = android.os.SystemClock.elapsedRealtime() + 5000;
            while (android.system.Os.poll(new android.system.StructPollfd[]{waiting}, 0) > 0) {
                check(android.os.SystemClock.elapsedRealtime() < deadline, "Provider pipe never filled");
                Thread.yield();
            }
            check(!first.isDone(), "Stalled provider did not apply backpressure");
            cancellation.cancel();
            workers.submit(() -> {
                selection.export(new CancellationSignal(), (mode, signal) -> openDocument(second, mode));
                selection.discard();
                return true;
            }).get(5, TimeUnit.SECONDS);
            try {
                first.get(5, TimeUnit.SECONDS);
                throw new AssertionError("Partial export reported success");
            } catch (java.util.concurrent.ExecutionException failed) {
                check(failed.getCause() instanceof InterruptedIOException, "Cancellation did not terminate the writer");
            }
            rejects(reader::checkError);
            check(!Files.exists(staged) && Arrays.equals(bytes, Files.readAllBytes(second)),
                    "A stalled destination blocked the next Save or cleanup");
        } finally {
            workers.shutdownNow();
            Files.deleteIfExists(staged);
            Files.deleteIfExists(second);
        }
    }

    private static AssetFileDescriptor openDocument(Path path, String mode) throws FileNotFoundException {
        ParcelFileDescriptor descriptor = ParcelFileDescriptor.open(path.toFile(), ParcelFileDescriptor.parseMode(mode));
        return new AssetFileDescriptor(descriptor, 0, AssetFileDescriptor.UNKNOWN_LENGTH);
    }
}
