package moe.ouom.neriplayer.core.classical.catalog

/** Require an official full-length, HTTPS audio-bearing media result for the exact page.
 * Two seconds accommodates rounded metadata, not a thirty-second preview of a concerto. */
internal fun classicalFullStream(code: Int, preview: Boolean, actualMs: Long?, expectedSeconds: Int,
                                hasSecureAudio: Boolean): Boolean =
    code == 0 && !preview && expectedSeconds > 0 && actualMs != null && actualMs > 0 &&
        actualMs >= expectedSeconds * 1000L - 2000 && hasSecureAudio
