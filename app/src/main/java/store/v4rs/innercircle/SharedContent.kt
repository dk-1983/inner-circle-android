package store.v4rs.innercircle

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.OpenableColumns
import java.io.InputStream

internal const val MAX_SHARED_FILES = 10
internal const val MAX_SHARED_SIZE = 2_000_000_000L
internal const val SHARE_BLOCK = 256 * 1024

internal fun validShare(count: Int, text: String) =
    count in 0..MAX_SHARED_FILES && text.length <= 4000 && (count > 0 || text.isNotBlank())

internal fun readBlock(input: InputStream, remaining: Long, length: Int = SHARE_BLOCK): ByteArray {
    require(remaining in 1..MAX_SHARED_SIZE)
    require(length in 1..SHARE_BLOCK)
    val result = ByteArray(minOf(length.toLong(), remaining).toInt())
    var offset = 0
    while (offset < result.size) {
        val n = input.read(result, offset, result.size - offset)
        require(n > 0)
        offset += n
    }
    if (remaining == result.size.toLong()) require(input.read() == -1)
    return result
}

internal data class SharedItem(val uri: Uri, val name: String, val size: Long, val mime: String)
internal data class SharedContent(val items: List<SharedItem>, val text: String) {
    companion object {
        @Suppress("DEPRECATION")
        fun receive(context: Context, source: Intent): SharedContent {
            val text = source.getCharSequenceExtra(Intent.EXTRA_TEXT)?.toString().orEmpty()
            val streams = when (source.action) {
                Intent.ACTION_SEND -> listOfNotNull(source.getParcelableExtra<Uri>(Intent.EXTRA_STREAM))
                Intent.ACTION_SEND_MULTIPLE -> source.getParcelableArrayListExtra<Uri>(Intent.EXTRA_STREAM).orEmpty()
                else -> error("Unsupported action")
            }
            val uris = if (streams.isNotEmpty()) streams else source.clipData?.let { clip ->
                require(clip.itemCount <= MAX_SHARED_FILES)
                (0 until clip.itemCount).mapNotNull { clip.getItemAt(it).uri }
            }.orEmpty()
            require(validShare(uris.size, text))
            val resolver = context.contentResolver
            return SharedContent(uris.distinct().mapIndexed { index, uri ->
                require(uri.scheme == "content" && !uri.authority.isNullOrBlank())
                require(uri.authority?.substringAfterLast('@') != context.packageName + ".camera")
                require(context.checkUriPermission(uri, android.os.Process.myPid(), android.os.Process.myUid(),
                    Intent.FLAG_GRANT_READ_URI_PERMISSION) == android.content.pm.PackageManager.PERMISSION_GRANTED)
                var name = ""
                var size = -1L
                resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE), null, null, null)?.use {
                    if (it.moveToFirst()) {
                        val label = it.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                        val length = it.getColumnIndex(OpenableColumns.SIZE)
                        if (label >= 0) name = it.getString(label).orEmpty()
                        if (length >= 0 && !it.isNull(length)) size = it.getLong(length)
                    }
                }
                if (size < 0) size = resolver.openAssetFileDescriptor(uri, "r")?.use { it.length } ?: -1
                require(size in 1..MAX_SHARED_SIZE)
                val safe = name.filterNot { it.isISOControl() || it in "/\\" || it in '\u202a'..'\u202e' ||
                    it in '\u2066'..'\u2069' }.trim().take(240).ifBlank { "file-${index+1}" }
                val mime = resolver.getType(uri)?.takeIf { it.matches(Regex("[a-zA-Z0-9.+_-]{1,60}/[a-zA-Z0-9.+_-]{1,100}")) }
                SharedItem(uri, safe, size, mime ?: "application/octet-stream")
            }, text)
        }
    }
}
