package app.helixgram.archive;

import java.io.BufferedInputStream;
import java.io.ByteArrayOutputStream;
import java.io.Closeable;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.zip.Deflater;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import javax.crypto.Cipher;
import javax.crypto.Mac;
import javax.crypto.SecretKeyFactory;
import javax.crypto.spec.PBEKeySpec;
import javax.crypto.spec.SecretKeySpec;

/**
 * Streaming ZIP writer supporting standard unencrypted ZIP and WinZip AES-256 (AE-2) encryption.
 */
public final class EncryptedZipWriter implements Closeable {

    private static final int AES_SALT_LEN = 16;
    private static final int AES_KEY_LEN = 32;
    private static final int HMAC_KEY_LEN = 32;
    private static final int PW_VERIFY_LEN = 2;
    private static final int AUTH_CODE_LEN = 10;
    private static final int PBKDF2_ITERATIONS = 1000;
    private static final int BUFFER_SIZE = 32 * 1024;
    private static final int IN_MEMORY_THRESHOLD = 2 * 1024 * 1024;

    private final OutputStream rawOut;
    private final ZipOutputStream plainZip;
    private final char[] passwordChars;
    private final SecureRandom secureRandom;
    private final List<CentralDirEntry> centralDir;
    private final Set<String> usedNames = new HashSet<>();

    private long bytesWritten = 0L;
    private boolean closed = false;

    public EncryptedZipWriter(OutputStream out, String password) throws IOException {
        if (out == null) {
            throw new IllegalArgumentException("OutputStream must not be null");
        }
        this.rawOut = out;
        if (password == null || password.isEmpty()) {
            this.plainZip = new ZipOutputStream(out);
            this.passwordChars = null;
            this.secureRandom = null;
            this.centralDir = null;
        } else {
            this.plainZip = null;
            this.passwordChars = password.toCharArray();
            this.secureRandom = new SecureRandom();
            this.centralDir = new ArrayList<>();
        }
    }

    public void writeEntry(String entryName, byte[] data) throws IOException {
        ensureOpen();
        String uniqueName = ensureUniqueName(normalizeEntryName(entryName));
        byte[] safeData = data != null ? data : new byte[0];

        if (plainZip != null) {
            ZipEntry entry = new ZipEntry(uniqueName);
            plainZip.putNextEntry(entry);
            plainZip.write(safeData);
            plainZip.closeEntry();
            return;
        }

        writeEncryptedBytes(uniqueName, safeData, System.currentTimeMillis());
    }

    public void writeFileEntry(String entryName, File file) throws IOException {
        ensureOpen();
        if (file == null || !file.isFile()) {
            return;
        }
        String uniqueName = ensureUniqueName(normalizeEntryName(entryName));

        if (plainZip != null) {
            ZipEntry entry = new ZipEntry(uniqueName);
            entry.setTime(file.lastModified());
            plainZip.putNextEntry(entry);
            byte[] buf = new byte[BUFFER_SIZE];
            try (InputStream in = new BufferedInputStream(new FileInputStream(file), BUFFER_SIZE)) {
                int read;
                while ((read = in.read(buf)) != -1) {
                    plainZip.write(buf, 0, read);
                }
            }
            plainZip.closeEntry();
            return;
        }

        if (file.length() <= IN_MEMORY_THRESHOLD) {
            byte[] data = readAllBytes(file);
            writeEncryptedBytes(uniqueName, data, file.lastModified());
        } else {
            writeEncryptedLargeFile(uniqueName, file);
        }
    }

    @Override
    public void close() throws IOException {
        if (closed) {
            return;
        }
        closed = true;
        if (plainZip != null) {
            plainZip.close();
            return;
        }

        long cdOffset = bytesWritten;
        for (CentralDirEntry entry : centralDir) {
            writeCentralDirHeader(entry);
        }
        long cdSize = bytesWritten - cdOffset;
        writeEndOfCentralDir(centralDir.size(), cdSize, cdOffset);
        rawOut.flush();
        rawOut.close();
    }

    private void ensureOpen() throws IOException {
        if (closed) {
            throw new IOException("EncryptedZipWriter is already closed");
        }
    }

    private String normalizeEntryName(String name) {
        if (name == null || name.isEmpty()) {
            return "entry";
        }
        String normalized = name.replace('\\', '/');
        while (normalized.startsWith("/")) {
            normalized = normalized.substring(1);
        }
        return normalized.isEmpty() ? "entry" : normalized;
    }

