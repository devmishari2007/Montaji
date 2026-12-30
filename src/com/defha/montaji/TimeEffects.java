package com.defha.montaji;

import android.graphics.Matrix;

import androidx.media3.effect.ConvolutionFunction1D;
import androidx.media3.effect.GaussianFunction;
import androidx.media3.effect.MatrixTransformation;
import androidx.media3.effect.RgbMatrix;
import androidx.media3.effect.SeparableConvolution;

import java.util.ArrayList;
import java.util.List;

/**
 * Time-aware clip effects: transitions (fade to black/white,
 * flash, zoom, slide, blur) and the constant filter looks.
 *
 * Item-effect presentation timestamps may be item-local or
 * composition-global depending on the pipeline; each effect
 * locks its base from the first frame it sees, so the fade
 * window lands correctly either way.
 */
public final class TimeEffects {
    private TimeEffects() {}

    abstract static class Timed {
        final long durationMs;
        final long fadeInMs;
        final long fadeOutMs;
        private long baseUs = -1;

        Timed(long durationMs, long fadeInMs, long fadeOutMs) {
            this.durationMs = Math.max(1, durationMs);
            this.fadeInMs = Math.max(0, fadeInMs);
            this.fadeOutMs = Math.max(0, fadeOutMs);
        }

        /** 0 at clip start, 1 at clip end. */
        float progress(long presentationTimeUs) {
            if (baseUs < 0) baseUs = presentationTimeUs;
            long localMs = (presentationTimeUs - baseUs) / 1000;
            if (localMs < 0) localMs = 0;
            return Math.min(1f, localMs / (float) durationMs);
        }

        /** Fade-in factor 0..1 (1 = fully in). */
        float inFactor(long presentationTimeUs) {
            if (fadeInMs <= 0) return 1f;
            float p = progress(presentationTimeUs) * durationMs
                    / fadeInMs;
            return clamp01(p);
        }

        /** Fade-out factor 0..1 (1 = still fully visible). */
        float outFactor(long presentationTimeUs) {
            if (fadeOutMs <= 0) return 1f;
            float remainMs = durationMs
                    - progress(presentationTimeUs) * durationMs;
            return clamp01(remainMs / fadeOutMs);
        }

        float visibility(long presentationTimeUs) {
            return Math.min(inFactor(presentationTimeUs),
                    outFactor(presentationTimeUs));
        }
    }

    static float clamp01(float v) {
        return Math.max(0f, Math.min(1f, v));
    }

    static float ease(float t) {
        t = clamp01(t);
        return t * t * (3 - 2 * t);
    }

    /**
     * RGB matrix fade: mode 0 = to black, 1 = to white,
     * 2 = flash (white pulse at the cut).
     */
    public static final class Fade extends Timed implements RgbMatrix {
        private final int mode;

        public Fade(long durationMs, long fadeInMs, long fadeOutMs,
                int mode) {
            super(durationMs, fadeInMs, fadeOutMs);
            this.mode = mode;
        }

        @Override
        public float[] getMatrix(long presentationTimeUs,
                boolean useHdr) {
            float v = ease(visibility(presentationTimeUs));
            float[] m = new float[16];
            if (mode == 1 || mode == 2) {
                // Blend toward white: rgb' = rgb*v + (1-v)
                m[0] = v; m[5] = v; m[10] = v; m[15] = 1f;
                m[12] = 1f - v; m[13] = 1f - v; m[14] = 1f - v;
            } else {
                m[0] = v; m[5] = v; m[10] = v; m[15] = 1f;
            }
            return m;
        }

        @Override
        public boolean isNoOp(int inputWidth, int inputHeight) {
            return fadeInMs <= 0 && fadeOutMs <= 0;
        }
    }

    /** Zoom punch in/out at the cut (scale 1 -> 1.35). */
    public static final class Zoom extends Timed
            implements MatrixTransformation {
        private int width = 1;
        private int height = 1;

        public Zoom(long durationMs, long fadeInMs, long fadeOutMs) {
            super(durationMs, fadeInMs, fadeOutMs);
        }

        @Override
        public androidx.media3.common.util.Size configure(int inputWidth,
                int inputHeight) {
            width = inputWidth;
            height = inputHeight;
            return new androidx.media3.common.util.Size(inputWidth, inputHeight);
        }

        @Override
        public Matrix getMatrix(long presentationTimeUs) {
            float v = ease(visibility(presentationTimeUs));
            float scale = 1f + (1f - v) * 0.35f;
            Matrix m = new Matrix();
            m.postScale(scale, scale, width / 2f, height / 2f);
            return m;
        }

        @Override
        public boolean isNoOp(int inputWidth, int inputHeight) {
            return fadeInMs <= 0 && fadeOutMs <= 0;
        }
    }

