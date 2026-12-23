package app.helixgram.archive;

import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.EOFException;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.RandomAccessFile;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.List;
import java.util.zip.DataFormatException;
import java.util.zip.Inflater;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

import javax.crypto.Cipher;
import javax.crypto.Mac;
import javax.crypto.SecretKeyFactory;
import javax.crypto.spec.PBEKeySpec;
import javax.crypto.spec.SecretKeySpec;

/**
 * Reader for extracting standard ZIP (STORED/DEFLATE) and WinZip AES-256 (AE-2) archives.
 */
public final class EncryptedZipReader {

    private static final int BUFFER_SIZE = 32 * 1024;
    private static final int PW_VERIFY_LEN = 2;
    private static final int AUTH_CODE_LEN = 10;
    private static final int PBKDF2_ITERATIONS = 1000;

    private static final int SIG_LOCAL_FILE_HEADER = 0x04034B50;
    private static final int SIG_CENTRAL_DIR_HEADER = 0x02014B50;
    private static final int SIG_EOCD = 0x06054B50;

    private static final int FLAG_ENCRYPTED = 0x0001;
    private static final int FLAG_UTF8 = 0x0800;
    private static final int METHOD_STORED = 0;
    private static final int METHOD_DEFLATE = 8;
    private static final int METHOD_AES = 99;
    private static final int EXTRA_AES_ID = 0x9901;

    private EncryptedZipReader() {
    }

    public static final class WrongPasswordException extends IOException {
        public WrongPasswordException(String message) {
            super(message);
        }
    }

    public static boolean isEncrypted(File zipFile) {
        if (zipFile == null || !zipFile.isFile()) {
            return false;
        }
        try (RandomAccessFile raf = new RandomAccessFile(zipFile, "r")) {
            List<CdEntry> entries = readCentralDirectory(raf);
            for (CdEntry entry : entries) {
                if ((entry.flags & FLAG_ENCRYPTED) != 0 || entry.method == METHOD_AES) {
                    return true;
                }
            }
            return false;
        } catch (IOException ignored) {
            return false;
        }
    }

    public static void extractAll(File zipFile, File destDir, char[] password) throws IOException {
        if (zipFile == null || !zipFile.isFile()) {
            throw new IOException("Archive file does not exist");
        }
        if (destDir == null) {
            throw new IOException("Destination directory must not be null");
        }
        if (!destDir.exists() && !destDir.mkdirs()) {
            throw new IOException("Failed to create destination directory");
        }
        String destCanonical = destDir.getCanonicalPath();
        String destPrefix = destCanonical.endsWith(File.separator) ? destCanonical : (destCanonical + File.separator);

        if (!isEncrypted(zipFile)) {
            extractPlainZip(zipFile, destDir, destCanonical, destPrefix);
            return;
        }

        if (password == null || password.length == 0) {
            throw new WrongPasswordException("Password required");
        }

        try (RandomAccessFile raf = new RandomAccessFile(zipFile, "r")) {
            List<CdEntry> entries = readCentralDirectory(raf);
            for (CdEntry entry : entries) {
                String safeName = sanitizeRelativeEntryName(entry.name);
                if (safeName.isEmpty()) {
                    continue;
                }
                File outFile = resolveZipSlipSafe(destDir, destCanonical, destPrefix, safeName);
                if (entry.name.endsWith("/") || entry.name.endsWith("\\")) {
                    if (!outFile.exists() && !outFile.mkdirs()) {
                        throw new IOException("Failed to create directory: " + outFile.getAbsolutePath());
                    }
                    continue;
                }
                File parent = outFile.getParentFile();
                if (parent != null && !parent.exists() && !parent.mkdirs()) {
                    throw new IOException("Failed to create parent directory");
                }

                if (entry.method == METHOD_AES) {
                    extractAesEntry(raf, entry, outFile, password);
                } else if ((entry.flags & FLAG_ENCRYPTED) != 0) {
                    throw new IOException("Unsupported legacy ZIP encryption for entry: " + safeName);
                } else {
                    extractPlainEntryFromRaf(raf, entry, outFile);
                }
            }
        }
    }

