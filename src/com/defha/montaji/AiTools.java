package com.defha.montaji;

import android.content.Context;
import android.net.Uri;

import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.ArrayList;
import java.util.List;

/**
 * On-device AI editing: silence removal (RMS analysis of the
 * decoded audio), Arabic/English auto-captions (Whisper ONNX,
 * model downloaded once by explicit tap, audio never leaves the
 * phone) and filler-word removal planned from caption timing.
 * All cuts are applied to the project as real clip splits with
 * text/caption timings remapped.
 */
public final class AiTools {
    private AiTools() {}

    public interface Progress {
        void onProgress(float fraction, String detail);
        boolean isCancelled();
    }

    private static AudioDecoder.Progress noOpProgress(
            final Progress progress) {
        return new AudioDecoder.Progress() {
            @Override public void onProgress(float fraction) {}
            @Override public boolean isCancelled() {
                return progress != null && progress.isCancelled();
            }
        };
    }

    // ------------------------------------------------ silence

    /**
     * Analyzes every clip's trimmed audio and returns silent
     * ranges on the TIMELINE to remove.
     */
    public static List<EditMath.Range> findSilence(Context context,
            Project project, float thresholdDb, long minSilenceMs,
            long keepPadMs, Progress progress) throws IOException {
        List<EditMath.Range> out = new ArrayList<>();
        File tmp = new File(context.getCacheDir(), "ai-silence.raw");
        long timelineCursor = 0;
        int n = project.clips.size();
        for (int i = 0; i < n; i++) {
            Project.Clip clip = project.clips.get(i);
            long clipTimelineMs = clip.timelineMs();
            if (progress != null && progress.isCancelled()) {
                throw new IOException("cancelled");
            }
            if (!clip.isImage) {
                long end = clip.trimEndMs > 0 ? clip.trimEndMs
                        : Long.MAX_VALUE;
                AudioDecoder.Result decoded;
                try {
                    decoded = AudioDecoder.decode(context,
                            Uri.parse(clip.uri), tmp,
                            clip.trimStartMs, end, noOpProgress(progress));
                } catch (IOException e) {
                    // No audio track: the whole clip is "silence"
                    // only if the user asks; skip it here.
                    timelineCursor += clipTimelineMs;
                    continue;
                }
                float[] rms = rmsFromRawFile(tmp, decoded.frames);
                long sourceMs = decoded.durationMs;
                List<EditMath.Range> local = EditMath.silentRanges(
                        rms, 50, thresholdDb, minSilenceMs,
                        keepPadMs, sourceMs);
                float speed = clip.speed <= 0 ? 1f : clip.speed;
                for (EditMath.Range r : local) {
                    out.add(new EditMath.Range(
                            timelineCursor
                                    + Math.round(r.startMs / speed),
                            timelineCursor
                                    + Math.round(r.endMs / speed)));
                }
                if (progress != null) {
                    progress.onProgress((i + 1f) / n,
                            "تحليل الصمت: مقطع " + (i + 1)
                                    + " من " + n);
                }
            }
            timelineCursor += clipTimelineMs;
        }
        //noinspection ResultOfMethodCallIgnored
        tmp.delete();
        return EditMath.merge(out, 60);
    }

    /** RMS dB per 50ms window, streamed from the raw float file. */
    static float[] rmsFromRawFile(File raw, long frames)
            throws IOException {
        int windowFrames = Dsp.SAMPLE_RATE * 50 / 1000;
        int windows = (int) Math.max(1,
                (frames + windowFrames - 1) / windowFrames);
        float[] out = new float[windows];
        FileInputStream in = new FileInputStream(raw);
        try {
            byte[] buf = new byte[windowFrames * 2 * 4];
            for (int w = 0; w < windows; w++) {
                int read = 0;
                while (read < buf.length) {
                    int r = in.read(buf, read, buf.length - read);
                    if (r < 0) break;
                    read += r;
                }
                ByteBuffer bb = ByteBuffer.wrap(buf, 0, read)
                        .order(ByteOrder.LITTLE_ENDIAN);
                double sum = 0;
                int count = read / 4;
                for (int i = 0; i < count; i++) {
                    double v = bb.getFloat(i * 4);
                    sum += v * v;
                }
                double rms = count == 0 ? 0 : Math.sqrt(sum / count);
                out[w] = rms <= 1e-7 ? -120f
                        : (float) (20 * Math.log10(rms));
            }
        } finally {
            in.close();
        }
        return out;
    }

    // ------------------------------------------------ captions

