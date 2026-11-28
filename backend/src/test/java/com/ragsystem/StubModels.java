package com.ragsystem;

import com.ragsystem.ai.ModelGateway;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.atomic.AtomicInteger;

/** Deterministic model stand-in: hashed bag-of-words embeddings, and answers that cite passage 1. */
public class StubModels implements ModelGateway {

    public final AtomicInteger embeddedTexts = new AtomicInteger();
    public final AtomicInteger chats = new AtomicInteger();
    private final int dims;

    public StubModels(int dims) {
        this.dims = dims;
    }

    @Override
    public Embeddings embed(List<String> texts) {
        embeddedTexts.addAndGet(texts.size());
        List<float[]> out = new ArrayList<>();
        long tokens = 0;
        for (String t : texts) {
            float[] v = new float[dims];
            String[] words = t.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9]+", " ").trim().split(" ");
            for (String w : words) {
                v[Math.floorMod(w.hashCode(), dims)] += 1;
            }
            double n = 0;
            for (float x : v) {
                n += x * x;
            }
            n = Math.sqrt(n) == 0 ? 1 : Math.sqrt(n);
            for (int i = 0; i < dims; i++) {
                v[i] /= (float) n;
            }
            out.add(v);
            tokens += words.length;
        }
        return new Embeddings(out, tokens, new BigDecimal("0.00000100").multiply(BigDecimal.valueOf(texts.size())));
    }

    @Override
    public Completion chat(String system, String user, int maxOutputTokens) {
        chats.incrementAndGet();
        if (system.startsWith("You rank")) {
            return new Completion("[2, 1]", 100, 5, new BigDecimal("0.0001"), "stop");
        }
        if (user.toLowerCase(Locale.ROOT).contains("capital of")) {
            return new Completion("I don't know based on the Kubernetes documentation.", 100, 10, new BigDecimal("0.0002"), "stop");
        }
        String first = user.split("\n\\[1] ", 2).length > 1 ? user.split("\n\\[1] ", 2)[1].split("\n", 3)[1] : "nothing";
        return new Completion(first + " [1] [9]", 100, 20, new BigDecimal("0.0003"), "stop");
    }

    @Override
    public Completion judge(String system, String user, int maxOutputTokens) {
        return new Completion("{\"claims\": 2, \"supported\": 1, \"unsupported\": [\"x\"]}", 100, 20, new BigDecimal("0.001"), "stop");
    }
}
