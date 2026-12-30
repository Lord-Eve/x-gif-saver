package io.github.lordeve.xgifsaver

import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.provider.MediaStore
import java.io.IOException
import java.io.OutputStream
import java.util.concurrent.ConcurrentHashMap

/** 往系统相册里存文件，都放在 Pictures/X动图。 */
object Gallery {
    const val GIF = "image/gif"
    const val MP4 = "video/mp4"
    private const val FOLDER = "Pictures/X动图/"

    /** 刚存好一个文件时在界面线程上调用，首页靠它刷新。 */
    var onSaved: (() -> Unit)? = null

    private val replaced = ConcurrentHashMap<Uri, Uri>()

    /** 同一条动图重新存过以后，旧地址就失效了；这里换成最新的那个。 */
    fun current(uri: Uri): Uri {
        var now = uri
        while (true) now = replaced[now] ?: return now
    }

    /** 同名的旧文件会被替换，重复保存同一条帖子不会攒出一堆副本。 */
    fun save(context: Context, name: String, mime: String, write: (OutputStream) -> Unit): Uri {
        val resolver = context.contentResolver
        val collection = if (mime == MP4) {
            MediaStore.Video.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
        } else {
            MediaStore.Images.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
        }
        val old = find(context, collection, name)
        val uri = resolver.insert(collection, ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, if (old.isEmpty()) name else "tmp_${System.nanoTime()}_$name")
            put(MediaStore.MediaColumns.MIME_TYPE, mime)
            put(MediaStore.MediaColumns.RELATIVE_PATH, FOLDER)
            put(MediaStore.MediaColumns.IS_PENDING, 1)
        }) ?: throw IOException("相册不可用")
        try {
            (resolver.openOutputStream(uri) ?: throw IOException("相册不可写")).use(write)
            // 新文件写好了才删旧的，中途失败不会两头落空。
            old.forEach {
                replaced[it] = uri
                resolver.delete(it, null, null)
            }
            resolver.update(uri, ContentValues().apply {
                put(MediaStore.MediaColumns.DISPLAY_NAME, name)
                put(MediaStore.MediaColumns.IS_PENDING, 0)
            }, null, null)
            Work.ui.post { onSaved?.invoke() }
            return uri
        } catch (e: Exception) {
            resolver.delete(uri, null, null)
            throw e
        }
    }

    /** 最近存的 GIF，新的在前。 */
    fun recentGifs(context: Context, count: Int): List<Uri> {
        val collection = MediaStore.Images.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
        val found = ArrayList<Uri>()
        context.contentResolver.query(
            collection, arrayOf(MediaStore.MediaColumns._ID),
            "${MediaStore.MediaColumns.RELATIVE_PATH}=? AND ${MediaStore.MediaColumns.MIME_TYPE}=?", arrayOf(FOLDER, GIF),
            "${MediaStore.MediaColumns._ID} DESC",
        )?.use {
            while (found.size < count && it.moveToNext()) found += ContentUris.withAppendedId(collection, it.getLong(0))
        }
        return found
    }

    /**
     * 没有申请读取权限，所以只查得到本应用自己存的文件。
     * 卸载重装后旧文件不再算自己的，又占着原名，系统会给新文件加上“ (1)”，这种也要认出来。
     */
    private fun find(context: Context, collection: Uri, name: String): List<Uri> {
        val stem = name.substringBeforeLast('.')
        val same = Regex("${Regex.escape(stem)}( \\(\\d+\\))?\\.${name.substringAfterLast('.')}")
        val found = ArrayList<Uri>()
        context.contentResolver.query(
            collection, arrayOf(MediaStore.MediaColumns._ID, MediaStore.MediaColumns.DISPLAY_NAME),
            "${MediaStore.MediaColumns.DISPLAY_NAME} LIKE ? AND ${MediaStore.MediaColumns.RELATIVE_PATH}=?",
            arrayOf("$stem%", FOLDER), null,
        )?.use {
            while (it.moveToNext()) {
                if (same.matches(it.getString(1))) found += ContentUris.withAppendedId(collection, it.getLong(0))
            }
        }
        return found
    }
}