    private String ensureUniqueName(String name) {
        if (usedNames.add(name)) {
            return name;
        }
        int dot = name.lastIndexOf('.');
        int slash = name.lastIndexOf('/');
        String base = (dot > slash) ? name.substring(0, dot) : name;
        String ext = (dot > slash) ? name.substring(dot) : "";
        int index = 2;
        while (true) {
            String candidate = base + "_" + index + ext;
            if (usedNames.add(candidate)) {
                return candidate;
            }
            index++;
        }
    }

    private void writeEncryptedBytes(String entryName, byte[] plaintext, long modTimeMillis) throws IOException {
        AesContext aes = initAesContext();
        ByteArrayOutputStream encryptedPayload = new ByteArrayOutputStream(Math.max(64, plaintext.length / 2));

        Deflater deflater = new Deflater(Deflater.DEFAULT_COMPRESSION, true);
        try {
            deflater.setInput(plaintext);
            deflater.finish();
            byte[] deflateBuf = new byte[BUFFER_SIZE];
            while (!deflater.finished()) {
                int n = deflater.deflate(deflateBuf);
                if (n > 0) {
                    aes.encryptAndAuth(deflateBuf, 0, n, encryptedPayload);
                } else if (deflater.needsInput()) {
                    break;
                }
            }
        } finally {
            deflater.end();
        }

        byte[] payloadBytes = encryptedPayload.toByteArray();
        byte[] authCode = aes.finishAuth();

        long uncompressedSize = plaintext.length;
        long compressedSize = AES_SALT_LEN + PW_VERIFY_LEN + (long) payloadBytes.length + AUTH_CODE_LEN;

        CentralDirEntry cd = buildAndWriteLocalHeader(entryName, compressedSize, uncompressedSize, modTimeMillis);
        writeRaw(aes.salt);
        writeRaw(aes.pwVerify);
        writeRaw(payloadBytes);
        writeRaw(authCode);
        centralDir.add(cd);
    }

    private void writeEncryptedLargeFile(String entryName, File sourceFile) throws IOException {
        AesContext aes = initAesContext();
        File tempEncrypted = File.createTempFile("hxzip_", ".tmp");
        long uncompressedSize = 0L;
        long encryptedPayloadLen = 0L;

        Deflater deflater = new Deflater(Deflater.DEFAULT_COMPRESSION, true);
        try (InputStream in = new BufferedInputStream(new FileInputStream(sourceFile), BUFFER_SIZE);
             OutputStream tempOut = new FileOutputStream(tempEncrypted)) {
            byte[] inBuf = new byte[BUFFER_SIZE];
            byte[] deflateBuf = new byte[BUFFER_SIZE];
            int read;
            while ((read = in.read(inBuf)) != -1) {
                uncompressedSize += read;
                deflater.setInput(inBuf, 0, read);
                while (!deflater.needsInput()) {
                    int n = deflater.deflate(deflateBuf);
                    if (n > 0) {
                        aes.encryptAndAuth(deflateBuf, 0, n, tempOut);
                        encryptedPayloadLen += n;
                    } else {
                        break;
                    }
                }
            }
            deflater.finish();
            while (!deflater.finished()) {
                int n = deflater.deflate(deflateBuf);
                if (n > 0) {
                    aes.encryptAndAuth(deflateBuf, 0, n, tempOut);
                    encryptedPayloadLen += n;
                } else {
                    break;
                }
            }
        } finally {
            deflater.end();
        }

        try {
            byte[] authCode = aes.finishAuth();
            long compressedSize = AES_SALT_LEN + PW_VERIFY_LEN + encryptedPayloadLen + AUTH_CODE_LEN;

            CentralDirEntry cd = buildAndWriteLocalHeader(entryName, compressedSize, uncompressedSize, sourceFile.lastModified());
            writeRaw(aes.salt);
            writeRaw(aes.pwVerify);

            byte[] copyBuf = new byte[BUFFER_SIZE];
            try (InputStream tempIn = new BufferedInputStream(new FileInputStream(tempEncrypted), BUFFER_SIZE)) {
                int n;
                while ((n = tempIn.read(copyBuf)) != -1) {
                    writeRaw(copyBuf, 0, n);
                }
            }
            writeRaw(authCode);
            centralDir.add(cd);
        } finally {
            //noinspection ResultOfMethodCallIgnored
            tempEncrypted.delete();
        }
    }

