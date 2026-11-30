package com.ultracam.app.core.storage

import android.content.Context
import android.media.MediaMetadataRetriever
import com.ultracam.app.core.model.VideoPlaybackInfo
import com.ultracam.app.core.model.VideoPlaybackInspector
import java.io.File

/** 用 MediaMetadataRetriever 判定 partial 是否真的可播放，并读取成片的真实宽高。 */
class VideoRecoveryInspector(private val context: Context) : VideoPlaybackInspector {

    override fun inspect(file: File): VideoPlaybackInfo? {
        if (!file.exists() || file.length() == 0L) return null
        val retriever = MediaMetadataRetriever()
        return try {
            retriever.setDataSource(context, android.net.Uri.fromFile(file))
            val width = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)?.toIntOrNull()
            val height = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)?.toIntOrNull()
            val duration = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull()
            if (width == null || width <= 0 || height == null || height <= 0 || duration == null || duration <= 0L) {
                null
            } else if (retriever.getFrameAtTime(0L, MediaMetadataRetriever.OPTION_CLOSEST_SYNC) == null) {
                null
            } else {
                VideoPlaybackInfo(width, height)
            }
        } catch (error: Throwable) {
            null
        } finally {
            retriever.release()
        }
    }
}
