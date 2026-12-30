package com.defha.montaji;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * The whole edit as plain data: clips on the main track, text and
 * image overlays, captions, one music track and one voice-over
 * track, plus canvas/export settings. Serialized to JSON so a
 * project survives closing the app; media stays where the user
 * picked it (persisted URI permission), nothing is copied.
 */
public final class Project {
    public String id = UUID.randomUUID().toString();
    public String name = "مشروع جديد";
    public long createdMs = System.currentTimeMillis();
    public long modifiedMs = createdMs;

    public final List<Clip> clips = new ArrayList<>();
    public final List<TextItem> texts = new ArrayList<>();
    public final List<ImageItem> images = new ArrayList<>();
    public final List<Caption> captions = new ArrayList<>();
    public AudioTrack music;      // null when absent
    public AudioTrack voiceover;  // null when absent

    /** Canvas: "original", "9:16", "16:9", "1:1", "4:5", "3:4". */
    public String ratio = "original";
    /** true = fill/crop to canvas, false = fit with bars. */
    public boolean fillCanvas = true;
    public boolean muteOriginal = false;
    public float originalVolume = 1f;

    // Caption look (global, like CapCut caption templates).
    public boolean captionsBurned = true;
    public String captionStyle = "pop"; // pop, karaoke, box, fade, none-anim
    public int captionColor = 0xFFFFFFFF;
    public int captionHighlight = 0xFFFFD60A;
    public float captionSize = 0.045f;  // fraction of canvas height
    public float captionY = 0.82f;      // center, fraction of height

    public static final class Clip {
        public String uri = "";
        public String name = "";
        public boolean isImage = false;
        public long durationMs = 0;      // source duration
        public int width = 0;
        public int height = 0;
        public long trimStartMs = 0;
        public long trimEndMs = 0;       // 0 = to the end
        public float speed = 1f;
        public float volume = 1f;
        public boolean muted = false;
        public String filter = "none";
        public float brightness = 0f;    // -0.5..0.5
        public float contrast = 0f;      // -0.5..0.5
        public float saturation = 0f;    // -1..1
        public int rotation = 0;         // 0, 90, 180, 270
        public boolean flipH = false;
        /** Transition INTO the next clip: none, fadeBlack,
         *  fadeWhite, zoom, slide, flash, blur. */
        public String transition = "none";
        public long transitionMs = 500;
        /** Speed curve: 0 none, 1 slow-fast-slow, 2 ramp up,
         *  3 ramp down, 4 fast-slow-fast. */
        public int speedCurve = 0;
        /** Visual effect: none, vignette, grain, shake,
         *  glitch, pulse. */
        public String vfx = "none";
        /** HD enhance: sharpen + clarity. */
        public boolean enhance = false;

        public long sourceSpanMs() {
            long end = trimEndMs > 0 ? trimEndMs : durationMs;
            return Math.max(0, end - trimStartMs);
        }

        /** Duration this clip occupies on the timeline. */
        public long timelineMs() {
            float s = speed <= 0 ? 1f : speed;
            if (speedCurve != 0 && !isImage) {
                return EditMath.curveTimelineMs(sourceSpanMs(),
                        s, speedCurve);
            }
            return Math.round(sourceSpanMs() / s);
        }

        public Clip copy() {
            Clip c = new Clip();
            c.uri = uri; c.name = name; c.isImage = isImage;
            c.durationMs = durationMs; c.width = width;
            c.height = height; c.trimStartMs = trimStartMs;
            c.trimEndMs = trimEndMs; c.speed = speed;
            c.volume = volume; c.muted = muted; c.filter = filter;
            c.brightness = brightness; c.contrast = contrast;
            c.saturation = saturation; c.rotation = rotation;
            c.flipH = flipH; c.transition = transition;
            c.transitionMs = transitionMs;
            c.speedCurve = speedCurve; c.vfx = vfx;
            c.enhance = enhance;
            return c;
        }

