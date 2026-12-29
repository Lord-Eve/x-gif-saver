package io.github.lordeve.xgifsaver

import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.Uri

object Sharing {
    private const val QQ = "com.tencent.mobileqq"

    /** QQ 里负责“发送给好友”的入口。 */
    private const val QQ_SEND = "com.tencent.mobileqq.activity.JumpActivity"

    /** 返回 false 表示手机上没有装 QQ。 */
    fun toQq(context: Context, uri: Uri, mime: String): Boolean {
        val intent = send(uri, mime)
        return try {
            context.startActivity(Intent(intent).setComponent(ComponentName(QQ, QQ_SEND)))
            true
        } catch (_: ActivityNotFoundException) {
            launchPackage(context, intent)
        } catch (_: SecurityException) {
            launchPackage(context, intent)
        }
    }

    fun toOthers(context: Context, uri: Uri, mime: String) =
        context.startActivity(Intent.createChooser(send(uri, mime), null))

    private fun launchPackage(context: Context, intent: Intent): Boolean = try {
        context.startActivity(intent.setPackage(QQ))
        true
    } catch (_: ActivityNotFoundException) {
        false
    }

    private fun send(uri: Uri, mime: String) = Intent(Intent.ACTION_SEND).apply {
        type = mime
        putExtra(Intent.EXTRA_STREAM, uri)
        clipData = ClipData.newRawUri(null, uri)
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }
}
