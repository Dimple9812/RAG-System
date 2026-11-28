package com.ragsystem.common;

/** pgvector text format: "[0.1,0.2,...]". Sent as a string and cast with ::vector, no driver extension needed. */
public final class Vectors {
    private Vectors() {
    }

    public static String toLiteral(float[] v) {
        StringBuilder sb = new StringBuilder(v.length * 10).append('[');
        for (int i = 0; i < v.length; i++) {
            if (i > 0) {
                sb.append(',');
            }
            sb.append(v[i]);
        }
        return sb.append(']').toString();
    }
}
