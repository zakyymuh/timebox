package dev.zakyymuh.timebox.core.cut

/**
 * What every CUT export is: one fixed, Instagram-ready shape, so there is no settings screen.
 */
object ExportSpec {
    const val WIDTH = 1080
    const val HEIGHT = 1920
    const val VIDEO_BITRATE = 15_000_000

    /** A clip filmed at 60 fps reports anything from about 50 to 60. */
    private const val HIGH_FPS = 50f

    /** 60 only when every clip was filmed at 60; one 30 fps clip would stutter in a 60 export. */
    fun frameRate(clips: List<Clip>): Int =
        if (clips.isNotEmpty() && clips.all { it.frameRate >= HIGH_FPS }) 60 else 30
}
