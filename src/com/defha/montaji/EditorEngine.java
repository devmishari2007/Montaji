package com.defha.montaji;

import android.content.Context;
import android.net.Uri;

import androidx.media3.common.Effect;
import androidx.media3.common.MediaItem;
import androidx.media3.common.MimeTypes;
import androidx.media3.common.audio.AudioProcessor;
import androidx.media3.common.audio.DefaultGainProvider;
import androidx.media3.common.audio.GainProcessor;
import androidx.media3.effect.OverlayEffect;
import androidx.media3.effect.Presentation;
import androidx.media3.effect.ScaleAndRotateTransformation;
import androidx.media3.transformer.Composition;
import androidx.media3.transformer.DefaultEncoderFactory;
import androidx.media3.transformer.EditedMediaItem;
import androidx.media3.transformer.EditedMediaItemSequence;
import androidx.media3.transformer.Effects;
import androidx.media3.transformer.Transformer;
import androidx.media3.transformer.VideoEncoderSettings;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * Turns a Project into a Media3 Composition — the same
 * composition drives the live preview (CompositionPlayer) and
 * the export (Transformer), so what the user sees is what
 * renders. No watermark anywhere.
 */
public final class EditorEngine {
    private EditorEngine() {}

    /** Output canvas size for a quality tier (short side px). */
    public static int[] canvasSize(Project project, int shortSide) {
        float aspect = aspectOf(project);
        int w, h;
        if (aspect >= 1f) {
            h = shortSide;
            w = Math.round(shortSide * aspect);
        } else {
            w = shortSide;
            h = Math.round(shortSide / aspect);
        }
        // Encoders want even dimensions.
        w = Math.max(2, w - (w % 2));
        h = Math.max(2, h - (h % 2));
        return new int[]{w, h};
    }

    public static float aspectOf(Project project) {
        switch (project.ratio == null ? "original" : project.ratio) {
            case "9:16": return 9f / 16f;
            case "16:9": return 16f / 9f;
            case "1:1": return 1f;
            case "4:5": return 4f / 5f;
            case "3:4": return 3f / 4f;
            default:
                for (Project.Clip c : project.clips) {
                    if (c.width > 0 && c.height > 0) {
                        return c.width / (float) c.height;
                    }
                }
                return 16f / 9f;
        }
    }

    /**
     * @param shortSide canvas short side for overlays/presentation
     * @param forExport true when building for Transformer
     */
    public static Composition buildComposition(Context context,
            Project project, int shortSide, int fpsCap) {
        int[] size = canvasSize(project, shortSide);
        List<EditedMediaItemSequence> sequences = new ArrayList<>();

        // Main track.
        List<EditedMediaItem> mainItems = new ArrayList<>();
        for (int i = 0; i < project.clips.size(); i++) {
            mainItems.add(buildClipItem(project, i, fpsCap));
        }
        sequences.add(EditedMediaItemSequence
                .withAudioAndVideoFrom(mainItems));

        // Music + voice-over as parallel audio sequences.
        if (project.music != null && !project.music.uri.isEmpty()) {
            sequences.add(audioSequence(project.music,
                    project.totalMs()));
        }
        if (project.voiceover != null
                && !project.voiceover.uri.isEmpty()) {
            sequences.add(audioSequence(project.voiceover,
                    project.totalMs()));
        }

        // Composition-level: canvas presentation + overlays.
        List<Effect> compEffects = new ArrayList<>();
        int layout = project.fillCanvas
                ? Presentation.LAYOUT_SCALE_TO_FIT_WITH_CROP
                : Presentation.LAYOUT_SCALE_TO_FIT;
        compEffects.add(Presentation.createForWidthAndHeight(
                size[0], size[1], layout));
        boolean hasOverlays = !project.texts.isEmpty()
                || !project.images.isEmpty()
                || (project.captionsBurned
                        && !project.captions.isEmpty());
        if (hasOverlays) {
            compEffects.add(new OverlayEffect(Collections
                    .<androidx.media3.effect.TextureOverlay>
                            singletonList(new OverlayRenderer(
                                    context, project,
                                    size[0], size[1]))));
        }
        Effects compFx = new Effects(
                Collections.<AudioProcessor>emptyList(), compEffects);

        return new Composition.Builder(sequences)
                .setEffects(compFx)
                .setHdrMode(Composition
                        .HDR_MODE_TONE_MAP_HDR_TO_SDR_USING_OPEN_GL)
                .build();
    }

