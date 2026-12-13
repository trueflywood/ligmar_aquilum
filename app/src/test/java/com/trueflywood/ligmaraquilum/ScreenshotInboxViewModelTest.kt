package com.trueflywood.ligmaraquilum

import android.net.Uri
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [26])
class ScreenshotInboxViewModelTest {
    @Test
    fun viewmodel_survives_restore_without_appending_picker_uris() {
        val vm = ScreenshotInboxViewModel()
        val uri = Uri.parse("content://picker/heavy-helm")
        vm.onPickerLaunch()
        assertEquals(listOf(uri), vm.takePickerUris(listOf(uri)))
        // Same ViewModel instance after Activity recreation:
        assertTrue(vm.takePickerUris(listOf(uri)).isEmpty())
    }

    @Test
    fun viewmodel_share_restore_does_not_append() {
        val vm = ScreenshotInboxViewModel()
        val uri = Uri.parse("content://share/heavy-helm")
        assertEquals(listOf(uri), vm.takeShareUris(listOf(uri)))
        assertTrue(vm.takeShareUris(listOf(uri)).isEmpty())
    }
}
