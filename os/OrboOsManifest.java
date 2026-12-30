// Orbo OS manifest validation kit (orbo-os-image/v1).
//
// Single-file JDK 17 tool, run as:
//   java os/OrboOsManifest.java gen --image <file> --name <name> --version <version> --out <manifest.json> ...
//   java os/OrboOsManifest.java check --manifest <m.json> --sig <m.json.sig> --pubkey <key> --image <file> ...
//
// gen   hashes an image (streaming SHA-256 + exact size), validates the fields
//       against the same rules as the Installer's manifest parser, and writes
//       the manifest JSON. It never signs and never reads a private key, and it
//       refuses to overwrite an existing file.
// check runs `orbo-installer verify` (the authoritative signature/format/hash/
//       size check), then checks that the image file name matches imageName and
//       that an optional --product is allowed by the manifest. It never flashes
//       and never holds a key. Signing stays in tools/catalog/CatalogTool.java.
//
// Exit codes: 0 ok, 1 failure, 2 usage error.

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public final class OrboOsManifest {
    private static final String FORMAT = "orbo-os-image/v1";
    private static final long MAX_IMAGE_BYTES = 8L * 1024 * 1024 * 1024;
    private static final int MAX_NAME_BYTES = 200;
    private static final int MAX_VERSION_BYTES = 100;
    private static final int MAX_IMAGE_NAME_BYTES = 128;
    private static final int MAX_PRODUCTS = 64;
    private static final int MAX_PRODUCT_BYTES = 64;
    private static final int MAX_NOTES_CHARS = 4096;
    private static final int MAX_URL_BYTES = 2048;

    private OrboOsManifest() {}

    public static void main(String[] args) {
        try {
            if (args.length == 0) {
                usage(null);
                System.exit(2);
            }
            switch (args[0]) {
                case "gen" -> gen(args);
                case "check" -> check(args);
                case "help", "--help", "-h" -> usage(args.length > 1 ? args[1] : null);
                default -> throw new UsageException("unknown command `" + args[0] + "`");
            }
        } catch (UsageException e) {
            System.err.println("orbo-os-manifest: " + e.getMessage());
            System.err.println("Run with --help for usage.");
            System.exit(2);
        } catch (Failure e) {
            System.err.println("orbo-os-manifest: " + e.getMessage());
            System.exit(1);
        }
    }

    private static void usage(String topic) {
        if (topic == null || !topic.equals("gen") && !topic.equals("check")) {
            System.out.println("Orbo OS manifest kit (" + FORMAT + ")");
            System.out.println();
            System.out.println("Usage:");
            System.out.println("  java os/OrboOsManifest.java gen --image <file> --name <name> --version <version> --out <manifest.json>");
            System.out.println("        [--image-name <name>] [--product <p>]... [--image-url <url>] [--notes <text>]");
            System.out.println("  java os/OrboOsManifest.java check --manifest <manifest.json> --sig <file.sig> --pubkey <key>");
            System.out.println("        --image <file> [--product <expected>] [--installer <orbo-installer>]");
            System.out.println();
            System.out.println("gen     Stream an image for SHA-256 + size, validate its fields and write a manifest.");
            System.out.println("        Never signs, never reads a private key, never overwrites an existing file.");
            System.out.println("check   Run `orbo-installer verify` on the manifest/signature/image, check the image");
            System.out.println("        file name against imageName and check --product against the manifest's");
            System.out.println("        products allowlist (empty = generic image, warned). Never flashes.");
            System.out.println();
            System.out.println("Signing (offline key, never in the repo):");
            System.out.println("  java tools/catalog/CatalogTool.java sign --catalog <manifest.json> --key <key.der|key.pem> --out <manifest.json>.sig");
            System.out.println();
            System.out.println("Exit codes: 0 ok, 1 failure, 2 usage error.");
            return;
        }
        if (topic.equals("gen")) {
            System.out.println("Usage: java os/OrboOsManifest.java gen --image <file> --name <name> --version <version>");
            System.out.println("           --out <manifest.json> [--image-name <name>] [--product <p>]...");
            System.out.println("           [--image-url <url>] [--notes <text>]");
            System.out.println();
            System.out.println("  --image <file>         Raw system image to hash and measure (required, 1 byte..8 GiB).");
            System.out.println("  --name <name>          Release name, 1..200 UTF-8 bytes (required).");
            System.out.println("  --version <version>    Release version, 1..100 UTF-8 bytes (required).");
            System.out.println("  --out <manifest.json>  Manifest to write (required; refuses to overwrite).");
            System.out.println("  --image-name <name>    Plain file name stored in the manifest (default: the image's file name).");
            System.out.println("  --product <p>          fastboot product this image is allowed on; repeat for more.");
            System.out.println("                         Omit for a generic image (products: []) - warned before flashing.");
            System.out.println("  --image-url <url>      Optional HTTPS URL of the image (http:// only for loopback hosts).");
            System.out.println("  --notes <text>         Optional notes, up to 4096 characters.");
            System.out.println();
            System.out.println("The manifest is written unsigned. Sign it with CatalogTool (see --help).");
            return;
        }
        System.out.println("Usage: java os/OrboOsManifest.java check --manifest <manifest.json> --sig <file.sig>");
        System.out.println("           --pubkey <key> --image <file> [--product <expected>] [--installer <orbo-installer>]");
        System.out.println();
        System.out.println("  --manifest <file>      Signed manifest JSON (required).");
        System.out.println("  --sig <file>           Detached base64 ECDSA P-256 signature of the manifest (required).");
        System.out.println("  --pubkey <key>         Public key file (DER/PEM/base64/raw SEC1) or base64 string (required).");
        System.out.println("  --image <file>         Image to verify against the manifest (required).");
        System.out.println("  --product <expected>   fastboot product you expect; must be allowed by the manifest.");
        System.out.println("  --installer <path>     orbo-installer binary (default: $ORBO_INSTALLER or `orbo-installer`).");
        System.out.println();
        System.out.println("Runs `orbo-installer verify` first; then checks the image file name equals imageName");
        System.out.println("and --product is allowed. Prints the exact flash command on success. Never flashes.");
    }

    // ---------------------------------------------------------------- gen

    private static void gen(String[] raw) {
        if (wantsHelp(raw)) {
            usage("gen");
            return;
        }
        Args a = new Args(
                raw,
                Set.of("--image", "--name", "--version", "--out", "--image-name", "--image-url", "--notes"),
                Set.of("--product"));
        a.parse();
        Path image = Path.of(a.req("--image"));
        String name = a.req("--name");
        String version = a.req("--version");
        Path out = Path.of(a.req("--out"));
        String imageName = a.single.get("--image-name");
        List<String> products = a.all("--product");
        String imageUrl = a.single.get("--image-url");
        String notes = a.opt("--notes", "");

        if (!Files.exists(image)) {
            throw new Failure("image not found: " + image);
        }
        if (!Files.isRegularFile(image)) {
            throw new Failure("image is not a regular file: " + image);
        }
        if (imageName == null || imageName.isEmpty()) {
            Path fileName = image.getFileName();
            imageName = fileName == null ? "" : fileName.toString();
        }
        validateFields(name, version, imageName, products, imageUrl, notes);
        if (Files.exists(out)) {
            throw new Failure("refusing to overwrite existing file: " + out);
        }

        long size = 0;
        String sha;
        try (InputStream in = Files.newInputStream(image)) {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            byte[] buf = new byte[1 << 20];
            int n;
            while ((n = in.read(buf)) > 0) {
                size += n;
                if (size > MAX_IMAGE_BYTES) {
                    throw new Failure("image is too large (limit " + MAX_IMAGE_BYTES + " bytes)");
                }
                md.update(buf, 0, n);
            }
            sha = hex(md.digest());
        } catch (IOException e) {
            throw new Failure("could not read image `" + image + "`: " + e.getMessage());
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 is unavailable", e);
        }
        if (size == 0) {
            throw new Failure("image is empty: " + image);
        }

        String json = renderManifest(name, version, imageName, sha, size, products, imageUrl, notes);
        try {
            Path parent = out.toAbsolutePath().getParent();
            if (parent != null) {
                Files.createDirectories(parent);
            }
            Files.writeString(out, json, StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new Failure("could not write manifest `" + out + "`: " + e.getMessage());
        }

        System.out.println("Wrote " + out);
        System.out.println("Name: " + name);
        System.out.println("Version: " + version);
        System.out.println("Image: " + imageName + " (" + size + " bytes)");
        System.out.println("SHA-256: " + sha);
        System.out.println("Products: " + (products.isEmpty() ? "any product (no restriction)" : String.join(", ", products)));
        if (imageUrl != null) {
            System.out.println("Image URL: " + imageUrl);
        }
        if (!notes.isEmpty()) {
            System.out.println("Notes: " + notes);
        }
        if (products.isEmpty()) {
            System.out.println("WARNING: no --product given - this manifest has no product restriction (generic image).");
        }
        System.out.println();
        System.out.println("Not signed yet. Sign it offline with CatalogTool:");
        System.out.println("  java tools/catalog/CatalogTool.java sign --catalog " + quote(out.toString())
                + " --key <key.der|key.pem> --out " + quote(out.toString() + ".sig"));
    }

    private static void validateFields(
            String name, String version, String imageName, List<String> products, String imageUrl, String notes) {
        if (name.trim().isEmpty() || utf8Len(name) > MAX_NAME_BYTES) {
            throw new Failure("name must not be blank and at most " + MAX_NAME_BYTES + " UTF-8 bytes");
        }
        if (version.trim().isEmpty() || utf8Len(version) > MAX_VERSION_BYTES) {
            throw new Failure("version must not be blank and at most " + MAX_VERSION_BYTES + " UTF-8 bytes");
        }
        if (imageName.isEmpty()
                || utf8Len(imageName) > MAX_IMAGE_NAME_BYTES
                || imageName.equals(".")
                || imageName.equals("..")
                || imageName.indexOf('/') >= 0
                || imageName.indexOf('\\') >= 0
                || hasControl(imageName)) {
            throw new Failure("imageName `" + imageName
                    + "` must be a plain file name (no folder or drive path, 1..=" + MAX_IMAGE_NAME_BYTES + " bytes)");
        }
        if (products.size() > MAX_PRODUCTS) {
            throw new Failure("too many --product entries (limit " + MAX_PRODUCTS + ")");
        }
        Set<String> seen = new HashSet<>();
        for (String product : products) {
            boolean ok = !product.isEmpty() && utf8Len(product) <= MAX_PRODUCT_BYTES;
            if (ok) {
                for (int i = 0; i < product.length(); i++) {
                    char c = product.charAt(i);
                    boolean allowed = (c >= 'a' && c <= 'z') || (c >= 'A' && c <= 'Z')
                            || (c >= '0' && c <= '9') || c == '_' || c == '-' || c == '.';
                    if (!allowed) {
                        ok = false;
                        break;
                    }
                }
            }
            if (!ok) {
                throw new Failure("product `" + product
                        + "` is invalid (use letters, digits, _ - ., up to " + MAX_PRODUCT_BYTES + " bytes)");
            }
            if (!seen.add(product.toLowerCase(Locale.ROOT))) {
                throw new Failure("product `" + product + "` is listed more than once");
            }
        }
        if (imageUrl != null) {
            try {
                validateUrl(imageUrl);
            } catch (Failure e) {
                throw new Failure("imageUrl is not allowed: " + e.getMessage());
            }
        }
        if (notes.codePointCount(0, notes.length()) > MAX_NOTES_CHARS) {
            throw new Failure("notes is too long (limit " + MAX_NOTES_CHARS + " characters)");
        }
    }

    private static String renderManifest(
            String name, String version, String imageName, String sha, long size,
            List<String> products, String imageUrl, String notes) {
        List<String> fields = new ArrayList<>();
        fields.add("  \"format\": \"" + FORMAT + "\"");
        fields.add("  \"name\": \"" + jsonEscape(name) + "\"");
        fields.add("  \"version\": \"" + jsonEscape(version) + "\"");
        fields.add("  \"imageName\": \"" + jsonEscape(imageName) + "\"");
        fields.add("  \"sha256\": \"" + sha + "\"");
        fields.add("  \"size\": " + size);
        if (products.isEmpty()) {
            fields.add("  \"products\": []");
        } else {
            StringBuilder list = new StringBuilder("  \"products\": [");
            for (int i = 0; i < products.size(); i++) {
                if (i > 0) {
                    list.append(", ");
                }
                list.append('"').append(jsonEscape(products.get(i))).append('"');
            }
            list.append(']');
            fields.add(list.toString());
        }
        if (imageUrl != null) {
            fields.add("  \"imageUrl\": \"" + jsonEscape(imageUrl) + "\"");
        }
        if (!notes.isEmpty()) {
            fields.add("  \"notes\": \"" + jsonEscape(notes) + "\"");
        }
        return "{\n" + String.join(",\n", fields) + "\n}\n";
    }

    // ---------------------------------------------------------------- check

    private static void check(String[] raw) {
        if (wantsHelp(raw)) {
            usage("check");
            return;
        }
        Args a = new Args(
                raw,
                Set.of("--manifest", "--sig", "--pubkey", "--image", "--installer", "--product"),
                Set.of());
        a.parse();
        Path manifest = Path.of(a.req("--manifest"));
        Path sig = Path.of(a.req("--sig"));
        Path image = Path.of(a.req("--image"));
        String pubkey = a.req("--pubkey");
        String expectedProduct = a.single.get("--product");
        String installer = a.single.get("--installer");
        if (installer == null || installer.isEmpty()) {
            String env = System.getenv("ORBO_INSTALLER");
            installer = env != null && !env.isEmpty() ? env : "orbo-installer";
        }
        requireFile(manifest, "manifest");
        requireFile(sig, "signature");
        requireFile(image, "image");

        // Authoritative check: signature, strict manifest format, size and SHA-256.
        List<String> verify = List.of(
                installer, "verify",
                "--manifest", manifest.toString(),
                "--sig", sig.toString(),
                "--pubkey", pubkey,
                "--image", image.toString());
        int exit;
        try {
            Process process = new ProcessBuilder(verify).inheritIO().start();
            exit = process.waitFor();
        } catch (IOException e) {
            throw new Failure("could not run `" + installer
                    + "` (use --installer <path> or ORBO_INSTALLER): " + e.getMessage());
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new Failure("interrupted while running `" + installer + "`");
        }
        if (exit != 0) {
            throw new Failure("orbo-installer verify failed (exit " + exit
                    + ") - the signature, manifest or image did not verify; do not flash.");
        }

        String json;
        try {
            json = Files.readString(manifest, StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new Failure("could not read manifest `" + manifest + "`: " + e.getMessage());
        }
        String imageName = extractJsonString(json, "imageName");
        if (imageName == null) {
            throw new Failure("could not read `imageName` from the manifest");
        }
        Path actualPath = image.getFileName();
        String actualName = actualPath == null ? "" : actualPath.toString();
        if (!actualName.equals(imageName)) {
            throw new Failure("image file name `" + actualName + "` does not match manifest imageName `" + imageName
                    + "` (rename the image file or regenerate the manifest)");
        }
        List<String> products = extractProducts(json);
        if (expectedProduct != null && !products.isEmpty()) {
            boolean allowed = false;
            String trimmed = expectedProduct.trim();
            for (String product : products) {
                if (product.equalsIgnoreCase(trimmed)) {
                    allowed = true;
                    break;
                }
            }
            if (!allowed) {
                throw new Failure("manifest products (" + String.join(", ", products)
                        + ") do not include expected product `" + expectedProduct + "` - refusing pre-flight");
            }
        }
        System.out.println();
        if (products.isEmpty()) {
            System.out.println("WARNING: manifest has no product restriction (generic image) - any fastboot product is allowed.");
            if (expectedProduct != null) {
                System.out.println("WARNING: --product `" + expectedProduct
                        + "` cannot be confirmed from this manifest; the Installer will show its generic-image notice before flashing.");
            }
        }
        System.out.println("Pre-flight OK: signature, manifest, image hash/size and product checks passed. No device was touched.");
        if (expectedProduct != null) {
            System.out.println("Expected product: " + expectedProduct);
        }
        System.out.println("Next: flash with the Installer (it re-checks the image, device product and unlocked bootloader,");
        System.out.println("prints the plan and asks you to type FLASH unless --yes is given):");
        System.out.println("  " + quote(installer)
                + " flash --image " + quote(image.toString())
                + " --manifest " + quote(manifest.toString())
                + " --sig " + quote(sig.toString())
                + " --pubkey " + quote(pubkey)
                + " [--serial <serial>] [--reboot]");
    }

    private static String extractJsonString(String json, String field) {
        Pattern p = Pattern.compile("\"" + Pattern.quote(field) + "\"\\s*:\\s*\"((?:\\\\.|[^\"\\\\])*)\"");
        Matcher m = p.matcher(json);
        if (!m.find()) {
            return null;
        }
        return jsonUnescape(m.group(1));
    }

    private static List<String> extractProducts(String json) {
        Pattern p = Pattern.compile("\"products\"\\s*:\\s*\\[(.*?)\\]", Pattern.DOTALL);
        Matcher m = p.matcher(json);
        if (!m.find()) {
            return List.of();
        }
        List<String> out = new ArrayList<>();
        Matcher s = Pattern.compile("\"((?:\\\\.|[^\"\\\\])*)\"").matcher(m.group(1));
        while (s.find()) {
            out.add(jsonUnescape(s.group(1)));
        }
        return out;
    }

    private static String jsonUnescape(String s) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c != '\\') {
                sb.append(c);
                continue;
            }
            if (i + 1 >= s.length()) {
                throw new Failure("manifest contains an invalid escape sequence");
            }
            char e = s.charAt(++i);
            switch (e) {
                case '"' -> sb.append('"');
                case '\\' -> sb.append('\\');
                case '/' -> sb.append('/');
                case 'b' -> sb.append('\b');
                case 'f' -> sb.append('\f');
                case 'n' -> sb.append('\n');
                case 'r' -> sb.append('\r');
                case 't' -> sb.append('\t');
                case 'u' -> {
                    if (i + 4 >= s.length()) {
                        throw new Failure("manifest contains an invalid \\u escape");
                    }
                    String hex = s.substring(i + 1, i + 5);
                    try {
                        sb.append((char) Integer.parseInt(hex, 16));
                    } catch (NumberFormatException ex) {
                        throw new Failure("manifest contains an invalid \\u escape");
                    }
                    i += 4;
                }
                default -> throw new Failure("manifest contains an invalid escape sequence");
            }
        }
        return sb.toString();
    }

    private static void requireFile(Path path, String what) {
        if (!Files.exists(path)) {
            throw new Failure(what + " not found: " + path);
        }
        if (!Files.isRegularFile(path)) {
            throw new Failure(what + " is not a regular file: " + path);
        }
    }

    // ---------------------------------------------------------------- URL rules (same as Installer)

    private static void validateUrl(String url) {
        if (url.isEmpty()) {
            throw new Failure("URL is empty");
        }
        if (utf8Len(url) > MAX_URL_BYTES) {
            throw new Failure("URL is too long (" + utf8Len(url) + " bytes; limit " + MAX_URL_BYTES + ")");
        }
        for (int i = 0; i < url.length(); i++) {
            char c = url.charAt(i);
            if (Character.isWhitespace(c) || Character.isISOControl(c)) {
                throw new Failure("URL must not contain spaces or control characters");
            }
        }
        if (url.indexOf('\\') >= 0) {
            throw new Failure("URL must not contain backslashes");
        }
        String scheme;
        String rest;
        if (url.startsWith("https://")) {
            scheme = "https";
            rest = url.substring(8);
        } else if (url.startsWith("http://")) {
            scheme = "http";
            rest = url.substring(7);
        } else {
            throw new Failure("unsupported URL `" + url
                    + "`: it must start with https:// (plain http:// is allowed only for loopback hosts 127.0.0.1, localhost, [::1])");
        }
        int authorityEnd = rest.length();
        for (int i = 0; i < rest.length(); i++) {
            char c = rest.charAt(i);
            if (c == '/' || c == '?' || c == '#') {
                authorityEnd = i;
                break;
            }
        }
        String authority = rest.substring(0, authorityEnd);
        if (authority.isEmpty()) {
            throw new Failure("URL `" + url + "` has no host");
        }
        if (authority.indexOf('@') >= 0) {
            throw new Failure("URL `" + url + "` must not contain a user name or password");
        }
        String host;
        String port = null;
        if (authority.startsWith("[")) {
            String stripped = authority.substring(1);
            int close = stripped.indexOf(']');
            if (close < 0) {
                throw new Failure("URL `" + url + "` has an unclosed IPv6 address");
            }
            host = authority.substring(0, close + 2);
            String after = stripped.substring(close + 1);
            if (!after.isEmpty()) {
                if (!after.startsWith(":")) {
                    throw new Failure("URL `" + url + "` has an invalid host");
                }
                port = after.substring(1);
            }
            if (host.equals("[]")) {
                throw new Failure("URL `" + url + "` has an empty host");
            }
        } else {
            String[] parts = authority.split(":", -1);
            if (parts.length > 2) {
                throw new Failure("URL `" + url + "` has an invalid host (put IPv6 addresses in brackets)");
            }
            host = parts[0];
            if (parts.length == 2) {
                port = parts[1];
            }
            if (!validHostname(host)) {
                throw new Failure("URL `" + url + "` has an invalid host `" + host + "`");
            }
        }
        if (port != null && !validPort(port)) {
            throw new Failure("URL `" + url + "` has an invalid port `" + port + "`");
        }
        if (scheme.equals("http") && !isLoopbackHost(host)) {
            throw new Failure("plain http:// is allowed only for loopback hosts (127.0.0.1, localhost, [::1]); use https:// for `"
                    + host + "`");
        }
    }

    private static boolean isLoopbackHost(String host) {
        String h = host.toLowerCase(Locale.ROOT);
        return h.equals("127.0.0.1") || h.equals("localhost") || h.equals("[::1]");
    }

    private static boolean validPort(String port) {
        if (port.isEmpty() || port.length() > 5) {
            return false;
        }
        for (int i = 0; i < port.length(); i++) {
            char c = port.charAt(i);
            if (c < '0' || c > '9') {
                return false;
            }
        }
        int value = Integer.parseInt(port);
        return value >= 1 && value <= 65535;
    }

    private static boolean validHostname(String host) {
        if (host.isEmpty() || utf8Len(host) > 253) {
            return false;
        }
        if (host.startsWith(".") || host.endsWith(".") || host.contains("..")) {
            return false;
        }
        for (int i = 0; i < host.length(); i++) {
            char c = host.charAt(i);
            boolean allowed = (c >= 'a' && c <= 'z') || (c >= 'A' && c <= 'Z')
                    || (c >= '0' && c <= '9') || c == '-' || c == '.';
            if (!allowed) {
                return false;
            }
        }
        return true;
    }

    // ---------------------------------------------------------------- helpers

    private static boolean wantsHelp(String[] raw) {
        for (int i = 1; i < raw.length; i++) {
            if (raw[i].equals("--help") || raw[i].equals("-h")) {
                return true;
            }
        }
        return false;
    }

    private static int utf8Len(String s) {
        return s.getBytes(StandardCharsets.UTF_8).length;
    }

    private static boolean hasControl(String s) {
        for (int i = 0; i < s.length(); i++) {
            if (Character.isISOControl(s.charAt(i))) {
                return true;
            }
        }
        return false;
    }

    private static String hex(byte[] bytes) {
        StringBuilder sb = new StringBuilder(bytes.length * 2);
        for (byte b : bytes) {
            sb.append(String.format("%02x", b & 0xff));
        }
        return sb.toString();
    }

    private static String jsonEscape(String s) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            switch (c) {
                case '"' -> sb.append("\\\"");
                case '\\' -> sb.append("\\\\");
                case '\b' -> sb.append("\\b");
                case '\f' -> sb.append("\\f");
                case '\n' -> sb.append("\\n");
                case '\r' -> sb.append("\\r");
                case '\t' -> sb.append("\\t");
                default -> {
                    if (c < 0x20) {
                        sb.append(String.format("\\u%04x", (int) c));
                    } else {
                        sb.append(c);
                    }
                }
            }
        }
        return sb.toString();
    }

    private static String quote(String s) {
        if (s.isEmpty()) {
            return "\"\"";
        }
        for (int i = 0; i < s.length(); i++) {
            if (Character.isWhitespace(s.charAt(i))) {
                return "\"" + s + "\"";
            }
        }
        return s;
    }

    private static final class Args {
        private final String[] raw;
        private final Set<String> allowedSingle;
        private final Set<String> allowedMulti;
        private final Map<String, String> single = new HashMap<>();
        private final Map<String, List<String>> multi = new HashMap<>();

        Args(String[] raw, Set<String> allowedSingle, Set<String> allowedMulti) {
            this.raw = raw;
            this.allowedSingle = allowedSingle;
            this.allowedMulti = allowedMulti;
        }

        void parse() {
            int i = 1;
            while (i < raw.length) {
                String key = raw[i++];
                if (!allowedSingle.contains(key) && !allowedMulti.contains(key)) {
                    throw new UsageException("unknown option `" + key + "`");
                }
                if (i >= raw.length) {
                    throw new UsageException("option " + key + " needs a value");
                }
                String value = raw[i++];
                if (allowedSingle.contains(key)) {
                    if (single.containsKey(key)) {
                        throw new UsageException("option " + key + " was given more than once");
                    }
                    single.put(key, value);
                } else {
                    multi.computeIfAbsent(key, k -> new ArrayList<>()).add(value);
                }
            }
        }

        String req(String key) {
            String value = single.get(key);
            if (value == null) {
                throw new UsageException("missing required option " + key);
            }
            return value;
        }

        String opt(String key, String fallback) {
            return single.getOrDefault(key, fallback);
        }

        List<String> all(String key) {
            return multi.getOrDefault(key, List.of());
        }
    }

    private static final class UsageException extends RuntimeException {
        UsageException(String message) {
            super(message);
        }
    }

    private static final class Failure extends RuntimeException {
        Failure(String message) {
            super(message);
        }
    }
}
