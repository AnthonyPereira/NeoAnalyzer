package com.neosoft.neoanalyzer.javaanalysis;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** Détection de duplication par fenêtres glissantes de lignes normalisées. */
public final class DuplicationDetector {

    public record Block(String file, int start, int end) {
    }

    public record Duplicate(Block a, Block b, int lines) {
    }

    private static final int MAX_OCCURRENCES = 12;
    private static final int MIN_CHARS = 80;
    private static final int MAX_RESULTS = 2000;

    private record Norm(int[] lineNo, String[] text) {
    }

    private DuplicationDetector() {
    }

    static Norm normalize(String content) {
        String[] raw = content.split("\r?\n", -1);
        List<Integer> nos = new ArrayList<>();
        List<String> txt = new ArrayList<>();
        boolean inBlockComment = false;
        for (int i = 0; i < raw.length; i++) {
            String l = raw[i].trim();
            if (inBlockComment) {
                if (l.contains("*/")) {
                    inBlockComment = false;
                }
                continue;
            }
            if (l.startsWith("/*")) {
                if (!l.contains("*/")) {
                    inBlockComment = true;
                }
                continue;
            }
            if (l.isEmpty() || l.startsWith("//") || l.startsWith("import ") || l.startsWith("package ")) {
                continue;
            }
            nos.add(i + 1);
            txt.add(l);
        }
        return new Norm(nos.stream().mapToInt(Integer::intValue).toArray(), txt.toArray(new String[0]));
    }

    /** @param sources chemin relatif -> contenu */
    public static List<Duplicate> detect(Map<String, String> sources, int window) {
        List<String> files = new ArrayList<>(sources.keySet());
        java.util.Collections.sort(files);
        Norm[] norms = new Norm[files.size()];
        Map<Long, List<int[]>> groups = new HashMap<>();
        for (int f = 0; f < files.size(); f++) {
            norms[f] = normalize(sources.get(files.get(f)));
            String[] t = norms[f].text();
            for (int i = 0; i + window <= t.length; i++) {
                long h = 1125899906842597L;
                int chars = 0;
                for (int k = 0; k < window; k++) {
                    h = 31 * h + t[i + k].hashCode();
                    chars += t[i + k].length();
                }
                if (chars >= MIN_CHARS) {
                    groups.computeIfAbsent(h, x -> new ArrayList<>()).add(new int[] {f, i});
                }
            }
        }
        // paires de fenêtres identiques : (fa, ia, fb, ib) avec (fa, ia) < (fb, ib)
        List<int[]> pairs = new ArrayList<>();
        for (List<int[]> g : groups.values()) {
            if (g.size() < 2 || g.size() > MAX_OCCURRENCES) {
                continue;
            }
            for (int x = 0; x < g.size(); x++) {
                for (int y = x + 1; y < g.size(); y++) {
                    int[] p = g.get(x);
                    int[] q = g.get(y);
                    if (!sameText(norms[p[0]], p[1], norms[q[0]], q[1], window)) {
                        continue; // collision de hachage
                    }
                    pairs.add(new int[] {p[0], p[1], q[0], q[1]});
                }
            }
        }
        pairs.sort(Comparator.<int[]>comparingInt(a -> a[0]).thenComparingInt(a -> a[2])
                .thenComparingInt(a -> a[1] - a[3]).thenComparingInt(a -> a[1]));
        List<Duplicate> result = new ArrayList<>();
        int i = 0;
        while (i < pairs.size()) {
            int[] first = pairs.get(i);
            int last = i;
            while (last + 1 < pairs.size()) {
                int[] n = pairs.get(last + 1);
                int[] c = pairs.get(last);
                if (n[0] == c[0] && n[2] == c[2] && n[1] - n[3] == c[1] - c[3] && n[1] == c[1] + 1) {
                    last++;
                } else {
                    break;
                }
            }
            int runLen = last - i + 1 + window - 1; // lignes normalisées couvertes
            int fa = first[0];
            int fb = first[2];
            int a0 = first[1];
            int b0 = first[3];
            Block a = new Block(files.get(fa), norms[fa].lineNo()[a0], norms[fa].lineNo()[a0 + runLen - 1]);
            Block b = new Block(files.get(fb), norms[fb].lineNo()[b0], norms[fb].lineNo()[b0 + runLen - 1]);
            boolean overlap = fa == fb && a.start() <= b.end() && b.start() <= a.end();
            if (!overlap) {
                result.add(new Duplicate(a, b, Math.max(a.end() - a.start(), b.end() - b.start()) + 1));
            }
            i = last + 1;
        }
        result.sort(Comparator.comparingInt(Duplicate::lines).reversed());
        return result.size() > MAX_RESULTS ? result.subList(0, MAX_RESULTS) : result;
    }

    private static boolean sameText(Norm a, int ia, Norm b, int ib, int w) {
        for (int k = 0; k < w; k++) {
            if (!a.text()[ia + k].equals(b.text()[ib + k])) {
                return false;
            }
        }
        return true;
    }
}
