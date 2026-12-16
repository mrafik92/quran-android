package io.github.mrafik92.quran

import android.app.Application
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.IOException

internal class QuranLoader(application: Application) : AndroidViewModel(application) {
    var quran by mutableStateOf<Quran?>(null)
        private set
    var loadError by mutableStateOf(false)
        private set

    init {
        viewModelScope.launch {
            try {
                quran = withContext(Dispatchers.IO) { Quran.load(application.assets) }
            } catch (_: IOException) {
                loadError = true
            } catch (_: IllegalStateException) {
                loadError = true
            }
        }
    }
}
