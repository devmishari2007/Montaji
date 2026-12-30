package com.defha.montaji;

import java.util.ArrayList;
import java.util.List;

/** Host tests for the pure editing math. Run via tests/run.sh. */
public final class TestMain {
    static int passed = 0, failed = 0;

    static void check(String name, boolean ok) {
        if (ok) { passed++; }
        else { failed++; System.out.println("FAIL: " + name); }
    }

    public static void main(String[] args) throws Exception {
        // Silence: speech 0-2s, silence 2-4s, speech 4-5s (100ms win)
        float[] rms = new float[50];
        for (int i = 0; i < 50; i++) rms[i] = -10f;
        for (int i = 20; i < 40; i++) rms[i] = -60f;
        List<EditMath.Range> sil = EditMath.silentRanges(
                rms, 100, -40f, 500, 100, 5000);
        check("silence one range", sil.size() == 1);
        check("silence padded", sil.size() == 1
                && sil.get(0).startMs == 2100
                && sil.get(0).endMs == 3900);

        // Short silence below min is kept.
        float[] rms2 = new float[30];
        for (int i = 0; i < 30; i++) rms2[i] = -10f;
        for (int i = 10; i < 13; i++) rms2[i] = -60f;
        check("short silence kept", EditMath.silentRanges(
                rms2, 100, -40f, 500, 100, 3000).isEmpty());

        // Leading silence trimmed fully to 0.
        float[] rms3 = new float[40];
        for (int i = 0; i < 40; i++) rms3[i] = i < 15 ? -70f : -12f;
        List<EditMath.Range> lead = EditMath.silentRanges(
                rms3, 100, -40f, 500, 100, 4000);
        check("leading silence", lead.size() == 1
                && lead.get(0).startMs == 0
                && lead.get(0).endMs == 1400);

        // RMS windows from samples: loud then silent.
        float[] samples = new float[44100 * 2];
        for (int i = 0; i < 22050; i++) {
            samples[i * 2] = 0.5f; samples[i * 2 + 1] = 0.5f;
        }
        float[] w = EditMath.rmsDbWindows(samples, 2, 44100, 100);
        check("rms loud", w[0] > -12 && w[0] < -3);
        check("rms silent", w[w.length - 1] < -100);

        // Keep ranges complement.
        List<EditMath.Range> keep = EditMath.keepRanges(
                EditMath.rangesOf(new long[][]{{2100, 3900}}), 5000, 200);
        check("keep ranges", EditMath.rangesEqual(keep,
                new long[][]{{0, 2100}, {3900, 5000}}));

        // Remap time across a cut.
        List<EditMath.Range> cut =
                EditMath.rangesOf(new long[][]{{2000, 4000}});
        check("remap before", EditMath.remapTime(1000, cut) == 1000);
        check("remap inside", EditMath.remapTime(3000, cut) == 2000);
        check("remap after", EditMath.remapTime(5000, cut) == 3000);

        // Filler ranges: Arabic filler inside a caption.
        List<Project.Caption> caps = new ArrayList<>();
        caps.add(new Project.Caption(0, 4000,
                "اليوم يعني بنتعلم المونتاج"));
        List<EditMath.Range> fr = EditMath.fillerRanges(
                caps, EditMath.DEFAULT_FILLERS, 40);
        check("filler found", fr.size() == 1);
        check("filler position", fr.size() == 1
                && fr.get(0).startMs > 800
                && fr.get(0).endMs < 2600);

        // English phrase filler.
        List<Project.Caption> caps2 = new ArrayList<>();
        caps2.add(new Project.Caption(0, 3000, "so you know it works"));
        check("phrase filler", EditMath.fillerRanges(
                caps2, EditMath.DEFAULT_FILLERS, 40).size() >= 1);

        // No filler -> no cuts.
        List<Project.Caption> caps3 = new ArrayList<>();
        caps3.add(new Project.Caption(0, 2000, "مرحبا بالجميع"));
        check("no filler", EditMath.fillerRanges(
                caps3, EditMath.DEFAULT_FILLERS, 40).isEmpty());

        // Strip fillers from text.
        check("strip fillers", EditMath.stripFillers(
                "اليوم يعني بنتعلم", EditMath.DEFAULT_FILLERS)
                .equals("اليوم بنتعلم"));

        // Caption remap drops fully-cut caption.
        List<Project.Caption> caps4 = new ArrayList<>();
        caps4.add(new Project.Caption(0, 1500, "قبل"));
        caps4.add(new Project.Caption(2200, 3800, "داخل الحذف"));
        caps4.add(new Project.Caption(4200, 6000, "بعد"));
        List<Project.Caption> remapped =
                EditMath.remapCaptions(caps4, cut);
        check("caption remap count", remapped.size() == 2);
        check("caption remap after", remapped.size() == 2
                && remapped.get(1).startMs == 2200);

        // Split long captions.
        List<Project.Caption> caps5 = new ArrayList<>();
        caps5.add(new Project.Caption(0, 8000,
                "واحد اثنين ثلاثة أربعة خمسة ستة سبعة ثمانية تسعة عشرة"));
        List<Project.Caption> split =
                EditMath.splitCaptions(caps5, 4, 40);
        check("split captions", split.size() >= 3);
        check("split timing ordered",
                split.get(0).startMs == 0
                && split.get(split.size() - 1).endMs <= 8300);

        // SRT round trip.
        String srt = EditMath.toSrt(caps4);
        List<Project.Caption> parsed = EditMath.parseSrt(srt);
        check("srt roundtrip", parsed.size() == 3
                && parsed.get(1).startMs == 2200
                && parsed.get(1).text.equals("داخل الحذف"));

        // Project JSON round trip.
        Project p = new Project();
        p.name = "اختبار";
        Project.Clip c = new Project.Clip();
        c.uri = "content://media/1"; c.name = "a.mp4";
        c.durationMs = 10000; c.trimStartMs = 1000;
        c.trimEndMs = 9000; c.speed = 2f; c.filter = "vivid";
        c.transition = "zoom";
        p.clips.add(c);
        Project.TextItem t = new Project.TextItem();
        t.text = "عنوان"; t.animation = "bounce";
        p.texts.add(t);
        p.captions.add(new Project.Caption(0, 1000, "كابشن"));
        p.music = new Project.AudioTrack();
        p.music.uri = "content://media/2"; p.music.volume = 0.4f;
        p.ratio = "9:16";
        Project q = Project.fromJson(p.toJson());
        check("project json", q.name.equals("اختبار")
                && q.clips.size() == 1
                && q.clips.get(0).timelineMs() == 4000
                && q.texts.get(0).animation.equals("bounce")
                && q.captions.size() == 1
                && q.music != null && q.ratio.equals("9:16"));

        // Timeline math.
        check("total ms", p.totalMs() == 4000);
        check("clip index", p.clipIndexAt(3999) == 0);

        // Speed curves.
        check("curve ends slow", EditMath.curveMultiplier(1, 0f) < 0.6f
                && EditMath.curveMultiplier(1, 0.5f) > 1.9f
                && EditMath.curveMultiplier(1, 1f) < 0.6f);
        check("curve ramp up", EditMath.curveMultiplier(2, 0f) < 0.5f
                && EditMath.curveMultiplier(2, 1f) > 2.1f);
        long curveMs = EditMath.curveTimelineMs(10000, 1f, 1);
        check("curve duration sane", curveMs > 6000 && curveMs < 16000);
        check("curve none", EditMath.curveTimelineMs(10000, 2f, 0) == 5000);
        check("frames format",
                EditMath.formatTimeFrames(7866, 30).equals("00:07 25f"));

        System.out.println("passed=" + passed + " failed=" + failed);
        if (failed > 0) System.exit(1);
    }
}
