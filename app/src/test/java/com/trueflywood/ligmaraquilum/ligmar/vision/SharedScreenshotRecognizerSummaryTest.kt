package com.trueflywood.ligmaraquilum.ligmar.vision

import com.trueflywood.ligmaraquilum.ligmar.model.ItemQuality
import com.trueflywood.ligmaraquilum.ligmar.model.ItemRank
import com.trueflywood.ligmaraquilum.ligmar.model.ParsedItem
import org.junit.Assert.assertTrue
import org.junit.Test

class SharedScreenshotRecognizerSummaryTest {
    @Test
    fun summaryMentionsAquilumNotePath() {
        val item = ParsedItem(
            name = "Волшебные брюки",
            quality = ItemQuality.EPIC,
            tier = ItemRank.III,
            aquilumNotePath = "Ligmar Online/Предметы/Штаны/Волшебные брюки.md",
            confidence = 0.7f,
        )
        val summary = SharedScreenshotRecognizer.formatSummary(item, multiFrame = false)
        assertTrue(summary.contains("Aquilum: Ligmar Online/Предметы/Штаны/Волшебные брюки.md"))
        assertTrue(summary.contains("Волшебные брюки"))
    }
}
