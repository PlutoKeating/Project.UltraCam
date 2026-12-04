package com.ultracam.app.core.storage

import android.content.ContentResolver
import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import android.provider.MediaStore
import android.util.Size
import androidx.exifinterface.media.ExifInterface
import com.ultracam.app.core.gallery.CaptureSidecar
import com.ultracam.app.core.model.LensRole
import com.ultracam.app.core.model.RAW_CAPTURE_ID_MARKER
import com.ultracam.app.core.model.RecordingMetadata
import java.io.File
import java.io.IOException
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

data class GalleryItem(
    val uri: Uri,
    val displayName: String,
    val addedAtMillis: Long,
    val width: Int,
    val height: Int,
    /** 可再编辑的 captureId；没有关联（例如 HDR 原片）时为 null。 */
    val captureId: String? = null,
)

internal data class GalleryItemsQuerySpec(
    val selection: String,
    val selectionArgs: List<String>,
    val sortOrder: String,
)

internal fun galleryItemsQuerySpec(relativePath: String): GalleryItemsQuerySpec {
    val directory = relativePath.trimEnd('/') + "/"
    return GalleryItemsQuerySpec(
        selection = "${MediaStore.Images.Media.RELATIVE_PATH} = ? AND " +
            "${MediaStore.Images.Media.IS_PENDING} = 0",
        selectionArgs = listOf(directory),
        sortOrder = "${MediaStore.Images.Media.DATE_ADDED} DESC, " +
            "${MediaStore.Images.Media._ID} DESC",
    )
}

/** 一条已发布的 UltraCam 照片：captureId 与它的 MediaStore 行。 */
data class PublishedPhoto(val captureId: String, val uri: Uri)

/** EXIF captureId 写入失败；消息是可直接展示的本地操作提示，不泄漏第三方库原文。 */
class ExifLinkException(message: String, cause: Throwable? = null) : IllegalStateException(message, cause)

/**
 * 成片入库。写入 `Pictures/UltraCam/`，用 IS_PENDING 保证半成品不会被相册扫到。
 *
 * 只读自己写入的媒体，所以不需要 READ_MEDIA_IMAGES 权限。
 *
 * 单条图片行的底层操作通过 [PhotoRowStore] 注入，仪器测试可以分别制造
 * insert / write / EXIF / publish 失败，验证 pending 行与私有暂存都会被回滚。
 */