    private static void extractPlainZip(File zipFile, File destDir, String destCanonical, String destPrefix) throws IOException {
        byte[] buffer = new byte[BUFFER_SIZE];
        try (ZipInputStream zis = new ZipInputStream(new BufferedInputStream(new FileInputStream(zipFile), BUFFER_SIZE))) {
            ZipEntry entry;
            while ((entry = zis.getNextEntry()) != null) {
                String safeName = sanitizeRelativeEntryName(entry.getName());
                if (safeName.isEmpty()) {
                    zis.closeEntry();
                    continue;
                }
                File outFile = resolveZipSlipSafe(destDir, destCanonical, destPrefix, safeName);
                if (entry.isDirectory()) {
                    if (!outFile.exists() && !outFile.mkdirs()) {
                        throw new IOException("Failed to create directory");
                    }
                } else {
                    File parent = outFile.getParentFile();
                    if (parent != null && !parent.exists() && !parent.mkdirs()) {
                        throw new IOException("Failed to create parent directory");
                    }
                    try (OutputStream out = new BufferedOutputStream(new FileOutputStream(outFile), BUFFER_SIZE)) {
                        int read;
                        while ((read = zis.read(buffer)) != -1) {
                            out.write(buffer, 0, read);
                        }
                    }
                }
                zis.closeEntry();
            }
        }
    }

    private static void extractPlainEntryFromRaf(RandomAccessFile raf, CdEntry entry, File outFile) throws IOException {
        long dataOffset = resolveDataOffset(raf, entry.localHeaderOffset);
        raf.seek(dataOffset);
        long remaining = entry.compressedSize;
        byte[] buf = new byte[BUFFER_SIZE];

        if (entry.method == METHOD_STORED) {
            try (OutputStream out = new BufferedOutputStream(new FileOutputStream(outFile), BUFFER_SIZE)) {
                while (remaining > 0) {
                    int toRead = (int) Math.min(buf.length, remaining);
                    int n = raf.read(buf, 0, toRead);
                    if (n <= 0) {
                        throw new EOFException("Unexpected EOF reading stored entry");
                    }
                    out.write(buf, 0, n);
                    remaining -= n;
                }
            }
        } else if (entry.method == METHOD_DEFLATE) {
            Inflater inflater = new Inflater(true);
            byte[] outBuf = new byte[BUFFER_SIZE];
            try (OutputStream out = new BufferedOutputStream(new FileOutputStream(outFile), BUFFER_SIZE)) {
                while (remaining > 0) {
                    int toRead = (int) Math.min(buf.length, remaining);
                    int n = raf.read(buf, 0, toRead);
                    if (n <= 0) {
                        throw new EOFException("Unexpected EOF reading deflated entry");
                    }
                    remaining -= n;
                    inflater.setInput(buf, 0, n);
                    inflateToStream(inflater, outBuf, out);
                }
                while (!inflater.finished()) {
                    int count = inflater.inflate(outBuf);
                    if (count > 0) {
                        out.write(outBuf, 0, count);
                    } else if (inflater.needsInput()) {
                        break;
                    }
                }
            } catch (DataFormatException e) {
                throw new IOException("Corrupted DEFLATE stream", e);
            } finally {
                inflater.end();
            }
        } else {
            throw new IOException("Unsupported compression method: " + entry.method);
        }
    }

