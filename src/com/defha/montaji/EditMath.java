package com.defha.montaji;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * Pure editing math, no Android: silence detection over RMS
 * windows, filler-word cut planning from timed captions, and
 * remapping caption/text timings after ranges are removed from
 * the timeline. Host-tested in tests/.
 */
public final class EditMath {
    private EditMath() {}

    /** A [startMs, endMs) range. */
    public static final class Range {
        public long startMs;
        public long endMs;
        public Range(long startMs, long endMs) {
            this.startMs = startMs;
            this.endMs = endMs;
        }
        public long lengthMs() { return Math.max(0, endMs - startMs); }
        @Override public String toString() {
            return "[" + startMs + "," + endMs + ")";
        }
    }

    // ------------------------------------------------ silence

    /**
     * Finds silent ranges from per-window RMS values.
     *
     * @param rmsDb      RMS level per window in dBFS (negative)
     * @param windowMs   window length in ms
     * @param thresholdDb below this counts as silence
     * @param minSilenceMs shortest silence worth removing
     * @param keepPadMs  breathing room kept on each side of speech
     * @param totalMs    total media duration
     * @return silent ranges to REMOVE, sorted, non-overlapping
     */
    public static List<Range> silentRanges(float[] rmsDb, long windowMs,
            float thresholdDb, long minSilenceMs, long keepPadMs,
            long totalMs) {
        List<Range> out = new ArrayList<>();
        if (rmsDb == null || rmsDb.length == 0 || windowMs <= 0) {
            return out;
        }
        long runStart = -1;
        for (int i = 0; i <= rmsDb.length; i++) {
            boolean silent = i < rmsDb.length && rmsDb[i] < thresholdDb;
            if (silent && runStart < 0) {
                runStart = i * windowMs;
            } else if (!silent && runStart >= 0) {
                long runEnd = Math.min(totalMs, i * windowMs);
                addSilence(out, runStart, runEnd, minSilenceMs,
                        keepPadMs, totalMs);
                runStart = -1;
            }
        }
        return merge(out, 1);
    }

    private static void addSilence(List<Range> out, long start,
            long end, long minSilenceMs, long keepPadMs, long totalMs) {
        if (end - start < minSilenceMs) return;
        long s = start == 0 ? 0 : start + keepPadMs;
        long e = end >= totalMs ? totalMs : end - keepPadMs;
        if (e - s >= Math.max(50, minSilenceMs - 2 * keepPadMs)) {
            out.add(new Range(s, e));
        }
    }

    /** RMS dBFS per window from interleaved float samples. */
    public static float[] rmsDbWindows(float[] interleaved, int channels,
            int sampleRate, long windowMs) {
        if (interleaved == null || channels <= 0 || sampleRate <= 0) {
            return new float[0];
        }
        int framesPerWindow = Math.max(1,
                (int) (sampleRate * windowMs / 1000));
        int totalFrames = interleaved.length / channels;
        int windows = (totalFrames + framesPerWindow - 1)
                / framesPerWindow;
        float[] out = new float[windows];
        for (int w = 0; w < windows; w++) {
            int from = w * framesPerWindow;
            int to = Math.min(totalFrames, from + framesPerWindow);
            double sum = 0;
            int n = 0;
            for (int f = from; f < to; f++) {
                for (int ch = 0; ch < channels; ch++) {
                    double v = interleaved[f * channels + ch];
                    sum += v * v;
                    n++;
                }
            }
            double rms = n == 0 ? 0 : Math.sqrt(sum / n);
            out[w] = rms <= 1e-7f ? -120f
                    : (float) (20 * Math.log10(rms));
        }
        return out;
    }

    // ------------------------------------------------ ranges

    /** Sorts and merges overlapping/near ranges. */
    public static List<Range> merge(List<Range> ranges, long gapMs) {
        List<Range> sorted = new ArrayList<>(ranges);
        Collections.sort(sorted, new Comparator<Range>() {
            @Override public int compare(Range a, Range b) {
                return Long.compare(a.startMs, b.startMs);
            }
        });
        List<Range> out = new ArrayList<>();
        for (Range r : sorted) {
            if (r.endMs <= r.startMs) continue;
            if (!out.isEmpty()
                    && r.startMs <= out.get(out.size() - 1).endMs + gapMs) {
                Range last = out.get(out.size() - 1);
                last.endMs = Math.max(last.endMs, r.endMs);
            } else {
                out.add(new Range(r.startMs, r.endMs));
            }
        }
        return out;
    }

