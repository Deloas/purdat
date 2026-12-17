package com.maz.rehearsal.common.util;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;

public final class Hashes {
    private Hashes() {}

    public static String sha256Hex(String input) {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            byte[] digest = md.digest(input.getBytes(StandardCharsets.UTF_8));
            StringBuilder sb = new StringBuilder(digest.length * 2);
            for (byte b : digest) {
                sb.append(Character.forDigit((b >> 4) & 0xF, 16));
                sb.append(Character.forDigit(b & 0xF, 16));
            }
            return sb.toString();
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 unavailable", e);
        }
    }

    /** stmt_hash = sha256(normalize(sql))：去首尾空白、折叠连续空白、去尾分号。 */
    public static String stmtHash(String rawSql) {
        String n = rawSql == null ? "" : rawSql.trim()
                .replaceAll("\\s+", " ")
                .replaceAll(";\\s*$", "")
                .trim();
        return sha256Hex(n);
    }
}