class MediaStoreGallery internal constructor(
    private val context: Context,
    private val photoRows: PhotoRowStore,
    private val photoLock: Mutex = Mutex(),
) : PhotoPublisher {

    constructor(context: Context) :
        this(context, ContentResolverPhotoRowStore(context.contentResolver), Mutex())

    /**
     * 与照片发布/启动恢复共用同一把锁。
     *
     * HDR 原片、RAW、HEIF 的 pending 行也必须在这把锁内创建，否则启动恢复
     * 可能把刚插入、还在写入的 pending 行当成崩溃残留删除。
     */
    constructor(context: Context, photoLock: Mutex) :
        this(context, ContentResolverPhotoRowStore(context.contentResolver), photoLock)

    private val resolver get() = context.contentResolver

    suspend fun savePhoto(
        jpeg: ByteArray,
        captureId: String,
        sidecar: CaptureSidecar,
        requireCaptureId: Boolean = true,
    ): Uri = withContext(Dispatchers.IO) {
        val name = "UltraCam_${timestamp()}.jpg"
        val values = ContentValues().apply {
            put(MediaStore.Images.Media.DISPLAY_NAME, name)
            put(MediaStore.Images.Media.MIME_TYPE, "image/jpeg")
            put(MediaStore.Images.Media.RELATIVE_PATH, RELATIVE_PATH)
            put(MediaStore.Images.Media.DATE_TAKEN, sidecar.capturedAtMillis)
            // DESCRIPTION 是恢复与相册删除的索引列；EXIF 才是可再编辑的权威关联。
            put(MediaStore.Images.ImageColumns.DESCRIPTION, "$CAPTURE_ID_PREFIX$captureId")
            put(MediaStore.Images.Media.IS_PENDING, 1)
        }
        val uri = photoRows.insert(values)
            ?: throw IllegalStateException("无法在相册中创建条目")
        try {
            photoRows.write(uri, jpeg)
            if (requireCaptureId) {
                photoRows.writeCaptureId(uri, captureId)
            } else {
                // 不需要再编辑时 captureId 只是可选的关联信息，写不进去不应丢掉成片。
                try {
                    photoRows.writeCaptureId(uri, captureId)
                } catch (error: ExifLinkException) {
                    // 仅吞掉可恢复的 EXIF 关联失败；取消与致命错误不在这里发生。
                } catch (error: IOException) {
                    // 同上：no-originals 路径的成片优先于可选的 captureId。
                }
            }
            val updated = photoRows.publish(uri)
            check(updated == 1) { "照片发布未生效：update 影响了 $updated 行" }
            uri
        } catch (error: Throwable) {
            runCatching { photoRows.delete(uri) }.onFailure { error.addSuppressed(it) }
            throw error
        }
    }

    override suspend fun publish(
        jpeg: ByteArray,
        captureId: String,
        sidecar: CaptureSidecar,
        requireCaptureId: Boolean,
    ): Uri = savePhoto(jpeg, captureId, sidecar, requireCaptureId = requireCaptureId)

    /**
     * 保留 Ultra HDR 原片（JPEG_R）为独立媒体记录。
     *
     * 增益图藏在 JPEG 的 MPF / XMP 段里，任何 EXIF 重写都可能把它丢掉，
     * 所以这里只写原始字节，不调用 [writeExif]，也不挂 captureId：
     * 可再编辑的 sidecar 只关联 SDR 处理版。
     *
     * 文件名由拍摄时间与角色确定，重复发布同一路时返回原 URI，不新增行；
     * 这样顺序拍摄第二路失败后的重试不会把第一路原片再发一遍。
     */
    suspend fun saveHdrOriginal(
        jpeg: ByteArray,
        capturedAtMillis: Long,
        role: LensRole,
    ): Uri = photoLock.withLock {
        withContext(Dispatchers.IO) {
            val name = hdrDisplayName(capturedAtMillis, role)
            val existing = queryImage(name)
            if (existing != null) {
                if (!existing.second) return@withContext existing.first
                resolver.delete(existing.first, null, null)
            }
            val values = ContentValues().apply {
                put(MediaStore.Images.Media.DISPLAY_NAME, name)
                put(MediaStore.Images.Media.MIME_TYPE, "image/jpeg")
                put(MediaStore.Images.Media.RELATIVE_PATH, RELATIVE_PATH)
                put(MediaStore.Images.Media.DATE_TAKEN, capturedAtMillis)
                put(MediaStore.Images.Media.IS_PENDING, 1)
            }
            val uri = resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)
                ?: throw IllegalStateException("无法在相册中创建 HDR 原片条目")
            try {
                resolver.openOutputStream(uri)?.use { stream -> stream.write(jpeg) }
                    ?: throw IllegalStateException("无法写入 HDR 原片条目")
                val publish = ContentValues().apply { put(MediaStore.Images.Media.IS_PENDING, 0) }
                val updated = resolver.update(uri, publish, null, null)
                check(updated > 0) { "无法发布 HDR 原片条目: $uri" }
                uri
            } catch (error: Throwable) {
                runCatching { resolver.delete(uri, null, null) }.onFailure { error.addSuppressed(it) }
                throw error
            }
        }
    }

    /** 按显示名查图片行（含 pending），用于 HDR 原片的幂等发布。 */
    private fun queryImage(name: String): Pair<Uri, Boolean>? {
        val projection = arrayOf(
            MediaStore.Images.Media._ID,
            MediaStore.Images.Media.IS_PENDING,
        )
        val selection = "${MediaStore.Images.Media.DISPLAY_NAME} = ? AND " +
            "${MediaStore.Images.Media.RELATIVE_PATH} LIKE ?"
        val queryArgs = android.os.Bundle().apply {
            putInt(MediaStore.QUERY_ARG_MATCH_PENDING, MediaStore.MATCH_INCLUDE)
            putString(android.content.ContentResolver.QUERY_ARG_SQL_SELECTION, selection)
            putStringArray(
                android.content.ContentResolver.QUERY_ARG_SQL_SELECTION_ARGS,
                arrayOf(name, "$RELATIVE_PATH/%"),
            )
        }
        resolver.query(
            MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
            projection,
            queryArgs,
            null,
        )?.use { cursor ->
            if (cursor.moveToFirst()) {
                val id = cursor.getLong(cursor.getColumnIndexOrThrow(MediaStore.Images.Media._ID))
                val pending = cursor.getInt(
                    cursor.getColumnIndexOrThrow(MediaStore.Images.Media.IS_PENDING),
                ) != 0
                return Uri.withAppendedPath(
                    MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
                    id.toString(),
                ) to pending
            }
        }
        return null
    }

    suspend fun items(
        limit: Int = 400,
        knownCaptureIds: Map<String, String> = emptyMap(),
    ): List<GalleryItem> = withContext(Dispatchers.IO) {
        val projection = arrayOf(
            MediaStore.Images.Media._ID,
            MediaStore.Images.Media.DISPLAY_NAME,
            MediaStore.Images.Media.DATE_ADDED,
            MediaStore.Images.Media.WIDTH,
            MediaStore.Images.Media.HEIGHT,
            MediaStore.Images.ImageColumns.DESCRIPTION,
        )
        val query = galleryItemsQuerySpec(RELATIVE_PATH)
        val result = ArrayList<GalleryItem>()
        resolver.query(
            MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
            projection,
            query.selection,
            query.selectionArgs.toTypedArray(),
            query.sortOrder,
        )?.use { cursor ->
            val idColumn = cursor.getColumnIndexOrThrow(MediaStore.Images.Media._ID)
            val nameColumn = cursor.getColumnIndexOrThrow(MediaStore.Images.Media.DISPLAY_NAME)
            val dateColumn = cursor.getColumnIndexOrThrow(MediaStore.Images.Media.DATE_ADDED)
            val widthColumn = cursor.getColumnIndexOrThrow(MediaStore.Images.Media.WIDTH)
            val heightColumn = cursor.getColumnIndexOrThrow(MediaStore.Images.Media.HEIGHT)
            val descriptionColumn =
                cursor.getColumnIndexOrThrow(MediaStore.Images.ImageColumns.DESCRIPTION)
            while (cursor.moveToNext() && result.size < limit) {
                val id = cursor.getLong(idColumn)
                val uri = Uri.withAppendedPath(
                    MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
                    id.toString(),
                )
                result.add(
                    GalleryItem(
                        uri = uri,
                        displayName = cursor.getString(nameColumn) ?: "UltraCam",
                        addedAtMillis = (cursor.getLong(dateColumn) ?: 0L) * 1000L,
                        width = cursor.getInt(widthColumn),
                        height = cursor.getInt(heightColumn),
                        captureId = knownCaptureIds[uri.toString()]
                            ?: cursor.getString(descriptionColumn)
                                ?.removePrefix(CAPTURE_ID_PREFIX)
                                ?.takeIf { it.isNotEmpty() },
                    ),
                )
            }
        }
        result
    }

    /**
     * 已发布的 UltraCam 照片（`Pictures/UltraCam`，非 pending）。
     *
     * captureId 优先使用调用方从引用账本给出的映射；升级前没有账本记录的行
     * 才回退到 EXIF，避免启动恢复对所有照片逐个打开文件。
     */
    suspend fun publishedPhotos(
        knownCaptureIds: Map<String, String> = emptyMap(),
    ): List<PublishedPhoto> = withContext(Dispatchers.IO) {
        val projection = arrayOf(
            MediaStore.Images.Media._ID,
            MediaStore.Images.ImageColumns.DESCRIPTION,
        )
        val selection = "${MediaStore.Images.Media.RELATIVE_PATH} LIKE ? AND " +
            "${MediaStore.Images.Media.IS_PENDING} = 0"
        val args = arrayOf("$RELATIVE_PATH%")
        val result = ArrayList<PublishedPhoto>()
        resolver.query(
            MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
            projection,
            selection,
            args,
            null,
        )?.use { cursor ->
            val idColumn = cursor.getColumnIndexOrThrow(MediaStore.Images.Media._ID)
            val descriptionColumn =
                cursor.getColumnIndexOrThrow(MediaStore.Images.ImageColumns.DESCRIPTION)
            while (cursor.moveToNext()) {
                val uri = Uri.withAppendedPath(
                    MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
                    cursor.getLong(idColumn).toString(),
                )
                val captureId = knownCaptureIds[uri.toString()]
                    ?: cursor.getString(descriptionColumn)
                        ?.removePrefix(CAPTURE_ID_PREFIX)
                        ?.takeIf { it.isNotEmpty() }
                    ?: readExifCaptureId(uri)
                if (captureId != null) result += PublishedPhoto(captureId, uri)
            }
        }
        result
    }

    /**
     * 崩溃后残留的 UltraCam pending 行：只覆盖 `Pictures/UltraCam` 与
     * `DCIM/UltraCam`，绝不触碰其他目录或其他应用写入的媒体。
     */
    suspend fun pendingUltraCamImages(): List<Uri> = withContext(Dispatchers.IO) {
        val projection = arrayOf(MediaStore.Images.Media._ID)
        val queryArgs = android.os.Bundle().apply {
            putInt(MediaStore.QUERY_ARG_MATCH_PENDING, MediaStore.MATCH_INCLUDE)
            putString(
                ContentResolver.QUERY_ARG_SQL_SELECTION,
                "(${MediaStore.Images.Media.RELATIVE_PATH} LIKE ? OR " +
                    "${MediaStore.Images.Media.RELATIVE_PATH} LIKE ?) AND " +
                    "${MediaStore.Images.Media.IS_PENDING} = 1",
            )
            putStringArray(
                ContentResolver.QUERY_ARG_SQL_SELECTION_ARGS,
                // 必须带斜杠：`Pictures/UltraCamSibling` 不是本应用的目录。
                arrayOf("$RELATIVE_PATH/%", "$RAW_RELATIVE_PATH/%"),
            )
        }
        val result = ArrayList<Uri>()
        resolver.query(
            MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
            projection,
            queryArgs,
            null,
        )?.use { cursor ->
            val idColumn = cursor.getColumnIndexOrThrow(MediaStore.Images.Media._ID)
            while (cursor.moveToNext()) {
                result += Uri.withAppendedPath(
                    MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
                    cursor.getLong(idColumn).toString(),
                )
            }
        }
        result
    }

    /** RAW 原片（DNG）单独入库，放 DCIM 下，方便用户接电脑直接取用。 */
    suspend fun saveRaw(
        dng: ByteArray,
        captureId: String,
        role: LensRole,
        timestampNanos: Long,
    ): Uri = photoLock.withLock {
        withContext(Dispatchers.IO) {
            val values = ContentValues().apply {
                put(MediaStore.MediaColumns.DISPLAY_NAME, rawDisplayName(role, timestampNanos))
                put(MediaStore.MediaColumns.MIME_TYPE, MIME_DNG)
                put(MediaStore.MediaColumns.RELATIVE_PATH, RAW_RELATIVE_PATH)
                put(MediaStore.Images.ImageColumns.DESCRIPTION, "$CAPTURE_ID_PREFIX$captureId")
                put(MediaStore.MediaColumns.IS_PENDING, 1)
            }
            // DNG 是图片：用 Images 集合写 DCIM。API 36 的 Files 集合只允许
            // Download/Documents，直接插入 DCIM 会被 MediaProvider 拒绝。
            val collection = MediaStore.Images.Media.EXTERNAL_CONTENT_URI
            val uri = resolver.insert(collection, values)
                ?: throw IllegalStateException("无法创建 RAW 条目")
            try {
                resolver.openOutputStream(uri)?.use { stream -> stream.write(dng) }
                    ?: throw IllegalStateException("无法写入 RAW 条目")
                // ExifInterface 只允许写 JPEG/PNG/WebP，不能给 DNG 调 saveAttributes。
                // captureId 已由 DngCreator 写进 ImageDescription；DESCRIPTION 列作为可查询索引。
                val publish = ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) }
                val updated = resolver.update(uri, publish, null, null)
                check(updated > 0) { "无法发布 RAW 条目: $uri" }
                uri
            } catch (error: Throwable) {
                runCatching { resolver.delete(uri, null, null) }.onFailure { error.addSuppressed(it) }
                throw error
            }
        }
    }

    /**
     * 录像成片入库。文件名只由 captureId 决定，重试时先查同路径条目：
     * 已发布直接复用 URI，残留 pending 删除后重试，避免「已入库、账本未更新」产生重复行。
     */
    suspend fun saveVideo(file: File, metadata: RecordingMetadata): Uri = withContext(Dispatchers.IO) {
        val name = "UltraCam_${metadata.captureId}.mp4"
        val existing = queryVideo(name)
        if (existing != null) {
            if (!existing.second) return@withContext existing.first
            resolver.delete(existing.first, null, null)
        }
        val values = ContentValues().apply {
            put(MediaStore.Video.Media.DISPLAY_NAME, name)
            put(MediaStore.Video.Media.MIME_TYPE, MIME_MP4)
            put(MediaStore.Video.Media.RELATIVE_PATH, VIDEO_RELATIVE_PATH)
            put(MediaStore.Video.Media.DATE_TAKEN, metadata.capturedAtMillis)
            put(MediaStore.Video.Media.WIDTH, metadata.width)
            put(MediaStore.Video.Media.HEIGHT, metadata.height)
            put(MediaStore.Video.Media.IS_PENDING, 1)
        }
        val uri = resolver.insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, values)
            ?: throw IllegalStateException("无法在相册中创建录像条目")
        try {
            resolver.openOutputStream(uri)?.use { output ->
                file.inputStream().use { input -> input.copyTo(output) }
            } ?: throw IllegalStateException("无法写入录像条目")
            val publish = ContentValues().apply { put(MediaStore.Video.Media.IS_PENDING, 0) }
            val updated = resolver.update(uri, publish, null, null)
            check(updated > 0) { "无法发布录像条目: $uri" }
            uri
        } catch (error: Throwable) {
            runCatching { resolver.delete(uri, null, null) }.onFailure { error.addSuppressed(it) }
            throw error
        }
    }

    private fun queryVideo(name: String): Pair<Uri, Boolean>? {
        val projection = arrayOf(
            MediaStore.Video.Media._ID,
            MediaStore.Video.Media.IS_PENDING,
        )
        val selection = "${MediaStore.Video.Media.DISPLAY_NAME} = ? AND " +
            "${MediaStore.Video.Media.RELATIVE_PATH} LIKE ?"
        val queryArgs = android.os.Bundle().apply {
            putInt(MediaStore.QUERY_ARG_MATCH_PENDING, MediaStore.MATCH_INCLUDE)
            putString(android.content.ContentResolver.QUERY_ARG_SQL_SELECTION, selection)
            putStringArray(
                android.content.ContentResolver.QUERY_ARG_SQL_SELECTION_ARGS,
                arrayOf(name, "$VIDEO_RELATIVE_PATH/%"),
            )
        }
        resolver.query(
            MediaStore.Video.Media.EXTERNAL_CONTENT_URI,
            projection,
            queryArgs,
            null,
        )?.use { cursor ->
            if (cursor.moveToFirst()) {
                val id = cursor.getLong(cursor.getColumnIndexOrThrow(MediaStore.Video.Media._ID))
                val pending = cursor.getInt(cursor.getColumnIndexOrThrow(MediaStore.Video.Media.IS_PENDING)) != 0
                return Uri.withAppendedPath(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, id.toString()) to pending
            }
        }
        return null
    }

    suspend fun delete(uri: Uri): Int = withContext(Dispatchers.IO) {
        // 走同一个行端口，仪器测试才能观察到删除；真实实现仍是 resolver.delete。
        photoRows.delete(uri)
    }

    suspend fun loadBitmap(uri: Uri, maxSize: Int = 1600): Bitmap? = withContext(Dispatchers.IO) {
        val options = android.graphics.BitmapFactory.Options().apply { inJustDecodeBounds = true }
        resolver.openInputStream(uri)?.use { stream ->
            android.graphics.BitmapFactory.decodeStream(stream, null, options)
        }
        val sample = sampleSizeFor(options.outWidth, options.outHeight, maxSize)
        val decodeOptions = android.graphics.BitmapFactory.Options().apply { inSampleSize = sample }
        resolver.openInputStream(uri)?.use { stream ->
            android.graphics.BitmapFactory.decodeStream(stream, null, decodeOptions)
        }
    }

    suspend fun loadThumbnail(uri: Uri, size: Int = 360): Bitmap? = withContext(Dispatchers.IO) {
        try {
            resolver.loadThumbnail(uri, Size(size, size), null)
        } catch (error: Throwable) {
            loadBitmap(uri, size)
        }
    }

    suspend fun captureIdOf(uri: Uri): String? = withContext(Dispatchers.IO) {
        readExifCaptureId(uri) ?: readDescriptionCaptureId(uri)
    }

    /** JPEG 读 UserComment；DNG 读 DngCreator 写入的 ImageDescription。 */
    private fun readExifCaptureId(uri: Uri): String? = try {
        resolver.openFileDescriptor(uri, "r")?.use { descriptor ->
            val exif = ExifInterface(descriptor.fileDescriptor)
            val userComment = exif.getAttribute(ExifInterface.TAG_USER_COMMENT)
                ?.removePrefix(CAPTURE_ID_PREFIX)
                ?.takeIf { it.isNotEmpty() }
            val dngDescription = exif.getAttribute(ExifInterface.TAG_IMAGE_DESCRIPTION)
                ?.substringAfter(RAW_CAPTURE_ID_MARKER, "")
                ?.takeIf { it.isNotEmpty() }
            userComment ?: dngDescription
        }
    } catch (error: Throwable) {
        null
    }

    /** MediaStore 索引列兜底；DNG 无法事后写 EXIF 时仍能关联 captureId。 */
    private fun readDescriptionCaptureId(uri: Uri): String? = try {
        resolver.query(uri, arrayOf(MediaStore.Images.ImageColumns.DESCRIPTION), null, null, null)
            ?.use { cursor ->
                if (cursor.moveToFirst()) {
                    cursor.getString(0)
                        ?.removePrefix(CAPTURE_ID_PREFIX)
                        ?.takeIf { it.isNotEmpty() }
                } else {
                    null
                }
            }
    } catch (error: Throwable) {
        null
    }

    private fun sampleSizeFor(width: Int, height: Int, maxSize: Int): Int {
        if (width <= 0 || height <= 0 || maxSize <= 0) return 1
        var sample = 1
        var longSide = maxOf(width, height)
        while (longSide / 2 >= maxSize) {
            sample *= 2
            longSide /= 2
        }
        return sample
    }

    private fun timestamp(): String =
        SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())

    companion object {
        const val RELATIVE_PATH = "Pictures/UltraCam"
        const val RAW_RELATIVE_PATH = "DCIM/UltraCam"
        const val VIDEO_RELATIVE_PATH = "DCIM/UltraCam"
        const val MIME_DNG = "image/x-adobe-dng"
        private const val MIME_MP4 = "video/mp4"
        internal const val CAPTURE_ID_PREFIX = "ultracam:"

        /** HDR 原片文件名后缀，用来和可再编辑的 SDR 处理版区分。 */
        const val HDR_SUFFIX = "_HDR"

        /** RAW 文件名必须能直接分辨角色与该帧的传感器时间戳。 */
        fun rawDisplayName(role: LensRole, timestampNanos: Long): String =
            "UltraCam_${role.name}_${timestampNanos}.dng"

        /** HDR 原片的确定性文件名：同一路、同一拍摄时间重复发布不会新增行。 */
        fun hdrDisplayName(capturedAtMillis: Long, role: LensRole): String {
            val stamp = SimpleDateFormat("yyyyMMdd_HHmmss_SSS", Locale.US)
                .format(Date(capturedAtMillis))
            return "UltraCam_${stamp}_${role.name}$HDR_SUFFIX.jpg"
        }
    }
}

