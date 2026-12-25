package com.hang.mynas.feature.backup.data

import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Environment
import android.provider.MediaStore
import androidx.documentfile.provider.DocumentFile
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.InputStream
import java.io.OutputStream

/** 本地待同步文件：相对路径统一作为两端比对的 key。 */
data class LocalFileEntry(
    val relativePath: String,
    val state: BackupFileState,
    val open: () -> InputStream?,
)

private const val IMAGES_SYNC_ROOT = "Pictures/MyNAS/"
private const val MAX_DEPTH = 2
private const val MAX_PATH_DEPTH = 4

private val IMAGE_EXTENSIONS = setOf(
    "jpg", "jpeg", "png", "gif", "webp", "heic", "heif", "bmp", "tif", "tiff", "avif",
)

private fun isImageFile(name: String): Boolean =
    name.substringAfterLast('.', "").lowercase() in IMAGE_EXTENSIONS

/** 本地来源读写：SAF 目录树（可读写）与手机图片库（MediaStore）。 */
object BackupLocalSources {
    fun listFolder(context: Context, treeUri: String): List<LocalFileEntry> {
        val root = runCatching {
            DocumentFile.fromTreeUri(context, Uri.parse(treeUri))
        }.getOrNull() ?: return emptyList()
        val result = mutableListOf<LocalFileEntry>()
        collect(root, "", 0, context, result)
        return result
    }

    private fun collect(
        dir: DocumentFile,
        prefix: String,
        depth: Int,
        context: Context,
        out: MutableList<LocalFileEntry>,
    ) {
        val children = runCatching { dir.listFiles() }.getOrDefault(emptyArray())
        children.forEach { file ->
            val name = file.name ?: return@forEach
            if (name.startsWith(".")) return@forEach
            val path = if (prefix.isEmpty()) name else "$prefix/$name"
            if (file.isDirectory) {
                if (depth < MAX_DEPTH) collect(file, path, depth + 1, context, out)
            } else if (file.isFile) {
                val uri = file.uri
                out += LocalFileEntry(
                    relativePath = path,
                    state = BackupFileState(file.length(), file.lastModified()),
                    open = { runCatching { context.contentResolver.openInputStream(uri) }.getOrNull() },
                )
            }
        }
    }

    fun writeToFolder(context: Context, treeUri: String, relativePath: String, mimeType: String): OutputStream? {
        val root = runCatching { DocumentFile.fromTreeUri(context, Uri.parse(treeUri)) }.getOrNull()
            ?: return null
        val segments = relativePath.split('/').filter { it.isNotBlank() && it != "." && it != ".." }
        if (segments.isEmpty()) return null
        var dir = root
        for (segment in segments.dropLast(1)) {
            dir = dir.findFile(segment)?.takeIf { it.isDirectory } ?: dir.createDirectory(segment) ?: return null
        }
        val filename = segments.last()
        val target = dir.findFile(filename)?.takeIf { it.isFile }
            ?: dir.createFile(mimeType, filename)
            ?: return null
        return runCatching { context.contentResolver.openOutputStream(target.uri, "wt") }.getOrNull()
    }

    /**
     * 直接文件系统路径：可选 Download、DCIM/Camera 等一级公共目录（系统 SAF 选择器禁止选择这些根目录），
     * 需要「所有文件访问权限」。imagesOnly 为 true 时只枚举图片文件，用于指定相册目录的图片备份。
     */
    fun listPath(rootPath: String, imagesOnly: Boolean = false): List<LocalFileEntry> {
        val root = runCatching { File(rootPath) }.getOrNull()?.takeIf { it.isDirectory } ?: return emptyList()
        val result = mutableListOf<LocalFileEntry>()
        collectPath(root, "", 0, imagesOnly, result)
        return result
    }

