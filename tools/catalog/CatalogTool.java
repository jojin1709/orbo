import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.math.BigInteger;
import java.net.InetSocketAddress;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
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
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;
import java.util.stream.Stream;

/**
 * Orbo Store signed-catalog tooling (Java 17, stdlib only).
 *
 * Keys may be raw DER or unencrypted PKCS#8 PEM (genkey writes PEM when the
 * output filename ends in .pem, otherwise raw DER).
 *
 * Catalog format v2: version, rising sequence, updated, expires (UTC date),
 * and per-app package/name/versionName/apkUrl/sha256/signerSha256/notes.
 * Clients (Store, orbo-installer) reject expired catalogs and catalogs whose
 * sequence is not newer than the last one accepted.
 *
 * Usage:
 *   java tools/catalog/CatalogTool.java genkey <private.der|.pem> <public.der|.pem>
 *   java tools/catalog/CatalogTool.java build --apks <dir> --base-url <url>
 *        --key <private.der|.pem> --out <dir> [--sequence N] [--expires YYYY-MM-DD]
 *   java tools/catalog/CatalogTool.java sign --catalog <file> --key <private.der|.pem>
 *        --out <sig-file>
 *   java tools/catalog/CatalogTool.java verify --catalog <file> --sig <sig-file>
 *        --pub <public.der> [--today YYYY-MM-DD]
 *   java tools/catalog/CatalogTool.java serve <dir> <port>
 *
 * apps.tsv columns: package<TAB>apkFilename[<TAB>name<TAB>version<TAB>notes<TAB>signerSha256].
 * When signerSha256 is omitted it is read from the APK's v2/v3 signing block
 * (an unsigned APK needs the column supplied explicitly).
 *
 * Private keys are generated and kept OFFLINE (outside this repo).
 */
public final class CatalogTool {
    private static final String ALGORITHM = "SHA256withECDSA";
    private static final int CATALOG_VERSION = 2;
    private static final Pattern PACKAGE_NAME =
            Pattern.compile("^[A-Za-z][A-Za-z0-9_]*(\\.[A-Za-z][A-Za-z0-9_]*)+$");
    private static final long V2_BLOCK_ID = 0x7109871aL;
    private static final long V3_BLOCK_ID = 0xf05368c0L;
    private static final long V31_BLOCK_ID = 0x1b93ad61L;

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
            case "verify" -> verifyCommand(args);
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

    private static String optArg(String[] args, String key) {
        for (int i = 1; i < args.length - 1; i++) {
            if (args[i].equals(key)) return args[i + 1];
        }
        return null;
    }