        JSONObject toJson() throws Exception {
            JSONObject o = new JSONObject();
            o.put("uri", uri); o.put("name", name);
            o.put("isImage", isImage);
            o.put("durationMs", durationMs);
            o.put("width", width); o.put("height", height);
            o.put("trimStartMs", trimStartMs);
            o.put("trimEndMs", trimEndMs);
            o.put("speed", speed); o.put("volume", volume);
            o.put("muted", muted); o.put("filter", filter);
            o.put("brightness", brightness);
            o.put("contrast", contrast);
            o.put("saturation", saturation);
            o.put("rotation", rotation); o.put("flipH", flipH);
            o.put("transition", transition);
            o.put("transitionMs", transitionMs);
            o.put("speedCurve", speedCurve); o.put("vfx", vfx);
            o.put("enhance", enhance);
            return o;
        }

        static Clip fromJson(JSONObject o) {
            Clip c = new Clip();
            c.uri = o.optString("uri", "");
            c.name = o.optString("name", "");
            c.isImage = o.optBoolean("isImage", false);
            c.durationMs = o.optLong("durationMs", 0);
            c.width = o.optInt("width", 0);
            c.height = o.optInt("height", 0);
            c.trimStartMs = o.optLong("trimStartMs", 0);
            c.trimEndMs = o.optLong("trimEndMs", 0);
            c.speed = (float) o.optDouble("speed", 1);
            c.volume = (float) o.optDouble("volume", 1);
            c.muted = o.optBoolean("muted", false);
            c.filter = o.optString("filter", "none");
            c.brightness = (float) o.optDouble("brightness", 0);
            c.contrast = (float) o.optDouble("contrast", 0);
            c.saturation = (float) o.optDouble("saturation", 0);
            c.rotation = o.optInt("rotation", 0);
            c.flipH = o.optBoolean("flipH", false);
            c.transition = o.optString("transition", "none");
            c.transitionMs = o.optLong("transitionMs", 500);
            c.speedCurve = o.optInt("speedCurve", 0);
            c.vfx = o.optString("vfx", "none");
            c.enhance = o.optBoolean("enhance", false);
            return c;
        }
    }

    public static final class TextItem {
        public String text = "نص";
        public long startMs = 0;
        public long endMs = 3000;
        public int color = 0xFFFFFFFF;
        public boolean bgEnabled = false;
        public int bgColor = 0xAA000000;
        public boolean outline = true;
        public boolean bold = true;
        public float size = 0.055f;  // fraction of canvas height
        public float x = 0.5f;       // center, fraction of width
        public float y = 0.5f;       // center, fraction of height
        /** none, fade, pop, slideUp, typewriter, bounce */
        public String animation = "pop";
        /** Keyframe end position; -1 = stay at x/y. */
        public float x2 = -1f;
        public float y2 = -1f;
        public boolean hidden = false;

        JSONObject toJson() throws Exception {
            JSONObject o = new JSONObject();
            o.put("text", text); o.put("startMs", startMs);
            o.put("endMs", endMs); o.put("color", color);
            o.put("bgEnabled", bgEnabled); o.put("bgColor", bgColor);
            o.put("outline", outline); o.put("bold", bold);
            o.put("size", size); o.put("x", x); o.put("y", y);
            o.put("animation", animation);
            o.put("x2", x2); o.put("y2", y2);
            o.put("hidden", hidden);
            return o;
        }

        static TextItem fromJson(JSONObject o) {
            TextItem t = new TextItem();
            t.text = o.optString("text", "");
            t.startMs = o.optLong("startMs", 0);
            t.endMs = o.optLong("endMs", 3000);
            t.color = o.optInt("color", 0xFFFFFFFF);
            t.bgEnabled = o.optBoolean("bgEnabled", false);
            t.bgColor = o.optInt("bgColor", 0xAA000000);
            t.outline = o.optBoolean("outline", true);
            t.bold = o.optBoolean("bold", true);
            t.size = (float) o.optDouble("size", 0.055);
            t.x = (float) o.optDouble("x", 0.5);
            t.y = (float) o.optDouble("y", 0.5);
            t.animation = o.optString("animation", "pop");
            t.x2 = (float) o.optDouble("x2", -1);
            t.y2 = (float) o.optDouble("y2", -1);
            t.hidden = o.optBoolean("hidden", false);
            return t;
        }
    }