    private fun collectPath(
        dir: File,
        prefix: String,
        depth: Int,
        imagesOnly: Boolean,
        out: MutableList<LocalFileEntry>,
    ) {
        val children = runCatching { dir.listFiles() }.getOrNull() ?: return
        children.forEach { file ->
            val name = file.name
            if (name.startsWith(".")) return@forEach
            val path = if (prefix.isEmpty()) name else "$prefix/$name"
            when {
                file.isDirectory -> if (depth < MAX_PATH_DEPTH) collectPath(file, path, depth + 1, imagesOnly, out)
                file.isFile && (!imagesOnly || isImageFile(name)) -> out += LocalFileEntry(
                    relativePath = path,
                    state = BackupFileState(file.length(), file.lastModified()),
                    open = { runCatching { FileInputStream(file) }.getOrNull() },
                )
            }
        }
    }

    /** 写入直接路径目录，自动创建子目录；禁止跳出所选根目录。 */
    fun writeToPath(rootPath: String, relativePath: String): OutputStream? {
        val root = runCatching { File(rootPath) }.getOrNull() ?: return null
        val segments = relativePath.split('/').filter { it.isNotBlank() && it != "." && it != ".." }
        if (segments.isEmpty()) return null
        val target = File(root, segments.joinToString(File.separator))
        val rootCanonical = runCatching { root.canonicalPath }.getOrNull() ?: return null
        val targetCanonical = runCatching { target.canonicalPath }.getOrNull() ?: return null
        if (targetCanonical != rootCanonical && !targetCanonical.startsWith(rootCanonical + File.separator)) return null
        runCatching { target.parentFile?.mkdirs() }
        return runCatching { FileOutputStream(target, false) }.getOrNull()
    }

    /** 手机图片库：把 Pictures/MyNAS 下的同步目录映射回与 NAS 一致的相对路径。 */
    fun listDeviceImages(context: Context): List<LocalFileEntry> {
        val resolver = context.contentResolver
        val projection = arrayOf(
            MediaStore.Images.Media._ID,
            MediaStore.Images.Media.DISPLAY_NAME,
            MediaStore.Images.Media.SIZE,
            MediaStore.Images.Media.DATE_MODIFIED,
            MediaStore.Images.Media.RELATIVE_PATH,
        )
        val result = mutableListOf<LocalFileEntry>()
        runCatching {
            resolver.query(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, projection, null, null, null)?.use { cursor ->
                val idIndex = cursor.getColumnIndexOrThrow(MediaStore.Images.Media._ID)
                val nameIndex = cursor.getColumnIndexOrThrow(MediaStore.Images.Media.DISPLAY_NAME)
                val sizeIndex = cursor.getColumnIndexOrThrow(MediaStore.Images.Media.SIZE)
                val timeIndex = cursor.getColumnIndexOrThrow(MediaStore.Images.Media.DATE_MODIFIED)
                val pathIndex = cursor.getColumnIndexOrThrow(MediaStore.Images.Media.RELATIVE_PATH)
                while (cursor.moveToNext()) {
                    val name = cursor.getString(nameIndex)?.takeIf { it.isNotBlank() } ?: continue
                    val id = cursor.getLong(idIndex)
                    val uri = ContentUris.withAppendedId(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, id)
                    val folder = cursor.getString(pathIndex).orEmpty().trimEnd('/')
                    val full = if (folder.isEmpty()) name else "$folder/$name"
                    val key = full.removePrefix(IMAGES_SYNC_ROOT)
                    result += LocalFileEntry(
                        relativePath = key,
                        state = BackupFileState(
                            cursor.getLong(sizeIndex).coerceAtLeast(0L),
                            cursor.getLong(timeIndex) * 1_000L,
                        ),
                        open = { runCatching { resolver.openInputStream(uri) }.getOrNull() },
                    )
                }
            }
        }
        return result
    }

