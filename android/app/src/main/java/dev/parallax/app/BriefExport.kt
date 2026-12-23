package dev.parallax.app

import android.content.ClipData
import android.content.ContentResolver
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.core.content.FileProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException

internal enum class BriefFormat(val mime: String, val extension: String) {
    PDF("application/pdf", "pdf"), MARKDOWN("text/markdown", "md");

    val filename get() = "Parallax.$extension"
}

// Finish rendering before opening the reader's destination. Only completed shares go under the
// provider root. A fresh URI per share prevents an earlier grant from exposing a later brief.
internal suspend fun ResearchBrief.export(context: Context, format: BriefFormat, destination: Uri?): Intent? =
    withContext(Dispatchers.IO) {
        require(destination == null || destination.scheme == ContentResolver.SCHEME_CONTENT)
        val temp = File.createTempFile("render-", ".${format.extension}", context.cacheDir)
        try {
            when (format) {
                BriefFormat.PDF -> writePdf(context, temp)
                BriefFormat.MARKDOWN -> temp.writeText(markdown())
            }
            ensureActive()
            if (destination != null) {
                val output = context.contentResolver.openOutputStream(destination, "wt") ?: throw IOException()
                output.use { out -> temp.inputStream().use { it.copyTo(out) } }
                return@withContext null
            }
            val folder = File(context.cacheDir, "briefs")
            folder.mkdirs()
            val cutoff = System.currentTimeMillis() - 86_400_000L
            folder.listFiles()?.filter { it.lastModified() < cutoff }?.forEach { it.delete() }
            val shared = File.createTempFile("Parallax-", ".${format.extension}", folder)
            if (!temp.renameTo(shared)) {
                shared.delete()
                throw IOException()
            }
            val uri = FileProvider.getUriForFile(context, "${context.packageName}.briefs", shared, format.filename)
            Intent(Intent.ACTION_SEND).apply {
                type = format.mime
                putExtra(Intent.EXTRA_STREAM, uri)
                clipData = ClipData.newRawUri(format.filename, uri)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
        } finally {
            temp.delete()
        }
    }