    /** The complement of remove-ranges inside [0,totalMs). */
    public static List<Range> keepRanges(List<Range> remove,
            long totalMs, long minKeepMs) {
        List<Range> merged = merge(remove, 0);
        List<Range> out = new ArrayList<>();
        long cursor = 0;
        for (Range r : merged) {
            long s = Math.max(0, Math.min(r.startMs, totalMs));
            if (s - cursor >= minKeepMs) {
                out.add(new Range(cursor, s));
            }
            cursor = Math.max(cursor, Math.min(r.endMs, totalMs));
        }
        if (totalMs - cursor >= minKeepMs) {
            out.add(new Range(cursor, totalMs));
        }
        return out;
    }

    public static long totalLength(List<Range> ranges) {
        long t = 0;
        for (Range r : ranges) t += r.lengthMs();
        return t;
    }

    /**
     * Maps a time on the old timeline to the new timeline after
     * remove-ranges are cut out. Times inside a removed range map
     * to the cut point.
     */
    public static long remapTime(long timeMs, List<Range> remove) {
        long removedBefore = 0;
        for (Range r : merge(remove, 0)) {
            if (timeMs <= r.startMs) break;
            if (timeMs < r.endMs) {
                return r.startMs - removedBefore;
            }
            removedBefore += r.lengthMs();
        }
        return Math.max(0, timeMs - removedBefore);
    }

    /** Remaps captions after cuts; drops ones fully removed. */
    public static List<Project.Caption> remapCaptions(
            List<Project.Caption> captions, List<Range> remove) {
        List<Project.Caption> out = new ArrayList<>();
        for (Project.Caption c : captions) {
            long s = remapTime(c.startMs, remove);
            long e = remapTime(c.endMs, remove);
            if (e - s >= 120 && !c.text.trim().isEmpty()) {
                out.add(new Project.Caption(s, e, c.text));
            }
        }
        return out;
    }

    // ------------------------------------------------ fillers

    /** Default Arabic + English filler words (editable in UI). */
    public static final String[] DEFAULT_FILLERS = {
            "يعني", "اممم", "امم", "اه", "آه", "إيه", "ايه", "ها",
            "طيب طيب", "بصراحة", "فعليا", "فعليًا", "اساسا", "أساسًا",
            "نوعا ما", "نوعًا ما", "كده", "كذا", "هيك", "شو اسمه",
            "um", "uh", "uhh", "umm", "er", "erm", "like", "you know",
            "actually", "basically", "literally", "so yeah"
    };

    private static String normalizeWord(String w) {
        String s = w.toLowerCase(Locale.ROOT).trim();
        s = s.replaceAll("[\\p{Punct}،؛؟!…\"'«»()\\[\\]]", "");
        // Unify Arabic letter variants so يعني matches يعنيً etc.
        s = s.replace('إ', 'ا').replace('أ', 'ا').replace('آ', 'ا')
             .replace('ى', 'ي').replace('ة', 'ه')
             .replaceAll("[ً-ٰٟ]", "");
        return s.trim();
    }

    /**
     * Plans cut ranges for filler words inside timed captions.
     * Word timing inside a caption is interpolated by character
     * share (Whisper gives segment timing; this is the honest
     * approximation, padded so speech is not clipped).
     *
     * @param padMs safety kept around neighbouring speech
     * @return remove-ranges on the caption timeline
     */
    public static List<Range> fillerRanges(
            List<Project.Caption> captions, String[] fillers,
            long padMs) {
        Set<String> single = new HashSet<>();
        List<String[]> phrases = new ArrayList<>();
        for (String f : fillers) {
            String n = normalizeWord(f);
            if (n.isEmpty()) continue;
            String[] parts = n.split("\\s+");
            if (parts.length == 1) single.add(parts[0]);
            else phrases.add(parts);
        }
        List<Range> out = new ArrayList<>();
        for (Project.Caption c : captions) {
            String[] words = c.text.trim().split("\\s+");
            if (words.length == 0 || words[0].isEmpty()) continue;
            // Character-share timing per word.
            int totalChars = 0;
            for (String w : words) totalChars += w.length() + 1;
            long span = Math.max(1, c.endMs - c.startMs);
            long[] wStart = new long[words.length];
            long[] wEnd = new long[words.length];
            int acc = 0;
            for (int i = 0; i < words.length; i++) {
                wStart[i] = c.startMs + span * acc / totalChars;
                acc += words[i].length() + 1;
                wEnd[i] = c.startMs + span * acc / totalChars;
            }
            String[] norm = new String[words.length];
            for (int i = 0; i < words.length; i++) {
                norm[i] = normalizeWord(words[i]);
            }
            boolean[] cut = new boolean[words.length];
            for (int i = 0; i < words.length; i++) {
                if (single.contains(norm[i])) cut[i] = true;
            }
            for (String[] phrase : phrases) {
                for (int i = 0; i + phrase.length <= words.length; i++) {
                    boolean match = true;
                    for (int j = 0; j < phrase.length; j++) {
                        if (!phrase[j].equals(norm[i + j])) {
                            match = false;
                            break;
                        }
                    }
                    if (match) {
                        for (int j = 0; j < phrase.length; j++) {
                            cut[i + j] = true;
                        }
                    }
                }
            }
            int i = 0;
            while (i < words.length) {
                if (!cut[i]) { i++; continue; }
                int j = i;
                while (j + 1 < words.length && cut[j + 1]) j++;
                long s = wStart[i];
                long e = wEnd[j];
                // Keep a pad of neighbouring speech unless the
                // filler touches the caption edge.
                if (i > 0) s += padMs;
                if (j < words.length - 1) e -= padMs;
                if (e - s >= 60) out.add(new Range(s, e));
                i = j + 1;
            }
        }
        return merge(out, 80);
    }

