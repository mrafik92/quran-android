package io.github.mrafik92.quran

import androidx.compose.ui.text.font.FontFamily
import io.ktor.client.HttpClient
import io.ktor.client.HttpClientConfig
import io.ktor.client.engine.okhttp.OkHttp
import io.ktor.client.plugins.UserAgent
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import okio.FileSystem
import okio.Path
import java.text.Normalizer

actual fun currentTimeMillis(): Long = System.currentTimeMillis()

actual fun String.toNfc(): String = Normalizer.normalize(this, Normalizer.Form.NFC)

actual val IoDispatcher: CoroutineDispatcher get() = Dispatchers.IO

actual val SystemFiles: FileSystem get() = FileSystem.SYSTEM

internal actual val SystemTemporaryDirectory: Path get() = FileSystem.SYSTEM_TEMPORARY_DIRECTORY

internal actual fun platformHttpClient(configure: HttpClientConfig<*>.() -> Unit): HttpClient = HttpClient(OkHttp) {
    // The user agent HttpURLConnection sent, which the providers have always seen from this app.
    System.getProperty("http.agent")?.let { agent -> install(UserAgent) { this.agent = agent } }
    configure()
}

actual val InterfaceFont: FontFamily = FontFamily.SansSerif