    private static void extractAesEntry(RandomAccessFile raf, CdEntry entry, File outFile, char[] password) throws IOException {
        AesExtraInfo aesInfo = parseAesExtraField(entry.extra);
        if (aesInfo == null) {
            aesInfo = readLocalAesExtraField(raf, entry.localHeaderOffset);
        }
        int strength = aesInfo != null ? aesInfo.strength : 3;
        int actualMethod = aesInfo != null ? aesInfo.actualMethod : METHOD_DEFLATE;

        int keyLen;
        int saltLen;
        if (strength == 1) {
            keyLen = 16;
            saltLen = 8;
        } else if (strength == 2) {
            keyLen = 24;
            saltLen = 12;
        } else {
            keyLen = 32;
            saltLen = 16;
        }

        long minOverhead = saltLen + PW_VERIFY_LEN + AUTH_CODE_LEN;
        if (entry.compressedSize < minOverhead) {
            throw new IOException("Invalid encrypted ZIP entry size");
        }

        long dataOffset = resolveDataOffset(raf, entry.localHeaderOffset);
        raf.seek(dataOffset);

        byte[] salt = new byte[saltLen];
        raf.readFully(salt);

        byte[] pwVerifyFile = new byte[PW_VERIFY_LEN];
        raf.readFully(pwVerifyFile);

        Cipher cipher;
        Mac mac;
        try {
            SecretKeyFactory factory = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA1");
            PBEKeySpec spec = new PBEKeySpec(password, salt, PBKDF2_ITERATIONS, (keyLen + keyLen + PW_VERIFY_LEN) * 8);
            byte[] derived = factory.generateSecret(spec).getEncoded();

            byte[] aesKey = new byte[keyLen];
            byte[] hmacKey = new byte[keyLen];
            byte[] expectedPwVerify = new byte[PW_VERIFY_LEN];
            System.arraycopy(derived, 0, aesKey, 0, keyLen);
            System.arraycopy(derived, keyLen, hmacKey, 0, keyLen);
            System.arraycopy(derived, keyLen + keyLen, expectedPwVerify, 0, PW_VERIFY_LEN);

            if (!MessageDigest.isEqual(pwVerifyFile, expectedPwVerify)) {
                throw new WrongPasswordException("Incorrect ZIP password");
            }

            cipher = Cipher.getInstance("AES/ECB/NoPadding");
            cipher.init(Cipher.ENCRYPT_MODE, new SecretKeySpec(aesKey, "AES"));

            mac = Mac.getInstance("HmacSHA1");
            mac.init(new SecretKeySpec(hmacKey, "HmacSHA1"));
        } catch (WrongPasswordException wpe) {
            throw wpe;
        } catch (GeneralSecurityException e) {
            throw new IOException("Failed to initialize AES decryption", e);
        }

        long payloadRemaining = entry.compressedSize - minOverhead;
        byte[] counter = new byte[16];
        counter[0] = 1; // WinZip AE-2 little-endian 16-byte counter starts at 1
        byte[] keystream = new byte[16];
        int keystreamPos = 16;

        byte[] inBuf = new byte[BUFFER_SIZE];
        byte[] decBuf = new byte[BUFFER_SIZE];
        byte[] inflateBuf = new byte[BUFFER_SIZE];

        Inflater inflater = actualMethod == METHOD_DEFLATE ? new Inflater(true) : null;
        boolean completed = false;
        try (OutputStream out = new BufferedOutputStream(new FileOutputStream(outFile), BUFFER_SIZE)) {
            while (payloadRemaining > 0) {
                int toRead = (int) Math.min(inBuf.length, payloadRemaining);
                int n = raf.read(inBuf, 0, toRead);
                if (n <= 0) {
                    throw new EOFException("Unexpected EOF in AES payload");
                }
                payloadRemaining -= n;
                mac.update(inBuf, 0, n);

                for (int i = 0; i < n; i++) {
                    if (keystreamPos >= 16) {
                        cipher.doFinal(counter, 0, 16, keystream, 0);
                        incrementCounterLE(counter);
                        keystreamPos = 0;
                    }
                    decBuf[i] = (byte) (inBuf[i] ^ keystream[keystreamPos++]);
                }

                if (actualMethod == METHOD_STORED) {
                    out.write(decBuf, 0, n);
                } else if (actualMethod == METHOD_DEFLATE) {
                    inflater.setInput(decBuf, 0, n);
                    inflateToStream(inflater, inflateBuf, out);
                } else {
                    throw new IOException("Unsupported inner compression method: " + actualMethod);
                }
            }

            if (inflater != null) {
                while (!inflater.finished()) {
                    int count = inflater.inflate(inflateBuf);
                    if (count > 0) {
                        out.write(inflateBuf, 0, count);
                    } else if (inflater.needsInput()) {
                        break;
                    }
                }
            }

            byte[] fileAuthCode = new byte[AUTH_CODE_LEN];
            raf.readFully(fileAuthCode);
            byte[] fullMac = mac.doFinal();
            byte[] computedAuth = new byte[AUTH_CODE_LEN];
            System.arraycopy(fullMac, 0, computedAuth, 0, AUTH_CODE_LEN);

            if (!MessageDigest.isEqual(fileAuthCode, computedAuth)) {
                throw new WrongPasswordException("AES authentication failed");
            }
            out.flush();
            completed = true;
        } catch (WrongPasswordException wpe) {
            throw wpe;
        } catch (GeneralSecurityException | DataFormatException e) {
            throw new IOException("Failed to decrypt or decompress entry", e);
        } finally {
            if (inflater != null) {
                inflater.end();
            }
            if (!completed && outFile.exists()) {
                //noinspection ResultOfMethodCallIgnored
                outFile.delete();
            }
        }
    }

    private static void inflateToStream(Inflater inflater, byte[] outBuf, OutputStream out) throws DataFormatException, IOException {
        while (!inflater.needsInput()) {
            int count = inflater.inflate(outBuf);
            if (count > 0) {
                out.write(outBuf, 0, count);
            } else {
                break;
            }
        }
    }