    /** Removes filler words from caption text (display cleanup). */
    public static String stripFillers(String text, String[] fillers) {
        Set<String> single = new HashSet<>();
        for (String f : fillers) {
            String n = normalizeWord(f);
            if (!n.contains(" ")) single.add(n);
        }
        StringBuilder sb = new StringBuilder();
        for (String w : text.trim().split("\\s+")) {
            if (single.contains(normalizeWord(w))) continue;
            if (sb.length() > 0) sb.append(' ');
            sb.append(w);
        }
        return sb.toString().trim();
    }

    // ------------------------------------------------ captions

    /** Splits long captions into short readable lines. */
    public static List<Project.Caption> splitCaptions(
            List<Project.Caption> in, int maxWords, int maxChars) {
        List<Project.Caption> out = new ArrayList<>();
        for (Project.Caption c : in) {
            String[] words = c.text.trim().split("\\s+");
            if (words.length <= maxWords
                    && c.text.length() <= maxChars) {
                out.add(new Project.Caption(c.startMs, c.endMs, c.text));
                continue;
            }
            int totalChars = Math.max(1, c.text.length());
            long span = Math.max(1, c.endMs - c.startMs);
            int i = 0;
            int charAcc = 0;
            while (i < words.length) {
                int j = i;
                int chars = 0;
                while (j < words.length && j - i < maxWords
                        && chars + words[j].length() <= maxChars) {
                    chars += words[j].length() + 1;
                    j++;
                }
                if (j == i) j = i + 1;
                StringBuilder sb = new StringBuilder();
                for (int k = i; k < j; k++) {
                    if (sb.length() > 0) sb.append(' ');
                    sb.append(words[k]);
                }
                long s = c.startMs + span * charAcc / totalChars;
                charAcc += sb.length() + 1;
                long e = c.startMs + span * Math.min(charAcc,
                        totalChars) / totalChars;
                out.add(new Project.Caption(s, Math.max(e, s + 300),
                        sb.toString()));
                i = j;
            }
        }
        Collections.sort(out, new Comparator<Project.Caption>() {
            @Override public int compare(Project.Caption a,
                    Project.Caption b) {
                return Long.compare(a.startMs, b.startMs);
            }
        });
        return out;
    }

    public static String toSrt(List<Project.Caption> captions) {
        StringBuilder sb = new StringBuilder();
        int n = 1;
        for (Project.Caption c : captions) {
            sb.append(n++).append('\n');
            sb.append(srtTime(c.startMs)).append(" --> ")
              .append(srtTime(c.endMs)).append('\n');
            sb.append(c.text).append("\n\n");
        }
        return sb.toString();
    }

    private static String srtTime(long ms) {
        long h = ms / 3600000;
        long m = (ms % 3600000) / 60000;
        long s = (ms % 60000) / 1000;
        long milli = ms % 1000;
        return String.format(Locale.US, "%02d:%02d:%02d,%03d",
                h, m, s, milli);
    }

