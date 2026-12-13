package com.trueflywood.ligmaraquilum

/**
 * Dedupes gallery/share URI batches across Activity/Fragment recreation.
 *
 * PickMultipleVisualMedia and ACTION_SEND extras are often re-delivered after
 * a config change. Restore must not append another copy of the same URIs.
 */
class InboxImportGate {
    private var pickerLaunchCount = 0
    private var handledPickerLaunch = 0
    private var handledShareFingerprint: String? = null

    fun onPickerLaunch() {
        pickerLaunchCount += 1
    }

    /**
     * URIs to import from a gallery picker result.
     * Empty when this launch was already consumed (rotation re-delivery).
     */
    fun takePickerUris(uris: List<String>): List<String> {
        if (uris.isEmpty()) return emptyList()
        if (pickerLaunchCount > 0 && handledPickerLaunch == pickerLaunchCount) {
            return emptyList()
        }
        if (pickerLaunchCount > 0) {
            handledPickerLaunch = pickerLaunchCount
        }
        return uris
    }

    /**
     * URIs to import from a share intent.
     * Empty when the same URI fingerprint was already consumed (rotation).
     */
    fun takeShareUris(uris: List<String>): List<String> {
        if (uris.isEmpty()) return emptyList()
        val fingerprint = uris.joinToString("\n")
        if (fingerprint == handledShareFingerprint) {
            return emptyList()
        }
        handledShareFingerprint = fingerprint
        return uris
    }

    /** After the user clears the inbox, the same share URIs may be imported again. */
    fun onSelectionCleared() {
        handledShareFingerprint = null
    }
}