    private static void incrementCounterLE(byte[] counter) {
        for (int i = 0; i < 16; i++) {
            if (++counter[i] != 0) {
                break;
            }
        }
    }

    private static long resolveDataOffset(RandomAccessFile raf, long localHeaderOffset) throws IOException {
        raf.seek(localHeaderOffset);
        int sig = readInt32LE(raf);
        if (sig != SIG_LOCAL_FILE_HEADER) {
            throw new IOException("Invalid local file header signature");
        }
        raf.skipBytes(22); // version(2) + flags(2) + method(2) + time(2) + date(2) + crc(4) + compSize(4) + uncompSize(4)
        int nameLen = readInt16LE(raf);
        int extraLen = readInt16LE(raf);
        return localHeaderOffset + 30L + nameLen + extraLen;
    }

    private static AesExtraInfo readLocalAesExtraField(RandomAccessFile raf, long localHeaderOffset) throws IOException {
        raf.seek(localHeaderOffset);
        if (readInt32LE(raf) != SIG_LOCAL_FILE_HEADER) {
            return null;
        }
        raf.skipBytes(22);
        int nameLen = readInt16LE(raf);
        int extraLen = readInt16LE(raf);
        if (extraLen <= 0) {
            return null;
        }
        raf.skipBytes(nameLen);
        byte[] extra = new byte[extraLen];
        raf.readFully(extra);
        return parseAesExtraField(extra);
    }

    private static AesExtraInfo parseAesExtraField(byte[] extra) {
        if (extra == null || extra.length < 4) {
            return null;
        }
        int pos = 0;
        while (pos + 4 <= extra.length) {
            int headerId = (extra[pos] & 0xFF) | ((extra[pos + 1] & 0xFF) << 8);
            int dataSize = (extra[pos + 2] & 0xFF) | ((extra[pos + 3] & 0xFF) << 8);
            pos += 4;
            if (pos + dataSize > extra.length) {
                break;
            }
            if (headerId == EXTRA_AES_ID && dataSize >= 7) {
                int strength = extra[pos + 4] & 0xFF;
                int actualMethod = (extra[pos + 5] & 0xFF) | ((extra[pos + 6] & 0xFF) << 8);
                return new AesExtraInfo(strength, actualMethod);
            }
            pos += dataSize;
        }
        return null;
    }

    private static List<CdEntry> readCentralDirectory(RandomAccessFile raf) throws IOException {
        long fileLen = raf.length();
        long minEocdOffset = Math.max(0L, fileLen - 65557L);
        long scanStart = minEocdOffset;
        int scanLen = (int) (fileLen - scanStart);
        byte[] tail = new byte[scanLen];
        raf.seek(scanStart);
        raf.readFully(tail);

        long eocdOffset = -1L;
        for (int i = tail.length - 22; i >= 0; i--) {
            if ((tail[i] & 0xFF) == 0x50
                    && (tail[i + 1] & 0xFF) == 0x4B
                    && (tail[i + 2] & 0xFF) == 0x05
                    && (tail[i + 3] & 0xFF) == 0x06) {
                eocdOffset = scanStart + i;
                break;
            }
        }
        if (eocdOffset < 0) {
            throw new IOException("End of Central Directory not found");
        }

        raf.seek(eocdOffset + 10);
        int entryCount = readInt16LE(raf);
        long cdSize = readUInt32LE(raf);
        long cdOffset = readUInt32LE(raf);

        byte[] cdBytes = new byte[(int) cdSize];
        raf.seek(cdOffset);
        raf.readFully(cdBytes);

        List<CdEntry> entries = new ArrayList<>(Math.max(entryCount, 8));
        ByteArrayInputStream bais = new ByteArrayInputStream(cdBytes);
        for (int i = 0; i < entryCount; i++) {
            int sig = readInt32LE(bais);
            if (sig != SIG_CENTRAL_DIR_HEADER) {
                throw new IOException("Invalid Central Directory signature");
            }
            readInt16LE(bais); // version made by
            readInt16LE(bais); // version needed
            int flags = readInt16LE(bais);
            int method = readInt16LE(bais);
            readInt16LE(bais); // mod time
            readInt16LE(bais); // mod date
            readInt32LE(bais); // crc32
            long compressedSize = readUInt32LE(bais);
            long uncompressedSize = readUInt32LE(bais);
            int nameLen = readInt16LE(bais);
            int extraLen = readInt16LE(bais);
            int commentLen = readInt16LE(bais);
            readInt16LE(bais); // disk start
            readInt16LE(bais); // internal attrs
            readInt32LE(bais); // external attrs
            long localHeaderOffset = readUInt32LE(bais);

            byte[] nameBytes = readExact(bais, nameLen);
            byte[] extra = readExact(bais, extraLen);
            skipExact(bais, commentLen);

            String name = new String(nameBytes, (flags & FLAG_UTF8) != 0 ? StandardCharsets.UTF_8 : StandardCharsets.ISO_8859_1);
            entries.add(new CdEntry(name, flags, method, compressedSize, uncompressedSize, localHeaderOffset, extra));
        }
        return entries;
    }