    /**
     * Transcribes each clip's trimmed audio with Whisper and
     * returns captions on the timeline. language: "ar", "en"
     * or "auto".
     */
    public static List<Project.Caption> transcribe(
            Context context, Project project,
            LyricsModelInfo.Variant variant, String language,
            Progress progress) throws IOException {
        LyricsModelManager manager = new LyricsModelManager(context);
        if (!manager.isPresent(variant)) {
            throw new IOException("نموذج الكابشن غير منزّل بعد");
        }
        WhisperEngine engine = new WhisperEngine(variant, manager);
        List<Project.Caption> out = new ArrayList<>();
        File tmp = new File(context.getCacheDir(), "ai-caption.raw");
        long timelineCursor = 0;
        int n = project.clips.size();
        try {
            for (int i = 0; i < n; i++) {
                Project.Clip clip = project.clips.get(i);
                long clipTimelineMs = clip.timelineMs();
                if (progress != null && progress.isCancelled()) {
                    engine.cancel();
                    throw new IOException("cancelled");
                }
                if (!clip.isImage) {
                    long end = clip.trimEndMs > 0 ? clip.trimEndMs
                            : Long.MAX_VALUE;
                    AudioDecoder.Result decoded;
                    try {
                        decoded = AudioDecoder.decode(context,
                                Uri.parse(clip.uri), tmp,
                                clip.trimStartMs, end, noOpProgress(progress));
                    } catch (IOException e) {
                        timelineCursor += clipTimelineMs;
                        continue;
                    }
                    final int clipIndex = i;
                    final int clipCount = n;
                    List<Lyrics.Line> lines = engine.transcribe(
                            tmp, decoded.frames, language,
                            new WhisperEngine.Progress() {
                                @Override
                                public void onProgress(float fraction,
                                        String detail) {
                                    if (progress != null) {
                                        progress.onProgress(
                                                (clipIndex + fraction)
                                                        / clipCount,
                                                detail);
                                    }
                                }

                                @Override
                                public boolean isCancelled() {
                                    return progress != null
                                            && progress.isCancelled();
                                }

                                @Override
                                public void onWindowDone(int window,
                                        int total,
                                        List<Lyrics.Line> segments) {
                                }
                            });
                    float speed = clip.speed <= 0 ? 1f : clip.speed;
                    for (Lyrics.Line line : lines) {
                        if (line.text == null
                                || line.text.trim().isEmpty()) {
                            continue;
                        }
                        long s = timelineCursor
                                + Math.round(line.startMs / speed);
                        long e = timelineCursor
                                + Math.round(line.endMs / speed);
                        out.add(new Project.Caption(s,
                                Math.min(e, timelineCursor
                                        + clipTimelineMs),
                                line.text.trim()));
                    }
                }
                timelineCursor += clipTimelineMs;
            }
        } finally {
            //noinspection ResultOfMethodCallIgnored
            tmp.delete();
        }
        return EditMath.splitCaptions(out, 7, 44);
    }

    // ------------------------------------------------ applying cuts

    /**
     * Removes timeline ranges from the project: clips are split
     * into keep-segments, texts/images/captions are remapped,
     * music/voice-over offsets shift. Returns milliseconds cut.
     */
    public static long applyCuts(Project project,
            List<EditMath.Range> remove) {
        List<EditMath.Range> cuts = EditMath.merge(remove, 0);
        if (cuts.isEmpty()) return 0;
        long totalBefore = project.totalMs();

        List<Project.Clip> newClips = new ArrayList<>();
        long cursor = 0;
        for (Project.Clip clip : project.clips) {
            long clipStart = cursor;
            long clipEnd = cursor + clip.timelineMs();
            cursor = clipEnd;
            // Keep ranges inside this clip (timeline coords).
            List<EditMath.Range> localRemove = new ArrayList<>();
            for (EditMath.Range r : cuts) {
                long s = Math.max(r.startMs, clipStart);
                long e = Math.min(r.endMs, clipEnd);
                if (e > s) {
                    localRemove.add(new EditMath.Range(
                            s - clipStart, e - clipStart));
                }
            }
            List<EditMath.Range> keep = EditMath.keepRanges(
                    localRemove, clip.timelineMs(), 120);
            float speed = clip.speed <= 0 ? 1f : clip.speed;
            for (int k = 0; k < keep.size(); k++) {
                EditMath.Range seg = keep.get(k);
                Project.Clip copy = clip.copy();
                if (!clip.isImage) {
                    copy.trimStartMs = clip.trimStartMs
                            + Math.round(seg.startMs * speed);
                    copy.trimEndMs = clip.trimStartMs
                            + Math.round(seg.endMs * speed);
                } else {
                    copy.durationMs = seg.lengthMs();
                    copy.trimStartMs = 0;
                    copy.trimEndMs = seg.lengthMs();
                }
                // Only the last kept segment keeps the outgoing
                // transition; jump cuts get none.
                if (k < keep.size() - 1) {
                    copy.transition = "none";
                }
                newClips.add(copy);
            }
        }
        project.clips.clear();
        project.clips.addAll(newClips);

        project.captions.clear();
        // (captions remapped by caller before/after as needed)
        return totalBefore - project.totalMs();
    }

    /**
     * Full cut application including overlay remapping. Captions
     * must be passed before applyCuts clears them.
     */
    public static long applyCutsFull(Project project,
            List<EditMath.Range> remove) {
        List<Project.Caption> caps =
                new ArrayList<>(project.captions);
        List<Project.TextItem> texts = new ArrayList<>(project.texts);
        List<Project.ImageItem> images =
                new ArrayList<>(project.images);
        long cut = applyCuts(project, remove);
        project.captions.addAll(EditMath.remapCaptions(caps, remove));
        project.texts.clear();
        for (Project.TextItem t : texts) {
            long s = EditMath.remapTime(t.startMs, remove);
            long e = EditMath.remapTime(t.endMs, remove);
            if (e - s >= 150) {
                t.startMs = s;
                t.endMs = e;
                project.texts.add(t);
            }
        }
        project.images.clear();
        for (Project.ImageItem im : images) {
            long s = EditMath.remapTime(im.startMs, remove);
            long e = EditMath.remapTime(im.endMs, remove);
            if (e - s >= 150) {
                im.startMs = s;
                im.endMs = e;
                project.images.add(im);
            }
        }
        if (project.music != null) {
            project.music.startAtMs = EditMath.remapTime(
                    project.music.startAtMs, remove);
        }
        if (project.voiceover != null) {
            project.voiceover.startAtMs = EditMath.remapTime(
                    project.voiceover.startAtMs, remove);
        }
        return cut;
    }
}
