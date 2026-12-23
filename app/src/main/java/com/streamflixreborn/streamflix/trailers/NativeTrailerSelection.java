package com.streamflixreborn.streamflix.trailers;

import java.net.URI;
import java.util.List;

/** Deterministic preview selection. Accepts only independently playable HTTPS media URLs. */
public final class NativeTrailerSelection {
    private static final int MAX_HEIGHT = 720;
    private NativeTrailerSelection() {}

    public static final class Option {
        public final String url;
        public final int quality;
        public Option(String url, int quality) { this.url = url; this.quality = quality; }
    }

    /** A combined video has no separate audio URL; split media is never returned without audio. */
    public static final class Media {
        public final String videoUrl;
        public final String audioUrl;
        public Media(String videoUrl, String audioUrl) {
            this.videoUrl = videoUrl;
            this.audioUrl = audioUrl;
        }
    }

    static boolean validHttps(String url) {
        if (url == null) return false;
        try {
            URI uri = URI.create(url);
            return "https".equalsIgnoreCase(uri.getScheme()) && uri.getHost() != null
                && uri.getUserInfo() == null && (uri.getPort() == -1 || uri.getPort() == 443);
        } catch (IllegalArgumentException ex) { return false; }
    }

    private static Option bestVideo(List<Option> options) {
        Option best = null;
        for (Option o : options) {
            if (!validHttps(o.url) || o.quality > MAX_HEIGHT) continue;
            if (best == null || o.quality > best.quality) best = o;
        }
        return best;
    }

    private static Option bestAudio(List<Option> options) {
        Option best = null;
        for (Option o : options) {
            if (!validHttps(o.url)) continue;
            if (best == null || Math.abs(o.quality - 128) < Math.abs(best.quality - 128)) best = o;
        }
        return best;
    }

    public static Media select(List<Option> muxed, List<Option> video, List<Option> audio) {
        Option combined = bestVideo(muxed);
        Option picture = bestVideo(video);
        Option sound = bestAudio(audio);
        // Prefer a single request at equal quality. Separate tracks can restore availability
        // or improve resolution when the combined option is poorer.
        if (picture != null && sound != null && (combined == null || picture.quality > combined.quality)) {
            return new Media(picture.url, sound.url);
        }
        return combined == null ? null : new Media(combined.url, null);
    }
}