    /** 把 NAS 文件写入手机图片库，完成后清除 pending 标记使其对其他应用可见。 */
    fun createDeviceImage(
        context: Context,
        relativePath: String,
        mimeType: String,
    ): OutputStream? {
        val resolver = context.contentResolver
        val segments = relativePath.split('/').filter { it.isNotBlank() && it != "." && it != ".." }
        if (segments.isEmpty()) return null
        val name = segments.last()
        val subDir = segments.dropLast(1).joinToString("/")
        val targetDir = (IMAGES_SYNC_ROOT.trimEnd('/') + if (subDir.isEmpty()) "" else "/$subDir")
        val values = ContentValues().apply {
            put(MediaStore.Images.Media.DISPLAY_NAME, name)
            put(MediaStore.Images.Media.MIME_TYPE, mimeType)
            put(MediaStore.Images.Media.RELATIVE_PATH, targetDir)
            put(MediaStore.Images.Media.IS_PENDING, 1)
        }
        val uri = runCatching {
            resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)
        }.getOrNull() ?: return null
        val stream = runCatching { resolver.openOutputStream(uri, "wt") }.getOrNull()
            ?: run {
                resolver.delete(uri, null, null)
                return null
            }
        return object : OutputStream() {
            override fun write(b: Int) = stream.write(b)
            override fun write(b: ByteArray, off: Int, len: Int) = stream.write(b, off, len)
            override fun flush() = stream.flush()
            override fun close() {
                runCatching { stream.close() }
                resolver.update(uri, ContentValues().apply { put(MediaStore.Images.Media.IS_PENDING, 0) }, null, null)
            }
        }
    }

    /** 删除一端的本地文件：直接路径 / SAF 目录树 / 手机图片库；禁止跳出所选根目录。 */
    fun deleteLocal(context: Context, task: BackupTaskConfig, relativePath: String): Boolean {
        val segments = relativePath.split('/').filter { it.isNotBlank() && it != "." && it != ".." }
        if (segments.isEmpty()) return false
        return when {
            task.localPath.isNotBlank() -> {
                val root = runCatching { File(task.localPath) }.getOrNull() ?: return false
                val target = File(root, segments.joinToString(File.separator))
                val rootCanonical = runCatching { root.canonicalPath }.getOrNull() ?: return false
                val targetCanonical = runCatching { target.canonicalPath }.getOrNull() ?: return false
                if (targetCanonical != rootCanonical && !targetCanonical.startsWith(rootCanonical + File.separator)) return false
                runCatching { target.isFile && target.delete() }.getOrDefault(false)
            }
            task.sourceKind == BackupSourceKind.FOLDER -> {
                val root = runCatching {
                    DocumentFile.fromTreeUri(context, Uri.parse(task.localTreeUri))
                }.getOrNull() ?: return false
                var dir = root
                for (segment in segments.dropLast(1)) {
                    dir = dir.findFile(segment)?.takeIf { it.isDirectory } ?: return false
                }
                val target = dir.findFile(segments.last())?.takeIf { it.isFile } ?: return false
                runCatching { target.delete() }.getOrDefault(false)
            }
            else -> deleteDeviceImage(context, segments)
        }
    }

    /** 图片库删除：非本应用创建的媒体可能受系统权限限制，失败时按同步失败记录。 */
    private fun deleteDeviceImage(context: Context, segments: List<String>): Boolean {
        val name = segments.last()
        val subDir = segments.dropLast(1).joinToString("/")
        val targetDir = IMAGES_SYNC_ROOT.trimEnd('/') + if (subDir.isEmpty()) "" else "/$subDir"
        val selection = "${MediaStore.Images.Media.DISPLAY_NAME}=? AND " +
            "(${MediaStore.Images.Media.RELATIVE_PATH}=? OR ${MediaStore.Images.Media.RELATIVE_PATH}=?)"
        return runCatching {
            context.contentResolver.delete(
                MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
                selection,
                arrayOf(name, "$targetDir/", targetDir),
            ) > 0
        }.getOrDefault(false)
    }
}

internal fun mimeTypeFor(name: String): String {
    val ext = name.substringAfterLast('.', "").lowercase()
    return when (ext) {
        "jpg", "jpeg" -> "image/jpeg"
        "png" -> "image/png"
        "gif" -> "image/gif"
        "webp" -> "image/webp"
        "heic", "heif" -> "image/heic"
        "bmp" -> "image/bmp"
        "mp4" -> "video/mp4"
        "pdf" -> "application/pdf"
        "txt" -> "text/plain"
        "json" -> "application/json"
        else -> "application/octet-stream"
    }
}