    private static File resolveZipSlipSafe(File destDir, String destCanonical, String destPrefix, String entryName) throws IOException {
        File outFile = new File(destDir, entryName);
        String outCanonical = outFile.getCanonicalPath();
        if (!outCanonical.equals(destCanonical) && !outCanonical.startsWith(destPrefix)) {
            throw new IOException("Blocked unsafe ZIP entry path: " + entryName);
        }
        return outFile;
    }

    private static String sanitizeRelativeEntryName(String name) {
        if (name == null) {
            return "";
        }
        String normalized = name.replace('\\', '/');
        while (normalized.startsWith("/")) {
            normalized = normalized.substring(1);
        }
        return normalized;
    }

    private static byte[] readExact(InputStream in, int len) throws IOException {
        byte[] buf = new byte[len];
        int offset = 0;
        while (offset < len) {
            int n = in.read(buf, offset, len - offset);
            if (n < 0) {
                throw new EOFException("Unexpected EOF");
            }
            offset += n;
        }
        return buf;
    }

    private static void skipExact(InputStream in, int len) throws IOException {
        int remaining = len;
        while (remaining > 0) {
            long skipped = in.skip(remaining);
            if (skipped <= 0) {
                if (in.read() < 0) {
                    throw new EOFException("Unexpected EOF");
                }
                remaining--;
            } else {
                remaining -= (int) skipped;
            }
        }
    }

    private static int readInt16LE(RandomAccessFile raf) throws IOException {
        int b0 = raf.readUnsignedByte();
        int b1 = raf.readUnsignedByte();
        return b0 | (b1 << 8);
    }

    private static int readInt32LE(RandomAccessFile raf) throws IOException {
        int b0 = raf.readUnsignedByte();
        int b1 = raf.readUnsignedByte();
        int b2 = raf.readUnsignedByte();
        int b3 = raf.readUnsignedByte();
        return b0 | (b1 << 8) | (b2 << 16) | (b3 << 24);
    }

    private static long readUInt32LE(RandomAccessFile raf) throws IOException {
        return readInt32LE(raf) & 0xFFFFFFFFL;
    }

    private static int readInt16LE(InputStream in) throws IOException {
        int b0 = in.read();
        int b1 = in.read();
        if ((b0 | b1) < 0) {
            throw new EOFException();
        }
        return b0 | (b1 << 8);
    }

    private static int readInt32LE(InputStream in) throws IOException {
        int b0 = in.read();
        int b1 = in.read();
        int b2 = in.read();
        int b3 = in.read();
        if ((b0 | b1 | b2 | b3) < 0) {
            throw new EOFException();
        }
        return b0 | (b1 << 8) | (b2 << 16) | (b3 << 24);
    }

    private static long readUInt32LE(InputStream in) throws IOException {
        return readInt32LE(in) & 0xFFFFFFFFL;
    }

    private static final class CdEntry {
        final String name;
        final int flags;
        final int method;
        final long compressedSize;
        final long uncompressedSize;
        final long localHeaderOffset;
        final byte[] extra;

        CdEntry(String name, int flags, int method, long compressedSize, long uncompressedSize, long localHeaderOffset, byte[] extra) {
            this.name = name;
            this.flags = flags;
            this.method = method;
            this.compressedSize = compressedSize;
            this.uncompressedSize = uncompressedSize;
            this.localHeaderOffset = localHeaderOffset;
            this.extra = extra;
        }
    }

    private static final class AesExtraInfo {
        final int strength;
        final int actualMethod;

        AesExtraInfo(int strength, int actualMethod) {
            this.strength = strength;
            this.actualMethod = actualMethod;
        }
    }
}