    /** Parses SRT or VTT text into captions. */
    public static List<Project.Caption> parseSrt(String content) {
        List<Project.Caption> out = new ArrayList<>();
        if (content == null) return out;
        String[] blocks = content.replace("\r\n", "\n")
                .split("\n\\s*\n");
        for (String block : blocks) {
            String[] lines = block.trim().split("\n");
            long start = -1, end = -1;
            StringBuilder text = new StringBuilder();
            for (String line : lines) {
                String t = line.trim();
                if (t.contains("-->")) {
                    String[] parts = t.split("-->");
                    start = parseSrtTime(parts[0].trim());
                    end = parseSrtTime(parts[1].trim().split("\\s+")[0]);
                } else if (!t.isEmpty() && !t.matches("\\d+")
                        && !t.equalsIgnoreCase("WEBVTT")) {
                    if (text.length() > 0) text.append(' ');
                    text.append(t.replaceAll("<[^>]+>", ""));
                }
            }
            if (start >= 0 && end > start && text.length() > 0) {
                out.add(new Project.Caption(start, end,
                        text.toString()));
            }
        }
        return out;
    }

    private static long parseSrtTime(String t) {
        try {
            String[] p = t.replace(',', '.').split(":");
            double sec = Double.parseDouble(p[p.length - 1]);
            long ms = Math.round(sec * 1000);
            if (p.length >= 2) ms += Long.parseLong(p[p.length - 2])
                    * 60000;
            if (p.length >= 3) ms += Long.parseLong(p[p.length - 3])
                    * 3600000;
            return ms;
        } catch (Exception e) {
            return -1;
        }
    }

    public static String formatTime(long ms) {
        long s = Math.max(0, ms) / 1000;
        return String.format(Locale.US, "%d:%02d", s / 60, s % 60);
    }

    public static String formatTimeTenths(long ms) {
        long s = Math.max(0, ms) / 1000;
        long tenth = (Math.max(0, ms) % 1000) / 100;
        return String.format(Locale.US, "%d:%02d.%d", s / 60, s % 60,
                tenth);
    }

    // ------------------------------------------------ speed curves

    /**
     * Speed multiplier at a fraction (0..1) of the clip for a
     * curve preset: 1 slow-fast-slow, 2 ramp up, 3 ramp down,
     * 4 fast-slow-fast. Smooth cosine shapes, always positive.
     */
    public static float curveMultiplier(int curve, float frac) {
        float f = Math.max(0f, Math.min(1f, frac));
        switch (curve) {
            case 1: // 0.5 -> 2.0 -> 0.5
                return 0.5f + 1.5f * (float) Math.pow(
                        Math.sin(Math.PI * f), 1.5);
            case 2: // 0.4 -> 2.2
                return 0.4f + 1.8f * f * f * (3 - 2 * f);
            case 3: // 2.2 -> 0.4
                return 2.2f - 1.8f * f * f * (3 - 2 * f);
            case 4: // 2.0 -> 0.5 -> 2.0
                return 2.0f - 1.5f * (float) Math.pow(
                        Math.sin(Math.PI * f), 1.5);
            default:
                return 1f;
        }
    }

    /** Timeline duration of a clip under a speed curve. */
    public static long curveTimelineMs(long sourceSpanMs,
            float baseSpeed, int curve) {
        if (sourceSpanMs <= 0 || curve == 0) {
            return Math.round(sourceSpanMs
                    / Math.max(0.05f, baseSpeed));
        }
        int steps = 200;
        double total = 0;
        for (int i = 0; i < steps; i++) {
            float frac = (i + 0.5f) / steps;
            double speed = baseSpeed
                    * curveMultiplier(curve, frac);
            total += (sourceSpanMs / (double) steps) / speed;
        }
        return Math.round(total);
    }

    /** mm:ss with frame count, e.g. 00:07 26f. */
    public static String formatTimeFrames(long ms, int fps) {
        long safe = Math.max(0, ms);
        long s = safe / 1000;
        int frame = (int) ((safe % 1000) * fps / 1000);
        return String.format(Locale.US, "%02d:%02d %02df",
                s / 60, s % 60, frame);
    }

    static List<Range> rangesOf(long[][] pairs) {
        List<Range> out = new ArrayList<>();
        for (long[] p : pairs) out.add(new Range(p[0], p[1]));
        return out;
    }

    static boolean rangesEqual(List<Range> a, long[][] pairs) {
        if (a.size() != pairs.length) return false;
        for (int i = 0; i < a.size(); i++) {
            if (a.get(i).startMs != pairs[i][0]
                    || a.get(i).endMs != pairs[i][1]) return false;
        }
        return true;
    }

    static String[] copyOf(String[] a) {
        return Arrays.copyOf(a, a.length);
    }
}
