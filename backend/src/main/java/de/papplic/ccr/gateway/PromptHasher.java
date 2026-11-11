package de.papplic.ccr.gateway;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.List;

/**
 * SHA-256 over the request messages JSON. Never stores plaintext.
 */
final class PromptHasher {

    private static final ObjectMapper MAPPER = new ObjectMapper();

    private PromptHasher() {
    }

    static String sha256Messages(List<OpenAiChatMessage> messages) {
        if (messages == null || messages.isEmpty()) {
            return null;
        }
        try {
            byte[] json = MAPPER.writeValueAsBytes(messages);
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            return HexFormat.of().formatHex(digest.digest(json));
        } catch (JsonProcessingException | NoSuchAlgorithmException e) {
            // Stable fallback: hash UTF-8 of toString so ledger still gets a digest.
            try {
                MessageDigest digest = MessageDigest.getInstance("SHA-256");
                return HexFormat.of().formatHex(
                        digest.digest(String.valueOf(messages).getBytes(StandardCharsets.UTF_8)));
            } catch (NoSuchAlgorithmException ex) {
                throw new IllegalStateException("SHA-256 not available", ex);
            }
        }
    }
}