    private AesContext initAesContext() throws IOException {
        try {
            byte[] salt = new byte[AES_SALT_LEN];
            secureRandom.nextBytes(salt);

            SecretKeyFactory factory = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA1");
            PBEKeySpec spec = new PBEKeySpec(passwordChars, salt, PBKDF2_ITERATIONS, (AES_KEY_LEN + HMAC_KEY_LEN + PW_VERIFY_LEN) * 8);
            byte[] derived = factory.generateSecret(spec).getEncoded();

            byte[] aesKey = new byte[AES_KEY_LEN];
            byte[] hmacKey = new byte[HMAC_KEY_LEN];
            byte[] pwVerify = new byte[PW_VERIFY_LEN];
            System.arraycopy(derived, 0, aesKey, 0, AES_KEY_LEN);
            System.arraycopy(derived, AES_KEY_LEN, hmacKey, 0, HMAC_KEY_LEN);
            System.arraycopy(derived, AES_KEY_LEN + HMAC_KEY_LEN, pwVerify, 0, PW_VERIFY_LEN);

            Cipher cipher = Cipher.getInstance("AES/ECB/NoPadding");
            cipher.init(Cipher.ENCRYPT_MODE, new SecretKeySpec(aesKey, "AES"));

            Mac mac = Mac.getInstance("HmacSHA1");
            mac.init(new SecretKeySpec(hmacKey, "HmacSHA1"));

            return new AesContext(salt, pwVerify, cipher, mac);
        } catch (GeneralSecurityException e) {
            throw new IOException("Failed to initialize AES-256 ZIP encryption", e);
        }
    }

    private CentralDirEntry buildAndWriteLocalHeader(String entryName, long compressedSize, long uncompressedSize, long modTimeMillis) throws IOException {
        byte[] nameBytes = entryName.getBytes(StandardCharsets.UTF_8);
        int flags = isPureAscii(nameBytes) ? 0x0001 : 0x0801;
        int dosTime = toDosTime(modTimeMillis);
        int dosDate = toDosDate(modTimeMillis);
        byte[] extra = buildAesExtraField();
        long localHeaderOffset = bytesWritten;

        writeInt32LE(0x04034B50); // Local File Header signature
        writeInt16LE(51);         // Version needed to extract (5.1 for WinZip AES)
        writeInt16LE(flags);      // General purpose bit flag (bit 0 = encrypted, optional bit 11 = UTF-8)
        writeInt16LE(99);         // Compression method 99 = AE-x encrypted
        writeInt16LE(dosTime);    // Last mod file time
        writeInt16LE(dosDate);    // Last mod file date
        writeInt32LE(0);          // CRC-32 must be 0 for AE-2
        writeInt32LE((int) compressedSize);
        writeInt32LE((int) uncompressedSize);
        writeInt16LE(nameBytes.length);
        writeInt16LE(extra.length);
        writeRaw(nameBytes);
        writeRaw(extra);

        return new CentralDirEntry(nameBytes, flags, dosTime, dosDate, compressedSize, uncompressedSize, localHeaderOffset, extra);
    }

    private void writeCentralDirHeader(CentralDirEntry entry) throws IOException {
        writeInt32LE(0x02014B50); // Central Directory File Header signature
        writeInt16LE(51);         // Version made by
        writeInt16LE(51);         // Version needed to extract
        writeInt16LE(entry.flags);
        writeInt16LE(99);         // Compression method 99 = AE-x encrypted
        writeInt16LE(entry.dosTime);
        writeInt16LE(entry.dosDate);
        writeInt32LE(0);          // CRC-32 must be 0 for AE-2
        writeInt32LE((int) entry.compressedSize);
        writeInt32LE((int) entry.uncompressedSize);
        writeInt16LE(entry.nameBytes.length);
        writeInt16LE(entry.extra.length);
        writeInt16LE(0);          // File comment length
        writeInt16LE(0);          // Disk number start
        writeInt16LE(0);          // Internal file attributes
        writeInt32LE(0);          // External file attributes
        writeInt32LE((int) entry.localHeaderOffset);
        writeRaw(entry.nameBytes);
        writeRaw(entry.extra);
    }

    private void writeEndOfCentralDir(int entryCount, long cdSize, long cdOffset) throws IOException {
        writeInt32LE(0x06054B50); // EOCD signature
        writeInt16LE(0);          // Number of this disk
        writeInt16LE(0);          // Disk where central directory starts
        writeInt16LE(entryCount); // Entries on this disk
        writeInt16LE(entryCount); // Total entries
        writeInt32LE((int) cdSize);
        writeInt32LE((int) cdOffset);
        writeInt16LE(0);          // Comment length
    }

    private byte[] buildAesExtraField() {
        // 0x9901 (2B), size=7 (2B), AE-2 version=2 (2B), vendor="AE" (2B), strength=3 (1B), actualMethod=8 DEFLATE (2B)
        return new byte[]{
                0x01, (byte) 0x99,
                0x07, 0x00,
                0x02, 0x00,
                'A', 'E',
                0x03,
                0x08, 0x00
        };
    }

    private static boolean isPureAscii(byte[] bytes) {
        for (byte b : bytes) {
            if ((b & 0x80) != 0) {
                return false;
            }
        }
        return true;
    }

