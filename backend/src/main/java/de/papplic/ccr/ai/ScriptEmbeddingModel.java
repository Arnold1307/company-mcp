package de.papplic.ccr.ai;

import org.springframework.ai.document.Document;
import org.springframework.ai.embedding.Embedding;
import org.springframework.ai.embedding.EmbeddingModel;
import org.springframework.ai.embedding.EmbeddingRequest;
import org.springframework.ai.embedding.EmbeddingResponse;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** Deterministische Embeddings (Trigramm-Hashing, normiert) für Tests, CI und Offline-Demos. */
public class ScriptEmbeddingModel implements EmbeddingModel {

    public static final int DIM = 256;

    public ScriptEmbeddingModel(String model) {}

    public static float[] vector(String text) {
        float[] v = new float[DIM];
        if (text != null) {
            for (String token : text.toLowerCase(Locale.ROOT).split("[^\\p{L}\\p{N}]+")) {
                if (token.length() < 3) continue;
                for (int i = 0; i + 3 <= token.length(); i++) {
                    v[Math.floorMod(token.substring(i, i + 3).hashCode(), DIM)] += 1f;
                }
            }
        }
        double n = 0;
        for (float f : v) n += f * f;
        n = Math.sqrt(n);
        if (n > 0) {
            for (int i = 0; i < DIM; i++) v[i] = (float) (v[i] / n);
        }
        return v;
    }

    @Override
    public EmbeddingResponse call(EmbeddingRequest request) {
        List<Embedding> out = new ArrayList<>();
        List<String> in = request.getInstructions();
        for (int i = 0; i < in.size(); i++) out.add(new Embedding(vector(in.get(i)), i));
        return new EmbeddingResponse(out);
    }

    @Override
    public float[] embed(Document document) {
        return vector(document.getText());
    }

    @Override
    public int dimensions() {
        return DIM;
    }
}