/** MediaStore 单条图片行的操作端口；只用于成片发布，便于仪器测试注入各阶段失败。 */
internal interface PhotoRowStore {
    fun insert(values: ContentValues): Uri?
    fun write(uri: Uri, jpeg: ByteArray)
    fun writeCaptureId(uri: Uri, captureId: String)
    fun publish(uri: Uri): Int
    fun delete(uri: Uri): Int
}

private class ContentResolverPhotoRowStore(
    private val resolver: ContentResolver,
) : PhotoRowStore {

    override fun insert(values: ContentValues): Uri? =
        resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)

    override fun write(uri: Uri, jpeg: ByteArray) {
        resolver.openOutputStream(uri)?.use { stream -> stream.write(jpeg) }
            ?: throw IllegalStateException("无法写入相册条目")
    }

    override fun writeCaptureId(uri: Uri, captureId: String) {
        val descriptor = resolver.openFileDescriptor(uri, "rw")
            ?: throw ExifLinkException("无法打开刚发布的照片写入拍照编号，本次保存已取消")
        try {
            descriptor.use {
                val exif = ExifInterface(it.fileDescriptor)
                exif.setAttribute(ExifInterface.TAG_SOFTWARE, "UltraCam")
                exif.setAttribute(
                    ExifInterface.TAG_USER_COMMENT,
                    "${MediaStoreGallery.CAPTURE_ID_PREFIX}$captureId",
                )
                exif.setAttribute(
                    ExifInterface.TAG_ORIENTATION,
                    ExifInterface.ORIENTATION_NORMAL.toString(),
                )
                exif.saveAttributes()
            }
        } catch (error: IOException) {
            // 不把 ExifInterface 的原文抛给界面：照片已经发布但不能再编辑时必须显式回滚。
            throw ExifLinkException("无法把拍照编号写入照片 EXIF，本次保存已取消", error)
        }
    }

    override fun publish(uri: Uri): Int = resolver.update(
        uri,
        ContentValues().apply { put(MediaStore.Images.Media.IS_PENDING, 0) },
        null,
        null,
    )

    override fun delete(uri: Uri): Int = resolver.delete(uri, null, null)
}
