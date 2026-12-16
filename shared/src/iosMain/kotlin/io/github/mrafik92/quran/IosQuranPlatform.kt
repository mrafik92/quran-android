package io.github.mrafik92.quran

import androidx.compose.runtime.Composable
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import okio.Path
import okio.Path.Companion.toPath
import platform.AVFAudio.AVAudioSession
import platform.AVFAudio.AVAudioSessionRecordPermissionGranted
import platform.Foundation.NSApplicationSupportDirectory
import platform.Foundation.NSFileManager
import platform.Foundation.NSFileSystemFreeSize
import platform.Foundation.NSFormattingUnitStyleShort
import platform.Foundation.NSLocale
import platform.Foundation.NSLog
import platform.Foundation.NSMeasurement
import platform.Foundation.NSMeasurementFormatter
import platform.Foundation.NSMeasurementFormatterUnitOptionsProvidedUnit
import platform.Foundation.NSNumber
import platform.Foundation.NSNumberFormatter
import platform.Foundation.NSNumberFormatterPercentStyle
import platform.Foundation.NSURL
import platform.Foundation.NSURLVolumeAvailableCapacityForImportantUsageKey
import platform.Foundation.NSUnitInformationStorage
import platform.Foundation.NSUserDefaults
import platform.Foundation.NSUserDomainMask
import platform.Network.nw_path_get_status
import platform.Network.nw_path_is_expensive
import platform.Network.nw_path_monitor_create
import platform.Network.nw_path_monitor_set_queue
import platform.Network.nw_path_monitor_set_update_handler
import platform.Network.nw_path_monitor_start
import platform.Network.nw_path_status_satisfied
import platform.UIKit.UIAccessibilityAnnouncementNotification
import platform.UIKit.UIAccessibilityIsVoiceOverRunning
import platform.UIKit.UIAccessibilityPostNotification
import platform.UIKit.UIApplication
import platform.darwin.dispatch_async
import platform.darwin.dispatch_get_main_queue
import kotlin.concurrent.Volatile

/**
 * The shared screens' platform on iOS. Recitation playback, downloads and recognition from memory come in later
 * tickets; until then they report that they are unavailable through the same messages Android shows when its
 * player or a download fails.
 */
class IosQuranPlatform(
    /** Hides or shows the status bar and the home indicator, which only the hosting view controller can do. */
    private val onSystemBarsHidden: (Boolean) -> Unit
) : QuranPlatform {
    override val assets = IosAssets()
    override val pageFonts = BytePageFonts(assets)
    override val player = UnavailablePlayer()
    override val downloads = UnavailableDownloads(OfflineStore(offlineDirectory()))
    override val recognition = UnavailableRecognition
    override val microphone = IosMicrophoneAccess
    override val filesDirectory: Path = applicationSupport() / "files"

    /** The message [showMessage] shows, which the host draws over the app until it clears it. */
    val message = MutableStateFlow<String?>(null)

    @Volatile private var online = true
    @Volatile private var expensive = false

    init {
        SystemFiles.createDirectories(filesDirectory)
        // The monitor reports the current path at once and again whenever it changes, on the main queue.
        val monitor = nw_path_monitor_create()
        nw_path_monitor_set_update_handler(monitor) { path ->
            online = nw_path_get_status(path) == nw_path_status_satisfied
            expensive = nw_path_is_expensive(path)
        }
        nw_path_monitor_set_queue(monitor, dispatch_get_main_queue())
        nw_path_monitor_start(monitor)
    }

    override fun online() = online
    override fun onMeteredNetwork() = expensive

    @OptIn(ExperimentalForeignApi::class)
    override fun freeBytes(): Long {
        val url = NSURL.fileURLWithPath(downloads.store.root.toString())
        val important = url.resourceValuesForKeys(listOf(NSURLVolumeAvailableCapacityForImportantUsageKey), null)
            ?.get(NSURLVolumeAvailableCapacityForImportantUsageKey) as? NSNumber
        if (important != null) return important.longLongValue
        val attributes = NSFileManager.defaultManager.attributesOfFileSystemForPath(url.path ?: "/", null)
        return (attributes?.get(NSFileSystemFreeSize) as? NSNumber)?.longLongValue ?: Long.MAX_VALUE
    }

    override fun formatBytes(bytes: Long): String = formatFileSize(bytes)

    override fun formatPercent(fraction: Float): String =
        percentFormatter.stringFromNumber(NSNumber(double = fraction.coerceIn(0f, 1f).toDouble())) ?: ""

    override fun isScreenReaderOn() = UIAccessibilityIsVoiceOverRunning()

    override fun announce(message: String) = UIAccessibilityPostNotification(UIAccessibilityAnnouncementNotification, message.ns())

    override fun showMessage(message: String) {
        this.message.value = message
    }

    override fun keepScreenOn(on: Boolean) {
        UIApplication.sharedApplication.idleTimerDisabled = on
    }

    override fun hideSystemBars(hidden: Boolean) = onSystemBarsHidden(hidden)

    override fun logRecitation(message: () -> String) {
        // Turn on with `xcrun simctl spawn booted defaults write io.github.mrafik92.quran RecitationLog -bool YES`.
        if (NSUserDefaults.standardUserDefaults.boolForKey("RecitationLog")) NSLog("Recitation: %@", message().ns())
    }

    private companion object {
        val percentFormatter = NSNumberFormatter().apply {
            numberStyle = NSNumberFormatterPercentStyle
            locale = NSLocale("ar")
        }
    }
}