    /** Slide in from the side / out to the other side. */
    public static final class Slide extends Timed
            implements MatrixTransformation {
        private int width = 1;

        public Slide(long durationMs, long fadeInMs, long fadeOutMs) {
            super(durationMs, fadeInMs, fadeOutMs);
        }

        @Override
        public androidx.media3.common.util.Size configure(int inputWidth,
                int inputHeight) {
            width = inputWidth;
            return new androidx.media3.common.util.Size(inputWidth, inputHeight);
        }

        @Override
        public Matrix getMatrix(long presentationTimeUs) {
            float in = ease(inFactor(presentationTimeUs));
            float out = ease(outFactor(presentationTimeUs));
            float dx = (1f - in) * width - (1f - out) * width;
            Matrix m = new Matrix();
            m.postTranslate(dx, 0);
            return m;
        }

        @Override
        public boolean isNoOp(int inputWidth, int inputHeight) {
            return fadeInMs <= 0 && fadeOutMs <= 0;
        }
    }

    /** Blur that peaks at the cut. */
    public static final class Blur extends Timed {
        public Blur(long durationMs, long fadeInMs, long fadeOutMs) {
            super(durationMs, fadeInMs, fadeOutMs);
        }

        public SeparableConvolution asEffect() {
            final Blur self = this;
            return new SeparableConvolution() {
                @Override
                public ConvolutionFunction1D getConvolution(
                        long presentationTimeUs) {
                    float v = self.visibility(presentationTimeUs);
                    float sigma = 0.01f + (1f - ease(v)) * 36f;
                    return new GaussianFunction(sigma, 2f);
                }

                @Override
                public boolean isNoOp(int w, int h) {
                    return self.fadeInMs <= 0 && self.fadeOutMs <= 0;
                }
            };
        }
    }

    // ------------------------------------------------ filters

    public static final String[] FILTER_IDS = {
            "none", "vivid", "warm", "cold", "mono", "sepia",
            "invert", "fadeFilm", "contrastPop", "soft", "night",
            "sunset"
    };

    public static final String[] FILTER_NAMES = {
            "بدون", "حيوي", "دافئ", "بارد", "أبيض وأسود", "سيبيا",
            "عكسي", "فيلم باهت", "تباين قوي", "ناعم", "ليلي",
            "غروب"
    };

    /**
     * Builds the constant-look effects for a clip: named filter
     * plus the user's brightness/contrast/saturation sliders.
     * Returned as media3 Effect objects.
     */
    public static List<androidx.media3.common.Effect> filterEffects(
            Project.Clip clip) {
        List<androidx.media3.common.Effect> out = new ArrayList<>();
        String f = clip.filter == null ? "none" : clip.filter;
        switch (f) {
            case "vivid":
                out.add(new androidx.media3.effect.HslAdjustment.Builder()
                        .adjustSaturation(35f).build());
                out.add(new androidx.media3.effect.Contrast(0.08f));
                break;
            case "warm":
                out.add(new androidx.media3.effect.RgbAdjustment.Builder()
                        .setRedScale(1.12f).setGreenScale(1.02f)
                        .setBlueScale(0.86f).build());
                out.add(new androidx.media3.effect.Brightness(0.02f));
                break;
            case "cold":
                out.add(new androidx.media3.effect.RgbAdjustment.Builder()
                        .setRedScale(0.88f).setGreenScale(1.0f)
                        .setBlueScale(1.14f).build());
                break;
            case "mono":
                out.add(androidx.media3.effect.RgbFilter
                        .createGrayscaleFilter());
                out.add(new androidx.media3.effect.Contrast(0.06f));
                break;
            case "sepia":
                out.add(sepiaMatrix());
                break;
            case "invert":
                out.add(androidx.media3.effect.RgbFilter
                        .createInvertedFilter());
                break;
            case "fadeFilm":
                out.add(new androidx.media3.effect.HslAdjustment.Builder()
                        .adjustSaturation(-35f)
                        .adjustLightness(4f).build());
                out.add(new androidx.media3.effect.Contrast(-0.12f));
                out.add(new androidx.media3.effect.Brightness(0.04f));
                break;
            case "contrastPop":
                out.add(new androidx.media3.effect.Contrast(0.22f));
                out.add(new androidx.media3.effect.HslAdjustment.Builder()
                        .adjustSaturation(15f).build());
                break;
            case "soft":
                out.add(new androidx.media3.effect.GaussianBlur(
                        6f, 2f));
                out.add(new androidx.media3.effect.Brightness(0.03f));
                break;
            case "night":
                out.add(new androidx.media3.effect.Brightness(-0.10f));
                out.add(new androidx.media3.effect.RgbAdjustment.Builder()
                        .setRedScale(0.85f).setGreenScale(0.95f)
                        .setBlueScale(1.15f).build());
                out.add(new androidx.media3.effect.Contrast(0.10f));
                break;
            case "sunset":
                out.add(new androidx.media3.effect.RgbAdjustment.Builder()
                        .setRedScale(1.18f).setGreenScale(0.96f)
                        .setBlueScale(0.78f).build());
                out.add(new androidx.media3.effect.HslAdjustment.Builder()
                        .adjustSaturation(20f).build());
                break;
            default:
                break;
        }
        if (Math.abs(clip.brightness) > 0.001f) {
            out.add(new androidx.media3.effect.Brightness(
                    clip.brightness));
        }
        if (Math.abs(clip.contrast) > 0.001f) {
            out.add(new androidx.media3.effect.Contrast(clip.contrast));
        }
        if (Math.abs(clip.saturation) > 0.001f) {
            out.add(new androidx.media3.effect.HslAdjustment.Builder()
                    .adjustSaturation(clip.saturation * 100f).build());
        }
        return out;
    }