    private static LocalDate parseDate(String value, String label) {
        if (value == null || !value.matches("\\d{4}-\\d{2}-\\d{2}")) {
            throw new IllegalArgumentException("Invalid " + label + " (need YYYY-MM-DD): " + value);
        }
        try {
            return LocalDate.parse(value);
        } catch (DateTimeParseException e) {
            throw new IllegalArgumentException("Invalid " + label + " (need YYYY-MM-DD): " + value);
        }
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

    private static boolean isSha256Hex(String s) {
        return s != null && s.matches("[0-9a-f]{64}");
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

        LocalDate today = LocalDate.now(ZoneOffset.UTC);
        LocalDate expires = parseDate(
                optArg(args, "--expires") != null ? optArg(args, "--expires") : today.plusDays(30).toString(),
                "--expires");
        if (expires.isBefore(today)) {
            throw new IllegalArgumentException("--expires " + expires + " is already in the past");
        }
        long sequence;
        String sequenceArg = optArg(args, "--sequence");
        if (sequenceArg != null) {
            sequence = Long.parseLong(sequenceArg);
            if (sequence < 1) throw new IllegalArgumentException("--sequence must be >= 1");
        } else {
            sequence = nextSequence(outDir.resolve("catalog.json"));
        }

        List<String> entries = new ArrayList<>();
        Path appsTxt = apksDir.resolve("apps.tsv");
        List<String[]> specs = new ArrayList<>();
        if (Files.exists(appsTxt)) {
            for (String line : Files.readAllLines(appsTxt, StandardCharsets.UTF_8)) {
                if (line.isBlank() || line.startsWith("#")) continue;
                String[] p = line.split("\\t", -1);
                require(p.length >= 2, "apps.tsv line: package<TAB>apkFilename[<TAB>name<TAB>version<TAB>notes<TAB>signerSha256]");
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
            String pkg = p[0];
            if (pkg.length() > 255 || !PACKAGE_NAME.matcher(pkg).matches()) {
                throw new IllegalArgumentException("Invalid package name (need at least two dot-separated segments): " + pkg);
            }
            if (p[1].contains("/") || p[1].contains("\\") || p[1].equals("..") || p[1].equals(".")) {
                throw new IllegalArgumentException("apkFilename must be a plain file name: " + p[1]);
            }
            Path apk = apksDir.resolve(p[1]);
            String hash = sha256Hex(Files.readAllBytes(apk));
            String name = p.length > 2 && !p[2].isBlank() ? p[2] : pkg;
            String version = p.length > 3 && !p[3].isBlank() ? p[3] : "1.0";
            String notes = p.length > 4 ? p[4] : "";
            String signer = p.length > 5 ? p[5].trim().toLowerCase(Locale.ROOT) : "";
            if (signer.isEmpty()) {
                signer = apkSignerSha256(Files.readAllBytes(apk));
            }
            if (!isSha256Hex(signer)) {
                throw new IllegalArgumentException("No signer SHA-256 for " + p[1]
                        + ": sign the APK with a v2/v3 signature or add signerSha256 as the 6th apps.tsv column");
            }
            entries.add("    {\n"
                    + "      \"package\": \"" + escape(pkg) + "\",\n"
                    + "      \"name\": \"" + escape(name) + "\",\n"
                    + "      \"versionName\": \"" + escape(version) + "\",\n"
                    + "      \"apkUrl\": \"" + escape(baseUrl + "/" + p[1]) + "\",\n"
                    + "      \"sha256\": \"" + hash + "\",\n"
                    + "      \"signerSha256\": \"" + signer + "\",\n"
                    + "      \"permissions\": [\"none\"],\n"
                    + "      \"notes\": \"" + escape(notes) + "\"\n"
                    + "    }");
        }
        String json = "{\n  \"version\": " + CATALOG_VERSION + ",\n  \"sequence\": " + sequence
                + ",\n  \"updated\": \"" + today + "\",\n  \"expires\": \"" + expires + "\",\n  \"apps\": [\n"
                + String.join(",\n", entries) + "\n  ]\n}\n";
        Path catalog = outDir.resolve("catalog.json");
        Files.writeString(catalog, json, StandardCharsets.UTF_8);
        byte[] sig = signBytes(Files.readAllBytes(catalog), key);
        Files.write(outDir.resolve("catalog.json.sig"),
                Base64.getEncoder().encodeToString(sig).getBytes(StandardCharsets.UTF_8));
        System.out.println("Wrote " + entries.size() + " entries to " + catalog
                + " (sequence " + sequence + ", expires " + expires + ")");
    }

    /** Reads the current outDir/catalog.json (if any) so every rebuild gets a
     *  strictly higher sequence unless --sequence is given explicitly. */
    private static long nextSequence(Path existing) {
        if (!Files.isRegularFile(existing)) return 1;
        try {
            String text = Files.readString(existing, StandardCharsets.UTF_8);
            java.util.regex.Matcher m = Pattern.compile("\"sequence\"\\s*:\\s*(\\d+)").matcher(text);
            if (m.find()) {
                long previous = Long.parseLong(m.group(1));
                return previous + 1;
            }
        } catch (Exception ignored) {
            // Unreadable previous catalog: start at 1 and let the caller choose --sequence.
        }
        return 1;
    }

    /**
     * Returns the SHA-256 of the first signer certificate from an APK's v2/v3
     * signing block, or "" when the APK has no such block.
     */
    private static String apkSignerSha256(byte[] apk) throws Exception {
        ByteBuffer buf = ByteBuffer.wrap(apk).order(ByteOrder.LITTLE_ENDIAN);
        int eocd = -1;
        int min = Math.max(0, apk.length - 22 - 0xFFFF);
        for (int i = apk.length - 22; i >= min; i--) {
            if (apk[i] == 0x50 && apk[i + 1] == 0x4b && apk[i + 2] == 0x05 && apk[i + 3] == 0x06) {
                int commentLen = (buf.getShort(i + 20) & 0xFFFF);
                if (i + 22 + commentLen == apk.length) {
                    eocd = i;
                    break;
                }
            }
        }
        if (eocd < 0) return "";
        long cdOffset = Integer.toUnsignedLong(buf.getInt(eocd + 16));
        if (cdOffset < 32 || cdOffset > apk.length) return "";
        int cd = (int) cdOffset;
        byte[] magic = "APK Sig Block 42".getBytes(StandardCharsets.US_ASCII);
        for (int i = 0; i < magic.length; i++) {
            if (apk[cd - 16 + i] != magic[i]) return "";
        }
        long size2 = buf.getLong(cd - 24);
        if (size2 < 24 || size2 > Integer.MAX_VALUE - 8) return "";
        long total = size2 + 8;
        if (total > cd) return "";
        int blockStart = (int) (cd - total);
        long size1 = buf.getLong(blockStart);
        if (size1 != size2) return "";
        int pos = blockStart + 8;
        int pairsEnd = cd - 24;
        byte[] v2 = null;
        byte[] v3 = null;
        byte[] v31 = null;
        while (pos + 12 <= pairsEnd) {
            long len = buf.getLong(pos);
            if (len < 4 || len > pairsEnd - pos - 8) return "";
            long id = Integer.toUnsignedLong(buf.getInt(pos + 8));
            int valueStart = pos + 12;
            int valueLen = (int) (len - 4);
            byte[] value = new byte[valueLen];
            System.arraycopy(apk, valueStart, value, 0, valueLen);
            if (id == V2_BLOCK_ID) v2 = value;
            else if (id == V3_BLOCK_ID) v3 = value;
            else if (id == V31_BLOCK_ID) v31 = value;
            pos = (int) (pos + 8 + len);
        }
        for (byte[] block : new byte[][]{v2, v3, v31}) {
            if (block == null) continue;
            byte[] cert = firstCertificate(block);
            if (cert != null) return sha256Hex(cert);
        }
        return "";
    }

    /** signers -> first signer -> signedData -> certificates -> first certificate. */
    private static byte[] firstCertificate(byte[] block) {
        try {
            ByteBuffer b = ByteBuffer.wrap(block).order(ByteOrder.LITTLE_ENDIAN);
            // signers: length-prefixed sequence of length-prefixed signer blocks
            long signersLen = Integer.toUnsignedLong(b.getInt());
            if (signersLen <= 0 || 4 + signersLen > block.length) return null;
            long signerLen = Integer.toUnsignedLong(b.getInt());
            if (signerLen <= 0 || 4 + signerLen > block.length) return null;
            // signer: signed data (length-prefixed), then minSdk, maxSdk, signatures
            long signedDataLen = Integer.toUnsignedLong(b.getInt());
            if (signedDataLen <= 0 || 4 + signedDataLen > signerLen) return null;
            // signed data: digests (length-prefixed), certificates (length-prefixed)
            long digestsLen = Integer.toUnsignedLong(b.getInt());
            if (digestsLen < 0 || 4 + digestsLen > signedDataLen) return null;
            b.position(b.position() + (int) digestsLen);
            long certsLen = Integer.toUnsignedLong(b.getInt());
            if (certsLen <= 0 || b.remaining() < certsLen) return null;
            long certLen = Integer.toUnsignedLong(b.getInt());
            if (certLen <= 0 || certLen > certsLen - 4 || certLen > b.remaining()) return null;
            byte[] cert = new byte[(int) certLen];
            b.get(cert);
            return cert;
        } catch (RuntimeException e) {
            return null;
        }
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

    private static void verifyCommand(String[] args) throws Exception {
        String pubBase64 = arg(args, "--pub");
        Path catalog = Path.of(arg(args, "--catalog"));
        Path sig = Path.of(arg(args, "--sig"));
        String todayArg = optArg(args, "--today");
        LocalDate today = todayArg != null ? parseDate(todayArg, "--today") : LocalDate.now(ZoneOffset.UTC);
        boolean ok = verify(catalog, sig, publicKey(Base64.getDecoder().decode(pubBase64)));
        if (!ok) {
            System.out.println("SIGNATURE INVALID");
            System.exit(1);
            return;
        }
        String problem = validateCatalogJson(Files.readString(catalog, StandardCharsets.UTF_8), today);
        if (problem != null) {
            System.out.println("SIGNATURE OK but catalog rejected: " + problem);
            System.exit(1);
            return;
        }
        System.out.println("SIGNATURE OK");
    }

    /** Structural, freshness and package-name checks shared by verify. */
    private static String validateCatalogJson(String json, LocalDate today) {
        java.util.regex.Matcher v = Pattern.compile("\"version\"\\s*:\\s*(\\d+)").matcher(json);
        if (!v.find() || Integer.parseInt(v.group(1)) != CATALOG_VERSION) {
            return "unsupported catalog version (expected " + CATALOG_VERSION + ")";
        }
        java.util.regex.Matcher s = Pattern.compile("\"sequence\"\\s*:\\s*(\\d+)").matcher(json);
        if (!s.find() || Long.parseLong(s.group(1)) < 1) return "missing or invalid sequence";
        java.util.regex.Matcher e = Pattern.compile("\"expires\"\\s*:\\s*\"([^\"]+)\"").matcher(json);
        if (!e.find()) return "missing expires";
        try {
            LocalDate expires = parseDate(e.group(1), "expires");
            if (today.isAfter(expires)) return "catalog expired on " + expires;
        } catch (IllegalArgumentException ex) {
            return ex.getMessage();
        }
        java.util.regex.Matcher p = Pattern.compile("\"package\"\\s*:\\s*\"([^\"]*)\"").matcher(json);
        while (p.find()) {
            String pkg = p.group(1);
            if (pkg.length() > 255 || !PACKAGE_NAME.matcher(pkg).matches()) {
                return "invalid package name: " + pkg;
            }
        }
        return null;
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