    private static EditedMediaItem buildClipItem(Project project,
            int index, int fpsCap) {
        Project.Clip clip = project.clips.get(index);
        MediaItem.Builder media = new MediaItem.Builder()
                .setUri(Uri.parse(clip.uri));
        if (!clip.isImage) {
            MediaItem.ClippingConfiguration.Builder clipCfg =
                    new MediaItem.ClippingConfiguration.Builder()
                            .setStartPositionMs(clip.trimStartMs);
            if (clip.trimEndMs > 0) {
                clipCfg.setEndPositionMs(clip.trimEndMs);
            }
            media.setClippingConfiguration(clipCfg.build());
        }
        EditedMediaItem.Builder item =
                new EditedMediaItem.Builder(media.build());
        if (clip.isImage) {
            long durMs = clip.sourceSpanMs() > 0
                    ? clip.sourceSpanMs() : 3000;
            item.setDurationUs(durMs * 1000);
            item.setFrameRate(fpsCap > 0 ? fpsCap : 30);
            item.setRemoveAudio(true);
        } else {
            // Explicit source duration: CompositionPlayer needs it.
            if (clip.durationMs > 0) {
                item.setDurationUs(clip.durationMs * 1000);
            }
            if (fpsCap > 0) item.setFrameRate(fpsCap);
        }
        if (clip.speedCurve != 0 && !clip.isImage) {
            item.setSpeed(new androidx.media3.common.SpeedParameters(
                    new CurveSpeed(clip), true));
        } else if (Math.abs(clip.speed - 1f) > 0.001f) {
            item.setSpeed(new androidx.media3.common.SpeedParameters(
                    new ConstantSpeed(clip.speed), true));
        }

        List<Effect> videoFx = new ArrayList<>();
        videoFx.addAll(TimeEffects.filterEffects(clip));
        if (clip.rotation != 0 || clip.flipH) {
            videoFx.add(new ScaleAndRotateTransformation.Builder()
                    .setScale(clip.flipH ? -1f : 1f, 1f)
                    .setRotationDegrees(clip.rotation)
                    .build());
        }
        videoFx.addAll(TimeEffects.vfxEffects(clip));
        videoFx.addAll(TimeEffects.transitionEffects(project, index));

        List<AudioProcessor> audioFx = new ArrayList<>();
        float vol = project.muteOriginal || clip.muted
                ? 0f : clip.volume * project.originalVolume;
        if (Math.abs(vol - 1f) > 0.001f && !clip.isImage) {
            audioFx.add(new GainProcessor(
                    new DefaultGainProvider.Builder(vol).build()));
        }
        item.setEffects(new Effects(audioFx, videoFx));
        return item.build();
    }