    public static final class ImageItem {
        public String uri = "";
        public String name = "";
        public long startMs = 0;
        public long endMs = 3000;
        public float x = 0.5f;
        public float y = 0.35f;
        public float scale = 0.4f;   // width fraction of canvas
        public float rotation = 0f;
        public float opacity = 1f;
        public String animation = "fade"; // none, fade, pop
        public boolean hidden = false;

        JSONObject toJson() throws Exception {
            JSONObject o = new JSONObject();
            o.put("uri", uri); o.put("name", name);
            o.put("startMs", startMs); o.put("endMs", endMs);
            o.put("x", x); o.put("y", y); o.put("scale", scale);
            o.put("rotation", rotation); o.put("opacity", opacity);
            o.put("animation", animation);
            return o;
        }

        static ImageItem fromJson(JSONObject o) {
            ImageItem i = new ImageItem();
            i.uri = o.optString("uri", "");
            i.name = o.optString("name", "");
            i.startMs = o.optLong("startMs", 0);
            i.endMs = o.optLong("endMs", 3000);
            i.x = (float) o.optDouble("x", 0.5);
            i.y = (float) o.optDouble("y", 0.35);
            i.scale = (float) o.optDouble("scale", 0.4);
            i.rotation = (float) o.optDouble("rotation", 0);
            i.opacity = (float) o.optDouble("opacity", 1);
            i.animation = o.optString("animation", "fade");
            i.hidden = o.optBoolean("hidden", false);
            return i;
        }
    }

    public static final class Caption {
        public long startMs;
        public long endMs;
        public String text = "";

        public Caption() {}
        public Caption(long startMs, long endMs, String text) {
            this.startMs = startMs;
            this.endMs = Math.max(endMs, startMs + 200);
            this.text = text == null ? "" : text.trim();
        }

        JSONObject toJson() throws Exception {
            JSONObject o = new JSONObject();
            o.put("startMs", startMs); o.put("endMs", endMs);
            o.put("text", text);
            return o;
        }

        static Caption fromJson(JSONObject o) {
            return new Caption(o.optLong("startMs", 0),
                    o.optLong("endMs", 0), o.optString("text", ""));
        }
    }

    public static final class AudioTrack {
        public String uri = "";
        public String name = "";
        public long durationMs = 0;
        public float volume = 0.6f;
        public long startAtMs = 0;     // timeline offset
        public long trimStartMs = 0;
        public long trimEndMs = 0;     // 0 = to the end
        public long fadeInMs = 0;
        public long fadeOutMs = 0;
        public boolean loop = false;

        JSONObject toJson() throws Exception {
            JSONObject o = new JSONObject();
            o.put("uri", uri); o.put("name", name);
            o.put("durationMs", durationMs); o.put("volume", volume);
            o.put("startAtMs", startAtMs);
            o.put("trimStartMs", trimStartMs);
            o.put("trimEndMs", trimEndMs);
            o.put("fadeInMs", fadeInMs); o.put("fadeOutMs", fadeOutMs);
            o.put("loop", loop);
            return o;
        }

        static AudioTrack fromJson(JSONObject o) {
            if (o == null) return null;
            AudioTrack a = new AudioTrack();
            a.uri = o.optString("uri", "");
            a.name = o.optString("name", "");
            a.durationMs = o.optLong("durationMs", 0);
            a.volume = (float) o.optDouble("volume", 0.6);
            a.startAtMs = o.optLong("startAtMs", 0);
            a.trimStartMs = o.optLong("trimStartMs", 0);
            a.trimEndMs = o.optLong("trimEndMs", 0);
            a.fadeInMs = o.optLong("fadeInMs", 0);
            a.fadeOutMs = o.optLong("fadeOutMs", 0);
            a.loop = o.optBoolean("loop", false);
            return a;
        }
    }

