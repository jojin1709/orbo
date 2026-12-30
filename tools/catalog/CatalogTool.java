import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.math.BigInteger;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.KeyFactory;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.MessageDigest;
import java.security.PrivateKey;
import java.security.PublicKey;
import java.security.SecureRandom;
import java.security.Signature;
import java.security.spec.ECGenParameterSpec;
import java.security.spec.PKCS8EncodedKeySpec;
import java.security.spec.X509EncodedKeySpec;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.Locale;
import java.util.stream.Stream;

/**
 * Orbo Store signed-catalog tooling (Java 17, stdlib only).
 *
 * Keys may be raw DER or unencrypted PKCS#8 PEM (genkey writes PEM when the
 * output filename ends in .pem, otherwise raw DER).
 *
 * Usage:
 *   java tools/catalog/CatalogTool.java genkey <private.der|.pem> <public.der|.pem>
 *   java tools/catalog/CatalogTool.java build --apks <dir> --base-url <url>
 *        --key <private.der|.pem> --out <dir>
 *   java tools/catalog/CatalogTool.java sign --catalog <file> --key <private.der|.pem>
 *        --out <sig-file>
 *   java tools/catalog/CatalogTool.java verify --catalog <file> --sig <sig-file>
 *        --pub <public.der>
 *   java tools/catalog/CatalogTool.java serve <dir> <port>
 *
 * Private keys are generated and kept OFFLINE (outside this repo).
 */
public final class CatalogTool {
    private static final String ALGORITHM = "SHA256withECDSA";

    public static void main(String[] args) throws Exception {
        if (args.length == 0) {
            usage();
            return;
        }
        switch (args[0]) {
            case "genkey" -> {
                require(args.length == 3, "genkey <private.der> <public.der>");
                genkey(Path.of(args[1]), Path.of(args[2]));
                System.out.println("Generated ECDSA P-256 keypair");
            }
            case "build" -> build(args);
            case "sign" -> sign(args);
            case "verify" -> {
                String pubBase64 = arg(args, "--pub");
                boolean ok = verify(Path.of(arg(args, "--catalog")), Path.of(arg(args, "--sig")),
                        publicKey(Base64.getDecoder().decode(pubBase64)));
                System.out.println(ok ? "SIGNATURE OK" : "SIGNATURE INVALID");
                if (!ok) System.exit(1);
            }
            case "serve" -> {
                require(args.length == 3, "serve <dir> <port>");
                serve(Path.of(args[1]), Integer.parseInt(args[2]));
            }
            default -> usage();
        }
    }

    private static void usage() {
        System.out.println("Commands: genkey | build | sign | verify | serve");
    }

    private static void require(boolean cond, String msg) {
        if (!cond) throw new IllegalArgumentException("Usage: " + msg);
    }

    private static String arg(String[] args, String key) {
        for (int i = 1; i < args.length - 1; i++) {
            if (args[i].equals(key)) return args[i + 1];
        }
        throw new IllegalArgumentException("Missing " + key);
    }

    private static void genkey(Path privateOut, Path publicOut) throws Exception {
        KeyPairGenerator gen = KeyPairGenerator.getInstance("EC");
        gen.initialize(new ECGenParameterSpec("secp256r1"), new SecureRandom());
        KeyPair pair = gen.generateKeyPair();
        writeKey(privateOut, pair.getPrivate().getEncoded(), "PRIVATE KEY");
        writeKey(publicOut, pair.getPublic().getEncoded(), "PUBLIC KEY");
    }

    private static void writeKey(Path out, byte[] der, String pemLabel) throws IOException {
        Files.createDirectories(out.toAbsolutePath().getParent());
        if (out.getFileName().toString().toLowerCase(Locale.ROOT).endsWith(".pem")) {
            String body = Base64.getMimeEncoder(64, new byte[]{'\n'}).encodeToString(der);
            String pem = "-----BEGIN " + pemLabel + "-----\n" + body
                    + "\n-----END " + pemLabel + "-----\n";
            Files.writeString(out, pem, StandardCharsets.US_ASCII);
        } else {
            Files.write(out, der);
        }
    }

    private static byte[] privateKeyBytes(Path path) throws IOException {
        byte[] raw = Files.readAllBytes(path);
        String text = new String(raw, StandardCharsets.ISO_8859_1);
        if (text.startsWith("\u00ef\u00bb\u00bf")) {
            text = text.substring(3);
        }
        String trimmed = text.trim();
        if (trimmed.startsWith("-----BEGIN EC PRIVATE KEY-----")) {
            throw new IOException("SEC1 EC private keys are not supported; use an unencrypted PKCS#8 PEM or DER key: " + path);
        }
        if (!trimmed.startsWith("-----BEGIN PRIVATE KEY-----")) {
            return raw;
        }
        int end = trimmed.indexOf("-----END PRIVATE KEY-----");
        if (end < 0) {
            throw new IOException("PKCS#8 PEM private key has no END line: " + path);
        }
        String body = trimmed.substring("-----BEGIN PRIVATE KEY-----".length(), end)
                .replaceAll("\\s+", "");
        try {
            return Base64.getDecoder().decode(body);
        } catch (IllegalArgumentException e) {
            throw new IOException("PKCS#8 PEM private key is not valid base64: " + path, e);
        }
    }

    private static PrivateKey privateKey(byte[] keyBytes) throws Exception {
        return KeyFactory.getInstance("EC").generatePrivate(new PKCS8EncodedKeySpec(keyBytes));
    }

    private static PublicKey publicKey(byte[] der) throws Exception {
        return KeyFactory.getInstance("EC").generatePublic(new X509EncodedKeySpec(der));
    }

