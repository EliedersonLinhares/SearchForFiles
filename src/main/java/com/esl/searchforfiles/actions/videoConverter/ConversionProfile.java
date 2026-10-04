package com.esl.searchforfiles.actions.videoConverter;

import com.esl.searchforfiles.localization.I18N;

import java.util.Map;

/**
 * Opções de conversão escolhidas pelo usuário, repassadas para o FFmpegConverter (JNI).
 */
public record ConversionProfile(
        String containerExtension,
        String videoCodec,
        String audioCodec,
        int outWidth,
        int outHeight,
        long videoBitrate,
        long audioBitrate,
        int crf,
        String preset,
        int maxThreads
) {

    public boolean isCopyVideo() {
        return "copy".equalsIgnoreCase(videoCodec);
    }

    public boolean isCopyAudio() {
        return "copy".equalsIgnoreCase(audioCodec);
    }

    // ------------------------------------------------------------------
    // Presets combinando container + codecs (mostrados na UI)
    // ------------------------------------------------------------------
    public enum FormatPreset {
        MP4_H264("conversionProfile.format.mp4H264", "mp4", "libx264", "aac"),
        MP4_H265("conversionProfile.format.mp4H265", "mp4", "libx265", "aac"),
        MKV_H264("conversionProfile.format.mkvH264", "mkv", "libx264", "aac"),
        WEBM_VP9("conversionProfile.format.webmVp9", "webm", "libvpx-vp9", "libopus"),
        AVI_MPEG4("conversionProfile.format.aviMpeg4", "avi", "mpeg4", "libmp3lame"),
        COPY_REMUX("conversionProfile.format.copyRemux", "mp4", "copy", "copy");

        private final String i18nKey;
        public final String extension;
        public final String videoCodec;
        public final String audioCodec;

        FormatPreset(String i18nKey, String extension, String videoCodec, String audioCodec) {
            this.i18nKey = i18nKey;
            this.extension = extension;
            this.videoCodec = videoCodec;
            this.audioCodec = audioCodec;
        }

        /**
         * Traduzido sob demanda a cada chamada — não há cache.
         * O JComboBox<FormatPreset> desenha o texto correto automaticamente
         * assim que for repintado, sem precisar recriar o modelo.
         */
        @Override
        public String toString() {
            return I18N.get(i18nKey);
        }
    }

    // ------------------------------------------------------------------
    // Resolução de saída
    // ------------------------------------------------------------------
    public enum ResolutionOption {
        ORIGINAL("conversionProfile.resolution.original", 0, 0),
        R_2160P("conversionProfile.resolution.2160p", 3840, 2160),
        R_1080P("conversionProfile.resolution.1080p", 1920, 1080),
        R_720P("conversionProfile.resolution.720p", 1280, 720),
        R_480P("conversionProfile.resolution.480p", 854, 480);

        private final String i18nKey;
        public final int width;
        public final int height;

        ResolutionOption(String i18nKey, int width, int height) {
            this.i18nKey = i18nKey;
            this.width = width;
            this.height = height;
        }

        @Override
        public String toString() {
            return I18N.get(i18nKey);
        }
    }

    // ------------------------------------------------------------------
    // Qualidade (mapeada para CRF — quanto menor, melhor a qualidade)
    // ------------------------------------------------------------------
    public enum QualityOption {
        HIGH("conversionProfile.quality.high", 18, "slow"),
        NORMAL("conversionProfile.quality.normal", 23, "medium"),
        SMALL("conversionProfile.quality.small", 28, "fast"),
        VERY_SMALL("conversionProfile.quality.verySmall", 32, "faster");

        private final String i18nKey;
        public final int crf;
        public final String preset;

        QualityOption(String i18nKey, int crf, String preset) {
            this.i18nKey = i18nKey;
            this.crf = crf;
            this.preset = preset;
        }

        @Override
        public String toString() {
            return I18N.get(i18nKey);
        }
    }

    public enum CpuLimitOption {
        LOW("conversionProfile.cpuLimit.low", 0.25, "ultrafast"),
        MEDIUM("conversionProfile.cpuLimit.medium", 0.50, "fast"),
        HIGH("conversionProfile.cpuLimit.high", 0.75, "medium"),
        MAX("conversionProfile.cpuLimit.max", 1.0, null);

        private final String i18nKey;
        public final double fraction;
        public final String forcedPreset;

        CpuLimitOption(String i18nKey, double fraction, String forcedPreset) {
            this.i18nKey = i18nKey;
            this.fraction = fraction;
            this.forcedPreset = forcedPreset;
        }

        public int toThreadCount() {
            if (this == MAX) return 0;
            int cores = Runtime.getRuntime().availableProcessors();
            return Math.max(1, (int) Math.round(cores * fraction));
        }

        @Override
        public String toString() {
            return I18N.get(i18nKey);
        }
    }

    public static ConversionProfile from(FormatPreset format, ResolutionOption resolution,
                                         QualityOption quality, CpuLimitOption cpuLimit) {
        boolean copy = format.videoCodec.equals("copy");
        String effectivePreset = cpuLimit.forcedPreset != null ? cpuLimit.forcedPreset : quality.preset;

        return new ConversionProfile(
                format.extension,
                format.videoCodec,
                format.audioCodec,
                resolution.width,
                resolution.height,
                0L,
                0L,
                copy ? -1 : quality.crf,
                copy ? "" : effectivePreset,
                copy ? 0 : cpuLimit.toThreadCount()
        );
    }

    // ------------------------------------------------------------------
    // Heurística de estimativa de tamanho — sem texto de UI, não precisa de i18n
    // ------------------------------------------------------------------

    private static double bitsPerPixelFor(QualityOption quality) {
        return switch (quality) {
            case HIGH -> 0.12;
            case NORMAL -> 0.08;
            case SMALL -> 0.05;
            case VERY_SMALL -> 0.03;
        };
    }

    private static double codecEfficiencyFactor(String videoCodec) {
        return switch (videoCodec) {
            case "libx265" -> 0.60;
            case "libvpx-vp9" -> 0.65;
            case "mpeg4" -> 1.40;
            default -> 1.0;
        };
    }

    private static long defaultAudioBitrateFor(String audioCodec) {
        return switch (audioCodec) {
            case "libmp3lame" -> 192_000L;
            case "libopus" -> 128_000L;
            case "aac" -> 128_000L;
            default -> 160_000L;
        };
    }

    public long estimateVideoBitrate(QualityOption quality, int effectiveWidth, int effectiveHeight, double fps) {
        if (videoBitrate > 0) {
            return videoBitrate;
        }
        double bpp = bitsPerPixelFor(quality) * codecEfficiencyFactor(videoCodec);
        double safeFps = fps > 0 ? fps : 30.0;
        return (long) (effectiveWidth * effectiveHeight * safeFps * bpp);
    }

    public long estimateAudioBitrate() {
        return audioBitrate > 0 ? audioBitrate : defaultAudioBitrateFor(audioCodec);
    }
}