    private static RgbMatrix sepiaMatrix() {
        return new RgbMatrix() {
            @Override
            public float[] getMatrix(long t, boolean useHdr) {
                // Standard sepia coefficients, column-major 4x4
                // with alpha passthrough (media3 RgbMatrix layout:
                // m[0..2] red row contributions etc. via shader
                // mat4 multiplication rgb * matrix).
                return new float[]{
                        0.393f, 0.349f, 0.272f, 0f,
                        0.769f, 0.686f, 0.534f, 0f,
                        0.189f, 0.168f, 0.131f, 0f,
                        0f, 0f, 0f, 1f
                };
            }

            @Override
            public boolean isNoOp(int w, int h) { return false; }
        };
    }

    /**
     * Transition effects for clip i: fade-out side from its own
     * transition setting, fade-in side from the previous clip's.
     * Both halves use the same style so the cut reads as one move.
     */
    public static List<androidx.media3.common.Effect>
            transitionEffects(Project project, int index) {
        List<androidx.media3.common.Effect> out = new ArrayList<>();
        Project.Clip clip = project.clips.get(index);
        long dur = clip.timelineMs();
        String inStyle = index > 0
                ? project.clips.get(index - 1).transition : "none";
        long inMs = index > 0
                ? project.clips.get(index - 1).transitionMs : 0;
        String outStyle = clip.transition;
        long outMs = clip.transitionMs;
        boolean hasNext = index < project.clips.size() - 1;
        if (!hasNext) { outStyle = "none"; outMs = 0; }
        if (index == 0) { inStyle = "none"; inMs = 0; }

        // In and out may differ; apply each half with its style.
        addHalf(out, inStyle, dur, inMs, 0);
        addHalf(out, outStyle, dur, 0, outMs);
        return out;
    }

    private static void addHalf(
            List<androidx.media3.common.Effect> out, String style,
            long dur, long fadeInMs, long fadeOutMs) {
        if (style == null || style.equals("none")) return;
        if (fadeInMs <= 0 && fadeOutMs <= 0) return;
        switch (style) {
            case "fadeBlack":
                out.add(new Fade(dur, fadeInMs, fadeOutMs, 0));
                break;
            case "fadeWhite":
                out.add(new Fade(dur, fadeInMs, fadeOutMs, 1));
                break;
            case "flash":
                out.add(new Fade(dur, fadeInMs, fadeOutMs, 2));
                break;
            case "zoom":
                out.add(new Zoom(dur, fadeInMs, fadeOutMs));
                break;
            case "slide":
                out.add(new Slide(dur, fadeInMs, fadeOutMs));
                break;
            case "blur":
                out.add(new Blur(dur, fadeInMs, fadeOutMs).asEffect());
                break;
            default:
                break;
        }
    }

    // ------------------------------------------------ VFX

    public static final String[] VFX_IDS = {
            "none", "vignette", "grain", "shake", "glitch",
            "pulse"
    };
    public static final String[] VFX_NAMES = {
            "بدون", "تظليل حواف", "حبيبات فيلم", "اهتزاز",
            "خلل رقمي", "نبض زوم"
    };

