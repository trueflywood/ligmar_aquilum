package com.trueflywood.ligmaraquilum

import android.net.Uri
import androidx.lifecycle.ViewModel

/**
 * Survives configuration change. Gallery/share URI lists are persisted here
 * so a recreated Activity/Fragment does not append the same selection again.
 */
class ScreenshotInboxViewModel(
    private val gate: InboxImportGate = InboxImportGate(),
) : ViewModel() {
    fun onPickerLaunch() = gate.onPickerLaunch()

    fun takePickerUris(uris: List<Uri>): List<Uri> =
        gate.takePickerUris(uris.map { it.toString() }).map(Uri::parse)

    fun takeShareUris(uris: List<Uri>): List<Uri> =
        gate.takeShareUris(uris.map { it.toString() }).map(Uri::parse)

    fun onSelectionCleared() = gate.onSelectionCleared()
}
