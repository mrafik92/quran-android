package io.github.mrafik92.quran

import kotlinx.cinterop.BetaInteropApi
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.ObjCObjectVar
import kotlinx.cinterop.alloc
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.ptr
import kotlinx.cinterop.value
import okio.FileSystem
import okio.Path
import okio.Path.Companion.toPath
import okio.Source
import platform.Foundation.NSApplicationSupportDirectory
import platform.Foundation.NSBundle
import platform.Foundation.NSError
import platform.Foundation.NSFileManager
import platform.Foundation.NSNumber
import platform.Foundation.NSURL
import platform.Foundation.NSURLIsExcludedFromBackupKey
import platform.Foundation.NSUserDomainMask

/**
 * The files the Xcode build copies into the app bundle's `assets` directory, at the paths they have in the APK's
 * assets. A missing file, such as the local Madani files in a build without them, opens as null.
 */
class IosAssets(
    private val root: Path = checkNotNull(NSBundle.mainBundle.resourcePath).toPath() / "assets",
    private val files: FileSystem = SystemFiles
) : AppAssets {
    override fun open(path: String): Source? = try {
        files.source(root / path)
    } catch (_: Exception) {
        // On Kotlin/Native a missing file can surface as a kotlinx-io exception rather than okio's, so catch both.
        null
    }

    fun exists(path: String) = files.exists(root / path)

    fun readBytes(path: String): ByteArray? = try {
        files.read(root / path) { readByteArray() }
    } catch (_: Exception) {
        null
    }
}

/** A font the Xcode build copies from `iosApp/fonts` into the bundle's `fonts` directory, or null without it. */
fun bundledFont(name: String): ByteArray? = IosAssets(
    checkNotNull(NSBundle.mainBundle.resourcePath).toPath() / "fonts"
).readBytes(name)

/**
 * Where offline data lives on iOS: `Application Support/offline`, the counterpart of Android's `no_backup/offline`.
 * The directory is created on first use and excluded from iCloud and device backups, since everything in it can be
 * downloaded again.
 */
@OptIn(ExperimentalForeignApi::class, BetaInteropApi::class)
fun offlineDirectory(): Path {
    val manager = NSFileManager.defaultManager
    val support = checkNotNull(
        manager.URLForDirectory(NSApplicationSupportDirectory, NSUserDomainMask, null, create = true, error = null)
    ) { "No Application Support directory" }
    val offline = checkNotNull(support.URLByAppendingPathComponent("offline", isDirectory = true))
    memScoped {
        val error = alloc<ObjCObjectVar<NSError?>>()
        check(manager.createDirectoryAtURL(offline, withIntermediateDirectories = true, attributes = null, error = error.ptr)) {
            "Can't create ${offline.path}: ${error.value?.localizedDescription}"
        }
        excludeFromBackup(offline)
    }
    return checkNotNull(offline.path).toPath()
}

@OptIn(ExperimentalForeignApi::class)
private fun excludeFromBackup(url: NSURL) {
    url.setResourceValue(NSNumber(bool = true), forKey = NSURLIsExcludedFromBackupKey, error = null)
}