    private static String sha256Hex(byte[] bytes) throws Exception {
        byte[] digest = MessageDigest.getInstance("SHA-256").digest(bytes);
        StringBuilder sb = new StringBuilder();
        for (byte b : digest) sb.append(String.format(Locale.ROOT, "%02x", b & 0xff));
        return sb.toString();
    }

    private static String escape(String s) {
        return s.replace("\\", "\\\\").replace("\"", "\\\"")
                .replace("\n", "\\n").replace("\r", "\\r").replace("\t", "\\t");
    }

    private static void build(String[] args) throws Exception {
        Path apksDir = Path.of(arg(args, "--apks"));
        String baseUrl = arg(args, "--base-url").replaceAll("/+$", "");
        PrivateKey key = privateKey(privateKeyBytes(Path.of(arg(args, "--key"))));
        Path outDir = Path.of(arg(args, "--out"));
        Files.createDirectories(outDir);

        List<String> entries = new ArrayList<>();
        Path appsTxt = apksDir.resolve("apps.tsv");
        List<String[]> specs = new ArrayList<>();
        if (Files.exists(appsTxt)) {
            for (String line : Files.readAllLines(appsTxt, StandardCharsets.UTF_8)) {
                if (line.isBlank() || line.startsWith("#")) continue;
                String[] p = line.split("\\t", -1);
                require(p.length >= 2, "apps.tsv line: package<TAB>apkFilename[<TAB>name<TAB>version<TAB>notes]");
                specs.add(p);
            }
        } else {
            try (Stream<Path> stream = Files.list(apksDir)) {
                stream.filter(p -> p.toString().endsWith(".apk")).sorted().forEach(p -> {
                    String base = p.getFileName().toString().replaceFirst("\\.apk$", "");
                    String pkg = base.contains("-") ? base.substring(0, base.indexOf('-')) : base;
                    specs.add(new String[]{pkg, p.getFileName().toString(), base, "1.0", "Orbo app"});
                });
            }
        }
        for (String[] p : specs) {
            Path apk = apksDir.resolve(p[1]);
            String hash = sha256Hex(Files.readAllBytes(apk));
            String name = p.length > 2 && !p[2].isBlank() ? p[2] : p[0];
            String version = p.length > 3 && !p[3].isBlank() ? p[3] : "1.0";
            String notes = p.length > 4 ? p[4] : "";
            entries.add("    {\n"
                    + "      \"package\": \"" + escape(p[0]) + "\",\n"
                    + "      \"name\": \"" + escape(name) + "\",\n"
                    + "      \"versionName\": \"" + escape(version) + "\",\n"
                    + "      \"apkUrl\": \"" + escape(baseUrl + "/" + p[1]) + "\",\n"
                    + "      \"sha256\": \"" + hash + "\",\n"
                    + "      \"permissions\": [\"none\"],\n"
                    + "      \"notes\": \"" + escape(notes) + "\"\n"
                    + "    }");
        }
        String json = "{\n  \"version\": 1,\n  \"updated\": \""
                + java.time.LocalDate.now() + "\",\n  \"apps\": [\n"
                + String.join(",\n", entries) + "\n  ]\n}\n";
        Path catalog = outDir.resolve("catalog.json");
        Files.writeString(catalog, json, StandardCharsets.UTF_8);
        byte[] sig = signBytes(Files.readAllBytes(catalog), key);
        Files.write(outDir.resolve("catalog.json.sig"),
                Base64.getEncoder().encodeToString(sig).getBytes(StandardCharsets.UTF_8));
        System.out.println("Wrote " + entries.size() + " entries to " + catalog);
    }

    private static byte[] signBytes(byte[] data, PrivateKey key) throws Exception {
        Signature s = Signature.getInstance(ALGORITHM);
        s.initSign(key);
        s.update(data);
        return s.sign();
    }

    private static void sign(String[] args) throws Exception {
        Path catalog = Path.of(arg(args, "--catalog"));
        PrivateKey key = privateKey(privateKeyBytes(Path.of(arg(args, "--key"))));
        Path out = Path.of(arg(args, "--out"));
        byte[] sig = signBytes(Files.readAllBytes(catalog), key);
        Files.createDirectories(out.toAbsolutePath().getParent());
        Files.writeString(out, Base64.getEncoder().encodeToString(sig), StandardCharsets.UTF_8);
        System.out.println("Signed " + catalog + " -> " + out);
    }

    private static boolean verify(Path catalog, Path sig, PublicKey key) throws Exception {
        byte[] sigBytes = Base64.getDecoder().decode(
                Files.readString(sig, StandardCharsets.UTF_8).trim());
        Signature s = Signature.getInstance(ALGORITHM);
        s.initVerify(key);
        s.update(Files.readAllBytes(catalog));
        return s.verify(sigBytes);
    }

    private static void serve(Path dir, int port) throws Exception {
        HttpServer server = HttpServer.create(new InetSocketAddress("0.0.0.0", port), 0);
        server.createContext("/", exchange -> {
            String rel = exchange.getRequestURI().getPath().replaceFirst("^/+", "");
            Path file = dir.resolve(rel).normalize();
            if (!file.startsWith(dir.normalize()) || !Files.isRegularFile(file)) {
                exchange.sendResponseHeaders(404, -1);
                exchange.close();
                return;
            }
            byte[] data = Files.readAllBytes(file);
            exchange.getResponseHeaders().add("Content-Type",
                    rel.endsWith(".json") ? "application/json"
                            : rel.endsWith(".sig") ? "text/plain"
                            : "application/vnd.android.package-archive");
            exchange.sendResponseHeaders(200, data.length);
            exchange.getResponseBody().write(data);
            exchange.close();
        });
        server.start();
        System.out.println("Serving " + dir + " on http://0.0.0.0:" + port + " (Ctrl+C to stop)");
    }
}