    private static EditedMediaItemSequence audioSequence(
            Project.AudioTrack track, long totalMs) {
        EditedMediaItemSequence.Builder seq =
                new EditedMediaItemSequence.Builder(
                        java.util.Collections.singleton(
                                androidx.media3.common.C.TRACK_TYPE_AUDIO));
        if (track.startAtMs > 0) {
            seq.addGap(track.startAtMs * 1000);
        }
        MediaItem.Builder media = new MediaItem.Builder()
                .setUri(Uri.parse(track.uri));
        MediaItem.ClippingConfiguration.Builder clipCfg =
                new MediaItem.ClippingConfiguration.Builder()
                        .setStartPositionMs(track.trimStartMs);
        if (track.trimEndMs > 0) {
            clipCfg.setEndPositionMs(track.trimEndMs);
        }
        media.setClippingConfiguration(clipCfg.build());

        long spanMs = (track.trimEndMs > 0 ? track.trimEndMs
                : track.durationMs) - track.trimStartMs;
        DefaultGainProvider.Builder gain =
                new DefaultGainProvider.Builder(track.volume);
        if (track.fadeInMs > 0) {
            gain.addFadeAt(0, track.fadeInMs * 1000,
                    DefaultGainProvider.FADE_IN_LINEAR);
        }
        if (track.fadeOutMs > 0 && spanMs > track.fadeOutMs) {
            gain.addFadeAt((spanMs - track.fadeOutMs) * 1000,
                    track.fadeOutMs * 1000,
                    DefaultGainProvider.FADE_OUT_LINEAR);
        }
        EditedMediaItem item = new EditedMediaItem.Builder(
                media.build())
                .setRemoveVideo(true)
                .setEffects(new Effects(
                        Collections.<AudioProcessor>singletonList(
                                new GainProcessor(gain.build())),
                        Collections.<Effect>emptyList()))
                .build();
        seq.addItem(item);
        seq.setIsLooping(track.loop);
        return seq.build();
    }

    /** Constant speed provider for clip speed. */
    static final class ConstantSpeed
            implements androidx.media3.common.audio.SpeedProvider {
        private final float speed;
        ConstantSpeed(float speed) { this.speed = speed; }
        @Override public float getSpeed(long timeUs) { return speed; }
        @Override public long getNextSpeedChangeTimeUs(long timeUs) {
            return androidx.media3.common.C.TIME_UNSET;
        }
    }

    /**
     * Speed-curve provider: speed varies smoothly across the
     * clip span. timeUs is source-media time; the next change
     * is reported in 100ms steps so the engine re-samples.
     */
    static final class CurveSpeed
            implements androidx.media3.common.audio.SpeedProvider {
        private final float base;
        private final int curve;
        private final long startUs;
        private final long spanUs;

        CurveSpeed(Project.Clip clip) {
            base = clip.speed <= 0 ? 1f : clip.speed;
            curve = clip.speedCurve;
            startUs = clip.trimStartMs * 1000;
            spanUs = Math.max(1, clip.sourceSpanMs() * 1000);
        }

        @Override public float getSpeed(long timeUs) {
            float frac = (timeUs - startUs) / (float) spanUs;
            return Math.max(0.1f,
                    base * EditMath.curveMultiplier(curve, frac));
        }

        @Override public long getNextSpeedChangeTimeUs(long timeUs) {
            return timeUs + 100_000;
        }
    }

    /**
     * Export transformer: H.264 + AAC MP4, high bitrate for the
     * chosen quality, no watermark. qualityShortSide: 720/1080/
     * 1440/2160 (canvas short side); fps 24/30/60.
     */
    public static Transformer buildExporter(Context context,
            int qualityShortSide, int fps,
            Transformer.Listener listener) {
        // ~0.22 bits per pixel-frame at 1080p30 ≈ 14 Mbps;
        // scale by area and fps, floor 4 Mbps, cap 50 Mbps.
        double pixels = qualityShortSide * qualityShortSide
                * 16.0 / 9.0;
        int bitrate = (int) Math.max(4_000_000,
                Math.min(50_000_000, pixels * fps * 0.22));
        VideoEncoderSettings videoSettings =
                new VideoEncoderSettings.Builder()
                        .setBitrate(bitrate)
                        .setBitrateMode(android.media
                                .MediaCodecInfo.EncoderCapabilities
                                .BITRATE_MODE_VBR)
                        .build();
        DefaultEncoderFactory encoderFactory =
                new DefaultEncoderFactory.Builder(context)
                        .setRequestedVideoEncoderSettings(videoSettings)
                        .setEnableFallback(true)
                        .build();
        return new Transformer.Builder(context)
                .setVideoMimeType(MimeTypes.VIDEO_H264)
                .setAudioMimeType(MimeTypes.AUDIO_AAC)
                .setEncoderFactory(encoderFactory)
                .addListener(listener)
                .build();
    }
}
