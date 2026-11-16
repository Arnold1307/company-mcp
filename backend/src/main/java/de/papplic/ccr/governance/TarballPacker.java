package de.papplic.ccr.governance;

import de.papplic.ccr.skillcatalog.SkillCatalogModels.SkillFileRef;
import org.apache.commons.compress.archivers.tar.TarArchiveEntry;
import org.apache.commons.compress.archivers.tar.TarArchiveInputStream;
import org.apache.commons.compress.archivers.tar.TarArchiveOutputStream;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.*;
import java.util.zip.GZIPInputStream;
import java.util.zip.GZIPOutputStream;

public final class TarballPacker {

    private static final long FIXED_MOD_TIME_SECONDS = 0L;

    private TarballPacker() {}

    public record PackedBundle(byte[] data, String sha256) {}

    public static PackedBundle pack(List<SkillFileRef> files) {
        List<SkillFileRef> sorted = new ArrayList<>(files);
        sorted.sort(Comparator.comparing(SkillFileRef::path));

        try {
            ByteArrayOutputStream tarOut = new ByteArrayOutputStream();
            try (TarArchiveOutputStream tos = new TarArchiveOutputStream(tarOut)) {
                tos.setLongFileMode(TarArchiveOutputStream.LONGFILE_POSIX);
                for (SkillFileRef f : sorted) {
                    byte[] bytes = (f.content() != null ? f.content() : "").getBytes(StandardCharsets.UTF_8);
                    TarArchiveEntry entry = new TarArchiveEntry(f.path());
                    entry.setSize(bytes.length);
                    entry.setModTime(FIXED_MOD_TIME_SECONDS * 1000);
                    entry.setMode(0644);
                    entry.setUserName("");
                    entry.setGroupName("");
                    tos.putArchiveEntry(entry);
                    tos.write(bytes);
                    tos.closeArchiveEntry();
                }
                tos.finish();
            }

            ByteArrayOutputStream gzOut = new ByteArrayOutputStream();
            try (GZIPOutputStream gzos = new GZIPOutputStream(gzOut)) {
                gzos.write(tarOut.toByteArray());
                gzos.finish();
            }

            byte[] gzipped = gzOut.toByteArray();
            return new PackedBundle(gzipped, sha256Hex(gzipped));
        } catch (IOException e) {
            throw new IllegalStateException("Fehler beim Packen des Skill-Tarballs", e);
        }
    }

    public static Map<String, String> unpack(byte[] tarGzData) {
        Map<String, String> out = new LinkedHashMap<>();
        try (GZIPInputStream gzis = new GZIPInputStream(new ByteArrayInputStream(tarGzData));
             TarArchiveInputStream tais = new TarArchiveInputStream(gzis)) {
            TarArchiveEntry entry;
            while ((entry = tais.getNextEntry()) != null) {
                if (entry.isFile()) {
                    out.put(entry.getName(), new String(tais.readAllBytes(), StandardCharsets.UTF_8));
                }
            }
            return out;
        } catch (IOException e) {
            throw new IllegalArgumentException("Ungültiges .tar.gz-Archiv", e);
        }
    }

    private static String sha256Hex(byte[] data) {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            return HexFormat.of().formatHex(md.digest(data));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
