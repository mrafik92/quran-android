package io.github.mrafik92.quran

enum class DownloadWarning { MobileData, LowSpace }

/** A download this large asks first on mobile data. Text editions stay below it; "all text" and reciters don't. */
const val LargeDownloadBytes = 20L shl 20

/** Room kept free on the device beyond the download itself. */
const val SpareBytes = 100L shl 20

/** What to tell the reader before downloading [remaining] bytes, or nothing. An unknown size counts as large. */
fun downloadWarnings(remaining: Long?, freeBytes: Long, metered: Boolean): List<DownloadWarning> = buildList {
    if (metered && (remaining == null || remaining >= LargeDownloadBytes)) add(DownloadWarning.MobileData)
    if (freeBytes < (remaining ?: 0L) + SpareBytes) add(DownloadWarning.LowSpace)
}
