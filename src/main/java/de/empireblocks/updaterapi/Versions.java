/*
 * Copyright 2026 LucasTHCR
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
package de.empireblocks.updaterapi;

/**
 * Numeric comparison of version strings such as "2.7.1-RELEASE" or "v1.4.0".
 * Provider-independent, hence kept here once instead of in every provider.
 */
public final class Versions {

    private Versions() {}

    /**
     * Compares {@code a} and {@code b} numerically: negative if a &lt; b, 0 if equal.
     *
     * Only the leading, dot-separated numeric part counts, and a leading "v" is
     * ignored — so "v2.7.1-RELEASE" and "2.7.1" are equal. A missing component
     * counts as 0 (2.7 == 2.7.0, 2.7 &lt; 2.7.1). If nothing numeric can be
     * found, the comparison falls back to lexicographic order rather than
     * wrongly claiming an update.
     */
    public static int compare(String a, String b) {
        if (a == null || b == null) return 0;
        int[] pa = numericParts(a);
        int[] pb = numericParts(b);
        if (pa.length == 0 || pb.length == 0) return a.compareToIgnoreCase(b);

        for (int i = 0; i < Math.max(pa.length, pb.length); i++) {
            int x = i < pa.length ? pa[i] : 0;
            int y = i < pb.length ? pb[i] : 0;
            if (x != y) return Integer.compare(x, y);
        }
        return 0;
    }

    public static boolean isNewer(String candidate, String current) {
        return compare(candidate, current) > 0;
    }

    private static int[] numericParts(String version) {
        String v = version.startsWith("v") || version.startsWith("V") ? version.substring(1) : version;

        int end = 0;
        while (end < v.length() && (Character.isDigit(v.charAt(end)) || v.charAt(end) == '.')) {
            end++;
        }
        String head = v.substring(0, end);
        if (head.isEmpty()) return new int[0];

        String[] raw = head.split("\\.");
        int[] out = new int[raw.length];
        for (int i = 0; i < raw.length; i++) {
            try {
                out[i] = raw[i].isEmpty() ? 0 : Integer.parseInt(raw[i]);
            } catch (NumberFormatException e) {
                out[i] = 0;
            }
        }
        return out;
    }
}