    /** Continuous shake (handheld energy). */
    public static final class Shake implements MatrixTransformation {
        private int width = 1;
        private int height = 1;
        private long baseUs = -1;

        @Override
        public androidx.media3.common.util.Size configure(
                int inputWidth, int inputHeight) {
            width = inputWidth;
            height = inputHeight;
            return new androidx.media3.common.util.Size(
                    inputWidth, inputHeight);
        }

        @Override
        public Matrix getMatrix(long presentationTimeUs) {
            if (baseUs < 0) baseUs = presentationTimeUs;
            double t = (presentationTimeUs - baseUs) / 1e6;
            float dx = (float) (Math.sin(t * 31) * 0.6
                    + Math.sin(t * 47 + 1.3) * 0.4)
                    * width * 0.006f;
            float dy = (float) (Math.cos(t * 37 + 0.7) * 0.6
                    + Math.sin(t * 53) * 0.4)
                    * height * 0.006f;
            Matrix m = new Matrix();
            m.postScale(1.03f, 1.03f, width / 2f, height / 2f);
            m.postTranslate(dx, dy);
            return m;
        }
    }

    /** Rhythmic zoom pulse. */
    public static final class Pulse implements MatrixTransformation {
        private int width = 1;
        private int height = 1;
        private long baseUs = -1;

        @Override
        public androidx.media3.common.util.Size configure(
                int inputWidth, int inputHeight) {
            width = inputWidth;
            height = inputHeight;
            return new androidx.media3.common.util.Size(
                    inputWidth, inputHeight);
        }

        @Override
        public Matrix getMatrix(long presentationTimeUs) {
            if (baseUs < 0) baseUs = presentationTimeUs;
            double t = (presentationTimeUs - baseUs) / 1e6;
            float scale = 1.04f + 0.04f
                    * (float) Math.sin(t * Math.PI * 2 * 1.4);
            Matrix m = new Matrix();
            m.postScale(scale, scale, width / 2f, height / 2f);
            return m;
        }
    }

    /** Digital glitch: channel swaps in short bursts. */
    public static final class Glitch implements RgbMatrix {
        private long baseUs = -1;

        @Override
        public float[] getMatrix(long presentationTimeUs,
                boolean useHdr) {
            if (baseUs < 0) baseUs = presentationTimeUs;
            long tMs = (presentationTimeUs - baseUs) / 1000;
            float[] m = new float[16];
            // Burst pattern: 90ms glitch every ~1.4s.
            boolean burst = (tMs % 1400) < 90
                    || (tMs % 3700) < 60;
            if (!burst) {
                m[0] = 1; m[5] = 1; m[10] = 1; m[15] = 1;
                return m;
            }
            // Swap R/B and boost green: classic RGB split look.
            m[2] = 1.1f;   // R out = B in
            m[5] = 1.15f;  // G boosted
            m[8] = 1.1f;   // B out = R in
            m[15] = 1;
            return m;
        }
    }

    /** HD enhance: separable sharpen kernel. */
    public static androidx.media3.common.Effect enhanceEffect() {
        return new SeparableConvolution() {
            @Override
            public ConvolutionFunction1D getConvolution(
                    long presentationTimeUs) {
                return new ConvolutionFunction1D() {
                    @Override public float domainStart() {
                        return -1f;
                    }
                    @Override public float domainEnd() {
                        return 1f;
                    }
                    @Override public float value(float x) {
                        if (x == 0f) return 1.5f;
                        if (x == -1f || x == 1f) return -0.25f;
                        return 0f;
                    }
                };
            }
        };
    }

    /**
     * VFX + enhance effects for a clip. Vignette and grain are
     * drawn by the overlay renderer (they sit above the frame);
     * shake/pulse/glitch/enhance are frame effects here.
     */
    public static List<androidx.media3.common.Effect>
            vfxEffects(Project.Clip clip) {
        List<androidx.media3.common.Effect> out = new ArrayList<>();
        if (clip.enhance) out.add(enhanceEffect());
        switch (clip.vfx == null ? "none" : clip.vfx) {
            case "shake": out.add(new Shake()); break;
            case "pulse": out.add(new Pulse()); break;
            case "glitch": out.add(new Glitch()); break;
            default: break;
        }
        return out;
    }

    public static final String[] TRANSITION_IDS = {
            "none", "fadeBlack", "fadeWhite", "zoom", "slide",
            "flash", "blur"
    };
    public static final String[] TRANSITION_NAMES = {
            "بدون", "تلاشي أسود", "تلاشي أبيض", "زوم", "انزلاق",
            "وميض", "ضبابي"
    };
}
