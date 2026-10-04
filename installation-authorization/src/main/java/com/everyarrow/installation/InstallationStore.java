package com.everyarrow.installation;

import com.google.gson.JsonObject;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.nio.file.attribute.*;
import java.security.*;
import java.security.spec.*;
import java.util.*;
import java.util.function.Function;

/** One atomic private state file. Lock also serializes sibling worker processes. */
final class InstallationStore {
    private static final Object JVM_LOCK = new Object();
    private final Path directory;
    private final String existingId;
    InstallationStore(Path directory, String existingId) {
        this.directory = directory == null ? null : directory.toAbsolutePath().normalize();
        this.existingId = existingId;
    }
    <T> T update(Function<JsonObject, T> operation) {
        if (directory == null) throw new AuthorizationException("INSTALLATION_STORAGE_NOT_CONFIGURED");
        synchronized (JVM_LOCK) {
            try {
                for (Path p = directory; p != null; p = p.getParent())
                    if (Files.isSymbolicLink(p)) throw new AuthorizationException("UNSAFE_INSTALLATION_PATH");
                Files.createDirectories(directory); restrict(directory, true);
                Path lockPath = directory.resolve("installation.lock");
                if (Files.isSymbolicLink(lockPath)) throw new AuthorizationException("UNSAFE_INSTALLATION_PATH");
                try (FileChannel channel = FileChannel.open(lockPath, StandardOpenOption.CREATE, StandardOpenOption.WRITE, LinkOption.NOFOLLOW_LINKS);
                     var lock = channel.tryLock()) {
                    if (lock == null) throw new AuthorizationException("INSTALLATION_STATE_BUSY");
                    restrict(lockPath, false);
                    Path statePath = directory.resolve("installation-state.json");
                    JsonObject state;
                    if (Files.exists(statePath, LinkOption.NOFOLLOW_LINKS)) {
                        if (!Files.isRegularFile(statePath, LinkOption.NOFOLLOW_LINKS) || Files.size(statePath) > 131072)
                            throw new AuthorizationException("INSTALLATION_STATE_CORRUPT");
                        restrict(statePath, false);
                        state = TokenJson.object(Files.readString(statePath));
                        validateIdentity(state);
                    } else { state = createIdentity(); write(statePath, state); }
                    T result = operation.apply(state);
                    write(statePath, state);
                    return result;
                }
            } catch (AuthorizationException ex) { throw ex; }
            catch (Exception ex) { throw new AuthorizationException("INSTALLATION_STORAGE_UNAVAILABLE"); }
        }
    }
    private JsonObject createIdentity() throws GeneralSecurityException {
        KeyPair pair = KeyPairGenerator.getInstance("Ed25519").generateKeyPair();
        JsonObject state = new JsonObject(); state.addProperty("version", 1);
        state.addProperty("installationId", existingId == null || existingId.isBlank() ? UUID.randomUUID().toString() : existingId);
        state.addProperty("publicKey", Base64.getEncoder().encodeToString(pair.getPublic().getEncoded()));
        state.addProperty("privateKey", Base64.getEncoder().encodeToString(pair.getPrivate().getEncoded()));
        state.addProperty("sequence", 0); state.addProperty("deactivated", false);
        return state;
    }
    private void validateIdentity(JsonObject state) throws GeneralSecurityException {
        if (TokenJson.number(state, "version") != 1 || TokenJson.number(state, "sequence") < 0) throw new AuthorizationException("INSTALLATION_STATE_CORRUPT");
        String id = TokenJson.text(state, "installationId");
        if (existingId != null && !existingId.isBlank() && !existingId.equals(id)) throw new AuthorizationException("CONFIGURED_INSTALLATION_MISMATCH");
        byte[] challenge = "EveryArrow identity consistency".getBytes(StandardCharsets.US_ASCII);
        Signature verifier = Signature.getInstance("Ed25519");
        verifier.initVerify(publicKey(state)); verifier.update(challenge);
        if (!verifier.verify(sign(state, challenge))) throw new AuthorizationException("INSTALLATION_KEY_MISMATCH");
        if (TokenJson.number(state, "sequence") > 0 && !state.has("token")) throw new AuthorizationException("INSTALLATION_STATE_CORRUPT");
    }
    static PublicKey publicKey(JsonObject state) throws GeneralSecurityException {
        return KeyFactory.getInstance("Ed25519").generatePublic(new X509EncodedKeySpec(Base64.getDecoder().decode(TokenJson.text(state, "publicKey"))));
    }
    static byte[] sign(JsonObject state, byte[] data) {
        try {
            PrivateKey key = KeyFactory.getInstance("Ed25519").generatePrivate(new PKCS8EncodedKeySpec(Base64.getDecoder().decode(TokenJson.text(state, "privateKey"))));
            Signature signer = Signature.getInstance("Ed25519"); signer.initSign(key); signer.update(data); return signer.sign();
        } catch (Exception ex) { throw new AuthorizationException("INSTALLATION_KEY_UNAVAILABLE"); }
    }
    static String fingerprint(JsonObject state) {
        try { return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(publicKey(state).getEncoded())); }
        catch (Exception ex) { throw new AuthorizationException("INSTALLATION_KEY_UNAVAILABLE"); }
    }
    private void write(Path target, JsonObject state) throws java.io.IOException {
        Path temp = Files.createTempFile(directory, "installation-", ".tmp");
        try {
            restrict(temp, false);
            byte[] bytes = state.toString().getBytes(StandardCharsets.UTF_8);
            if (bytes.length > 65536) throw new AuthorizationException("INSTALLATION_STATE_TOO_LARGE");
            try (FileChannel out = FileChannel.open(temp, StandardOpenOption.WRITE, StandardOpenOption.TRUNCATE_EXISTING)) {
                ByteBuffer buffer = ByteBuffer.wrap(bytes); while (buffer.hasRemaining()) out.write(buffer); out.force(true);
            }
            // Do not fall back to a non-atomic overwrite of keys and replay state.
            Files.move(temp, target, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
        } finally { Files.deleteIfExists(temp); }
    }
    private static void restrict(Path path, boolean directory) throws java.io.IOException {
        if (Files.getFileAttributeView(path, PosixFileAttributeView.class) != null) {
            Files.setPosixFilePermissions(path, PosixFilePermissions.fromString(directory ? "rwx------" : "rw-------"));
        } else {
            AclFileAttributeView acl = Files.getFileAttributeView(path, AclFileAttributeView.class);
            if (acl == null) throw new AuthorizationException("PRIVATE_STORAGE_PERMISSIONS_UNSUPPORTED");
            var entry = AclEntry.newBuilder().setType(AclEntryType.ALLOW).setPrincipal(Files.getOwner(path))
                    .setPermissions(EnumSet.allOf(AclEntryPermission.class));
            if (directory) entry.setFlags(AclEntryFlag.DIRECTORY_INHERIT, AclEntryFlag.FILE_INHERIT);
            acl.setAcl(List.of(entry.build()));
        }
    }
}
