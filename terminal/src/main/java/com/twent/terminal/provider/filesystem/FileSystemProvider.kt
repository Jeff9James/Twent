package com.twent.terminal.provider.filesystem

import java.io.File

/**
 */
data class PRootBindMount(
    val sourcePath: String,
    val targetPath: String = sourcePath
)

/**
 *
 */
object PRootMountMapping {

    /**
     */
    val STATIC_BIND_MOUNTS: List<PRootBindMount> = listOf(
        PRootBindMount("/dev"),
        PRootBindMount("/proc"),
        PRootBindMount("/sys"),
        PRootBindMount("/dev/pts"),
        PRootBindMount("/proc/self/fd", "/dev/fd"),
        PRootBindMount("/proc/self/fd/0", "/dev/stdin"),
        PRootBindMount("/proc/self/fd/1", "/dev/stdout"),
        PRootBindMount("/proc/self/fd/2", "/dev/stderr"),
        PRootBindMount("/storage/emulated/0", "/sdcard"),
        PRootBindMount("/storage/emulated/0", "/storage/emulated/0"),
        PRootBindMount("/data/user/0", "/data/user/0"),
        PRootBindMount("/data/data", "/data/data"),
        PRootBindMount("/data/local/tmp", "/data/local/tmp")
    )

    fun buildRuntimeBindMounts(homeDir: String): List<PRootBindMount> {
        return STATIC_BIND_MOUNTS + PRootBindMount(homeDir, homeDir)
    }

    fun buildRuntimeProotBindArgs(homeDir: String): List<String> {
        return buildRuntimeBindMounts(homeDir).map { mount ->
            if (mount.sourcePath == mount.targetPath) {
                "-b ${mount.sourcePath}"
            } else {
                "-b ${mount.sourcePath}:${mount.targetPath}"
            }
        }
    }

    /**
     */
    fun mapLinuxPathToHostPath(
        linuxPath: String,
        ubuntuRoot: File,
        homeDir: String
    ): String {
        val normalizedPath = normalizeLinuxPath(linuxPath)

        resolveSoftMountedSourcePath(normalizedPath, homeDir)?.let { mapped ->
            return mapped
        }

        if (normalizedPath == "/") {
            return ubuntuRoot.absolutePath
        }

        return File(ubuntuRoot, normalizedPath.trimStart('/')).absolutePath
    }

    fun resolveSoftMountedSourcePath(linuxPath: String, homeDir: String): String? {
        val normalizedPath = normalizeLinuxPath(linuxPath)

        val sortedByTargetLengthDesc = buildRuntimeBindMounts(homeDir)
            .sortedByDescending { normalizeLinuxPath(it.targetPath).length }

        for (mount in sortedByTargetLengthDesc) {
            val normalizedTarget = normalizeLinuxPath(mount.targetPath)

            val isExactMatch = normalizedPath == normalizedTarget
            val isChildPath = normalizedPath.startsWith("$normalizedTarget/")
            if (!isExactMatch && !isChildPath) {
                continue
            }

            val relativeSuffix = normalizedPath
                .removePrefix(normalizedTarget)
                .trimStart('/')

            val normalizedSource = normalizeLinuxPath(mount.sourcePath)
            return if (relativeSuffix.isEmpty()) {
                normalizedSource
            } else {
                "$normalizedSource/$relativeSuffix"
            }
        }

        return null
    }

    private fun normalizeLinuxPath(path: String): String {
        val trimmed = path.trim()
        if (trimmed.isEmpty()) {
            return "/"
        }

        val slashNormalized = trimmed.replace('\\', '/')
        val withLeadingSlash = if (slashNormalized.startsWith('/')) {
            slashNormalized
        } else {
            "/$slashNormalized"
        }

        return if (withLeadingSlash.length > 1) {
            withLeadingSlash.trimEnd('/')
        } else {
            withLeadingSlash
        }
    }
}

/**
 */
interface FileSystemProvider {

    /**
     * fileinformationdataclass
     */
    data class FileInfo(
        val name: String,
        val isDirectory: Boolean,
        val size: Long,
        val permissions: String,
        val lastModified: String
    )

    /**
     */
    data class OperationResult(
        val success: Boolean,
        val message: String = "",
        val data: Any? = null
    )


    /**
     * @param path file path
     * @return filecontent，failedbacknull
     */
    suspend fun readFile(path: String): String?

    /**
     * @param path file path
     * @return filecontent，failedbacknull
     */
    suspend fun readFileWithLimit(path: String, maxBytes: Int): String?

    /**
     * @param path file path
     * @return filecontent，failedbacknull
     */
    suspend fun readFileLines(path: String, startLine: Int, endLine: Int): String?

    /**
     * @param path file path
     */
    suspend fun readFileSample(path: String, sampleSize: Int = 512): ByteArray?

    suspend fun readFileBytes(path: String): ByteArray?


    /**
     * @param path file path
     * @param content filecontent
     */
    suspend fun writeFile(path: String, content: String, append: Boolean = false): OperationResult

    /**
     * @param path file path
     */
    suspend fun writeFileBytes(path: String, bytes: ByteArray): OperationResult


    /**
     * @param path directorypath
     * @return fileinformationlist，failedbacknull
     */
    suspend fun listDirectory(path: String): List<FileInfo>?

    /**
     * @param path path
     */
    suspend fun exists(path: String): Boolean

    /**
     * @param path path
     */
    suspend fun isDirectory(path: String): Boolean

    /**
     * @param path path
     */
    suspend fun isFile(path: String): Boolean

    /**
     * getfilelargesmall
     * @param path file path
     */
    suspend fun getFileSize(path: String): Long

    /**
     * @param path file path
     */
    suspend fun getLineCount(path: String): Int

    /**
     * createdirectory
     * @param path directorypath
     */
    suspend fun createDirectory(path: String, createParents: Boolean = false): OperationResult

    /**
     * deletefileordirectory
     * @param path path
     */
    suspend fun delete(path: String, recursive: Boolean = false): OperationResult

    /**
     */
    suspend fun move(sourcePath: String, destPath: String): OperationResult

    /**
     * copyfileordirectory
     */
    suspend fun copy(sourcePath: String, destPath: String, recursive: Boolean = true): OperationResult


    /**
     */
    suspend fun findFiles(
        basePath: String,
        pattern: String,
        maxDepth: Int = -1,
        caseInsensitive: Boolean = false
    ): List<String>


    /**
     * getfiledetailedinformation
     * @param path file path
     * @return fileinformation，failedbacknull
     */
    suspend fun getFileInfo(path: String): FileInfo?

    /**
     * getfilepermissionstring
     * @param path file path
     */
    suspend fun getPermissions(path: String): String
}