    private static int toDosTime(long timeMillis) {
        Calendar cal = Calendar.getInstance();
        cal.setTimeInMillis(timeMillis > 0 ? timeMillis : System.currentTimeMillis());
        int hour = cal.get(Calendar.HOUR_OF_DAY);
        int minute = cal.get(Calendar.MINUTE);
        int second = cal.get(Calendar.SECOND) / 2;
        return (hour << 11) | (minute << 5) | second;
    }

    private static int toDosDate(long timeMillis) {
        Calendar cal = Calendar.getInstance();
        cal.setTimeInMillis(timeMillis > 0 ? timeMillis : System.currentTimeMillis());
        int year = Math.max(1980, cal.get(Calendar.YEAR)) - 1980;
        int month = cal.get(Calendar.MONTH) + 1;
        int day = cal.get(Calendar.DAY_OF_MONTH);
        return (year << 9) | (month << 5) | day;
    }

    private static byte[] readAllBytes(File file) throws IOException {
        int len = (int) file.length();
        ByteArrayOutputStream baos = new ByteArrayOutputStream(Math.max(len, 64));
        byte[] buf = new byte[BUFFER_SIZE];
        try (InputStream in = new FileInputStream(file)) {
            int n;
            while ((n = in.read(buf)) != -1) {
                baos.write(buf, 0, n);
            }
        }
        return baos.toByteArray();
    }

    private void writeInt16LE(int value) throws IOException {
        rawOut.write(value & 0xFF);
        rawOut.write((value >>> 8) & 0xFF);
        bytesWritten += 2;
    }

    private void writeInt32LE(int value) throws IOException {
        rawOut.write(value & 0xFF);
        rawOut.write((value >>> 8) & 0xFF);
        rawOut.write((value >>> 16) & 0xFF);
        rawOut.write((value >>> 24) & 0xFF);
        bytesWritten += 4;
    }

    private void writeRaw(byte[] data) throws IOException {
        rawOut.write(data);
        bytesWritten += data.length;
    }

    private void writeRaw(byte[] data, int off, int len) throws IOException {
        rawOut.write(data, off, len);
        bytesWritten += len;
    }

    private static final class CentralDirEntry {
        final byte[] nameBytes;
        final int flags;
        final int dosTime;
        final int dosDate;
        final long compressedSize;
        final long uncompressedSize;
        final long localHeaderOffset;
        final byte[] extra;

        CentralDirEntry(byte[] nameBytes, int flags, int dosTime, int dosDate, long compressedSize, long uncompressedSize, long localHeaderOffset, byte[] extra) {
            this.nameBytes = nameBytes;
            this.flags = flags;
            this.dosTime = dosTime;
            this.dosDate = dosDate;
            this.compressedSize = compressedSize;
            this.uncompressedSize = uncompressedSize;
            this.localHeaderOffset = localHeaderOffset;
            this.extra = extra;
        }
    }

    private static final class AesContext {
        final byte[] salt;
        final byte[] pwVerify;
        final Cipher cipher;
        final Mac mac;
        final byte[] counter = new byte[16];
        final byte[] keystream = new byte[16];
        int keystreamPos = 16;

        AesContext(byte[] salt, byte[] pwVerify, Cipher cipher, Mac mac) {
            this.salt = salt;
            this.pwVerify = pwVerify;
            this.cipher = cipher;
            this.mac = mac;
            // WinZip AE-2 little-endian 16-byte counter starts at 1
            this.counter[0] = 1;
        }

        void encryptAndAuth(byte[] input, int offset, int len, OutputStream out) throws IOException {
            byte[] encrypted = new byte[len];
            try {
                for (int i = 0; i < len; i++) {
                    if (keystreamPos >= 16) {
                        cipher.doFinal(counter, 0, 16, keystream, 0);
                        incrementCounterLE();
                        keystreamPos = 0;
                    }
                    encrypted[i] = (byte) (input[offset + i] ^ keystream[keystreamPos++]);
                }
            } catch (GeneralSecurityException e) {
                throw new IOException("AES encryption failed", e);
            }
            mac.update(encrypted, 0, len);
            out.write(encrypted, 0, len);
        }

        byte[] finishAuth() {
            byte[] fullMac = mac.doFinal();
            byte[] authCode = new byte[AUTH_CODE_LEN];
            System.arraycopy(fullMac, 0, authCode, 0, AUTH_CODE_LEN);
            return authCode;
        }

        private void incrementCounterLE() {
            for (int i = 0; i < 16; i++) {
                if (++counter[i] != 0) {
                    break;
                }
            }
        }
    }
}