    public long totalMs() {
        long t = 0;
        for (Clip c : clips) t += c.timelineMs();
        return t;
    }

    /** Timeline start of clip index i. */
    public long clipStartMs(int index) {
        long t = 0;
        for (int i = 0; i < index && i < clips.size(); i++) {
            t += clips.get(i).timelineMs();
        }
        return t;
    }

    /** Index of the clip under a timeline position, or -1. */
    public int clipIndexAt(long timelineMs) {
        long t = 0;
        for (int i = 0; i < clips.size(); i++) {
            long d = clips.get(i).timelineMs();
            if (timelineMs < t + d) return i;
            t += d;
        }
        return clips.isEmpty() ? -1 : clips.size() - 1;
    }

    public String toJson() throws Exception {
        JSONObject o = new JSONObject();
        o.put("id", id); o.put("name", name);
        o.put("createdMs", createdMs); o.put("modifiedMs", modifiedMs);
        JSONArray arr = new JSONArray();
        for (Clip c : clips) arr.put(c.toJson());
        o.put("clips", arr);
        arr = new JSONArray();
        for (TextItem t : texts) arr.put(t.toJson());
        o.put("texts", arr);
        arr = new JSONArray();
        for (ImageItem i : images) arr.put(i.toJson());
        o.put("images", arr);
        arr = new JSONArray();
        for (Caption c : captions) arr.put(c.toJson());
        o.put("captions", arr);
        if (music != null) o.put("music", music.toJson());
        if (voiceover != null) o.put("voiceover", voiceover.toJson());
        o.put("ratio", ratio); o.put("fillCanvas", fillCanvas);
        o.put("muteOriginal", muteOriginal);
        o.put("originalVolume", originalVolume);
        o.put("captionsBurned", captionsBurned);
        o.put("captionStyle", captionStyle);
        o.put("captionColor", captionColor);
        o.put("captionHighlight", captionHighlight);
        o.put("captionSize", captionSize);
        o.put("captionY", captionY);
        return o.toString();
    }

    public static Project fromJson(String json) throws Exception {
        JSONObject o = new JSONObject(json);
        Project p = new Project();
        p.id = o.optString("id", p.id);
        p.name = o.optString("name", p.name);
        p.createdMs = o.optLong("createdMs", p.createdMs);
        p.modifiedMs = o.optLong("modifiedMs", p.modifiedMs);
        JSONArray arr = o.optJSONArray("clips");
        if (arr != null) for (int i = 0; i < arr.length(); i++) {
            p.clips.add(Clip.fromJson(arr.getJSONObject(i)));
        }
        arr = o.optJSONArray("texts");
        if (arr != null) for (int i = 0; i < arr.length(); i++) {
            p.texts.add(TextItem.fromJson(arr.getJSONObject(i)));
        }
        arr = o.optJSONArray("images");
        if (arr != null) for (int i = 0; i < arr.length(); i++) {
            p.images.add(ImageItem.fromJson(arr.getJSONObject(i)));
        }
        arr = o.optJSONArray("captions");
        if (arr != null) for (int i = 0; i < arr.length(); i++) {
            p.captions.add(Caption.fromJson(arr.getJSONObject(i)));
        }
        p.music = AudioTrack.fromJson(o.optJSONObject("music"));
        p.voiceover = AudioTrack.fromJson(o.optJSONObject("voiceover"));
        p.ratio = o.optString("ratio", "original");
        p.fillCanvas = o.optBoolean("fillCanvas", true);
        p.muteOriginal = o.optBoolean("muteOriginal", false);
        p.originalVolume = (float) o.optDouble("originalVolume", 1);
        p.captionsBurned = o.optBoolean("captionsBurned", true);
        p.captionStyle = o.optString("captionStyle", "pop");
        p.captionColor = o.optInt("captionColor", 0xFFFFFFFF);
        p.captionHighlight = o.optInt("captionHighlight", 0xFFFFD60A);
        p.captionSize = (float) o.optDouble("captionSize", 0.045);
        p.captionY = (float) o.optDouble("captionY", 0.82);
        return p;
    }
}