/** A Kotlin string as the NSString UIKit's C functions take. */
@Suppress("CAST_NEVER_SUCCEEDS")
private fun String.ns() = this as platform.Foundation.NSString

/** The app's Application Support directory, which iOS keeps until the app is removed. */
@OptIn(ExperimentalForeignApi::class)
private fun applicationSupport(): Path = checkNotNull(
    NSFileManager.defaultManager.URLForDirectory(NSApplicationSupportDirectory, NSUserDomainMask, null, true, null)?.path
).toPath()

/**
 * [bytes] the way Android's `Formatter.formatShortFileSize` writes them in Arabic: in units of 1000, the unit the
 * size first fits in under 900, one decimal place under 10 and none from 10. Bytes and kilobytes take Android's own
 * Arabic names for them; larger units take the short Arabic names from CLDR, as Android's ICU does.
 */
internal fun formatFileSize(bytes: Long): String {
    val units = listOf(
        NSUnitInformationStorage.bytes, NSUnitInformationStorage.kilobytes, NSUnitInformationStorage.megabytes,
        NSUnitInformationStorage.gigabytes, NSUnitInformationStorage.terabytes, NSUnitInformationStorage.petabytes
    )
    var value = bytes.toDouble()
    var unit = 0
    while (value > 900 && unit < units.lastIndex) {
        value /= 1000
        unit++
    }
    val digits = when {
        unit == 0 || value >= 100 -> 0
        value < 1 -> 2
        value < 10 -> 1
        else -> 0
    }
    // Android's framework resources override ICU's names for these two units.
    when (unit) {
        0 -> return "${number(value, digits)} بايت"
        1 -> return "${number(value, digits)} كيلوبايت"
    }
    val formatter = NSMeasurementFormatter().apply {
        locale = NSLocale("ar")
        unitStyle = NSFormattingUnitStyleShort
        unitOptions = NSMeasurementFormatterUnitOptionsProvidedUnit
        numberFormatter.locale = NSLocale("ar")
        numberFormatter.minimumFractionDigits = digits.toULong()
        numberFormatter.maximumFractionDigits = digits.toULong()
    }
    return formatter.stringFromMeasurement(NSMeasurement(doubleValue = value, unit = units[unit]))
}

private fun number(value: Double, digits: Int): String = NSNumberFormatter().run {
    locale = NSLocale("ar")
    minimumFractionDigits = digits.toULong()
    maximumFractionDigits = digits.toULong()
    stringFromNumber(NSNumber(double = value)) ?: value.toString()
}

/** Playback is #164. Until then playing reports that the player is unavailable, as Android does without one. */
class UnavailablePlayer : RecitationPlayer {
    private val mutable = MutableStateFlow(PlayerState())
    override val state: StateFlow<PlayerState> = mutable.asStateFlow()

    override fun play(reciter: Reciter, surah: Surah, range: IntRange, repeat: Boolean) =
        mutable.update { it.copy(error = PlayerError.PlayerUnavailable) }

    override fun pause() {}
    override fun resume() {}
    override fun previousAyah() {}
    override fun nextAyah() {}
    override fun stop() = mutable.update { PlayerState(speed = it.speed) }
    override fun switchReciter(reciter: Reciter) {}
    override fun setSpeed(speed: Float) = mutable.update { it.copy(speed = speed) }
    override fun retry() {}
}

/**
 * Background downloads are #165. Until then a download fails at once, as one does on Android when the source
 * can't be reached, while the notes the study view opens are still saved to [store].
 */
class UnavailableDownloads(override val store: OfflineStore) : Downloads {
    private val mutable = MutableStateFlow(DownloadsState())
    override val state: StateFlow<DownloadsState> = mutable.asStateFlow()
    override val playedAudioLimit = 250_000_000L

    override fun download(items: List<DownloadItem>) =
        mutable.update { state -> state.copy(failures = state.failures + items.associateWith { false }) }

    override fun cancel(item: DownloadItem) = mutable.update { it.copy(failures = it.failures - item, changes = it.changes + 1) }
    override fun cancelAll() = mutable.update { it.copy(failures = emptyMap(), changes = it.changes + 1) }
    override fun pause() {}
    override fun resume() {}
    override fun filesChanged() = mutable.update { it.copy(changes = it.changes + 1) }
    override fun cacheBytes() = store.textCacheBytes()

    override fun clearCache() {
        store.clearTextCache()
    }
}

/** Recognition from memory is #166. Without it the practice screens leave out the microphone. */
object UnavailableRecognition : RecitationRecognition {
    override val available = false
    override suspend fun prepare() = false

    override fun listen(
        scope: CoroutineScope,
        guide: () -> RecitationGuide,
        onPreview: (List<HeardWord>) -> Unit,
        onPiece: (words: List<HeardWord>, paused: Boolean, audioSeconds: Float, seconds: Float) -> Unit,
        onSilence: () -> Unit,
        onError: () -> Unit
    ): RecitationRecognition.Listening {
        onError()
        return RecitationRecognition.Listening {}
    }

    override fun release() {}
}

/** The microphone permission, which iOS asks for with the explanation in the app's Info.plist. */
object IosMicrophoneAccess : MicrophoneAccess {
    override fun granted() = AVAudioSession.sharedInstance().recordPermission == AVAudioSessionRecordPermissionGranted

    @Composable
    override fun rememberRequest(onResult: (granted: Boolean) -> Unit): () -> Unit = {
        AVAudioSession.sharedInstance().requestRecordPermission { granted ->
            dispatch_async(dispatch_get_main_queue()) { onResult(granted) }
        }
    }
}
