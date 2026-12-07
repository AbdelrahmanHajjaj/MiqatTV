package tv.miqat.companion.lan;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Base64;
import java.util.List;
import java.util.Random;

public final class PairingQrCheck {
    static void check(boolean value) {
        if (!value) throw new AssertionError("Compact QR mismatch");
    }

    static void rejects(Runnable task) {
        try {
            task.run();
            throw new AssertionError("Invalid QR accepted");
        } catch (IllegalArgumentException expected) {
        }
    }

    public static void main(String[] args) throws Exception {
        List<String> vectors = Files.readAllLines(Path.of("companion/android-shared/src/test/resources/qr-vectors.tsv"));
        for (String line : vectors) {
            String[] vector = line.split("\t");
            check(PairingQr.encode(vector[0], vector[1], vector[2], 2).equals(vector[4]));
            for (int version : new int[]{1, 2}) {
                PairingQr.Data value = PairingQr.decode(vector[version + 2]);
                check(value.url.equals(vector[0]) && value.pin.equals(vector[1]) && value.token.equals(vector[2]));
                check(value.protocolVersion == version);
            }
        }

        String[] vector = vectors.get(0).split("\t");
        String legacy = vector[3], current = vector[4];
        PairingQr.Data sample = PairingQr.decode(current);
        for (String text : new String[]{legacy, current}) {
            for (int i = 0; i < text.length(); i++) {
                String shortText = text.substring(0, i);
                rejects(() -> PairingQr.decode(shortText));
            }
            for (String invalid : new String[]{text.substring(0, 11) + "000000" + text.substring(17), text + "0",
                "miq4:" + text.substring(5), "ITV3:" + text.substring(5), "ITV2:" + text.substring(5),
                text.substring(0, 5) + "GGW" + text.substring(8), text.substring(0, text.length() - 1) + "_"}) {
                rejects(() -> PairingQr.decode(invalid));
            }
        }
        rejects(() -> PairingQr.decode(legacy.substring(0, legacy.length() - 2) + "::"));
        rejects(() -> PairingQr.decode(current.substring(0, 5) + "FL0" + current.substring(8)));
        rejects(() -> PairingQr.decode(current.substring(0, current.length() - 3) + ":::"));
        byte[] sampleToken = Base64.getUrlDecoder().decode(sample.token);
        String alphabet = "0123456789ABCDEFGHIJKLMNOPQRSTUVWXYZ $%*+-./:";
        for (int version : new int[]{0, 1}) {
            int tail = (sampleToken[31] & 255) * 256 + version;
            String group = "" + alphabet.charAt(tail % 45) + alphabet.charAt((tail / 45) % 45) + alphabet.charAt(tail / 2025);
            rejects(() -> PairingQr.decode(current.substring(0, current.length() - 3) + group));
        }
        for (String url : new String[]{"https://192.168.1.1:0", "https://256.1.1.1:45761", "https://01.1.1.1:45761",
            "https://1.1.1.1:045761", "https://host:45761", "http://1.1.1.1:45761", "https://1.1.1.1:45761/path",
            "https://1.1.1.1:65536"}) {
            rejects(() -> PairingQr.encode(url, sample.pin, sample.token, 2));
        }
        rejects(() -> PairingQr.encode(sample.url, sample.pin, "_".repeat(43), 2));
        for (int version : new int[]{-1, 0, 1, 256}) rejects(() -> PairingQr.encode(sample.url, sample.pin, sample.token, version));
        Random random = new Random(42);
        for (int i = 0; i < 256; i++) {
            byte[] pin = new byte[32], token = new byte[32];
            random.nextBytes(pin);
            random.nextBytes(token);
            StringBuilder hex = new StringBuilder();
            for (byte b : pin) hex.append(String.format("%02x", b & 255));
            String credential = Base64.getUrlEncoder().withoutPadding().encodeToString(token);
            int version = 2 + i % 254;
            String encoded = PairingQr.encode(sample.url, hex.toString(), credential, version);
            PairingQr.Data actual = PairingQr.decode(encoded);
            check(encoded.length() == 113 && encoded.startsWith("MIQ4:"));
            check(actual.pin.equals(hex.toString()) && actual.token.equals(credential) && actual.protocolVersion == version);
        }
        System.out.println("PASS: compact QR JVM/ES5 shared legacy and v2 vectors, full pin/token round trips, explicit protocol byte and strict rejection");
    }
}
