package com.trueflywood.ligmaraquilum

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AquilumReadinessTest {
    private fun ok(json: String) = AquilumApi.Response(ok = true, json = json, result = JSONObject(json))
    private fun fail(error: String) = AquilumApi.Response(ok = false, json = "", error = error)

    @Test
    fun listingIsClassified() {
        assertEquals(
            AquilumReadiness.READY,
            AquilumReadinessProbe.classifyListing(ok("""{"total":12,"notes":["Ligmar Online/Обзор.md"]}""")),
        )
        assertEquals(
            AquilumReadiness.EMPTY_LIGMAR,
            AquilumReadinessProbe.classifyListing(ok("""{"total":0,"notes":[]}""")),
        )
        assertEquals(
            AquilumReadiness.EMPTY_LIGMAR,
            AquilumReadinessProbe.classifyListing(fail("Папка не найдена: Ligmar Online")),
        )
        assertEquals(
            AquilumReadiness.ACCESS_DISABLED,
            AquilumReadinessProbe.classifyListing(
                fail("Доступ для приложений выключен: включите его в настройках Aquilum, раздел MCP"),
            ),
        )
        assertEquals(
            AquilumReadiness.UNAVAILABLE,
            AquilumReadinessProbe.classifyListing(fail("База знаний не открыта — выберите её в приложении")),
        )
    }

    @Test
    fun onlyUnbuiltIndexCounts() {
        assertTrue(AquilumReadinessProbe.isIndexBuilding(ok("""{"state":"indexing","updating":true}""")))
        assertFalse(AquilumReadinessProbe.isIndexBuilding(ok("""{"state":"ready","updating":true}""")))
        assertFalse(AquilumReadinessProbe.isIndexBuilding(ok("""{"state":"idle","updating":false}""")))
        assertFalse(AquilumReadinessProbe.isIndexBuilding(fail("Неизвестный инструмент: get_index_status")))
    }

    @Test
    fun runningSyncIsDetected() {
        assertTrue(AquilumReadinessProbe.isSyncRunning(ok("""{"state":"running"}""")))
        assertFalse(AquilumReadinessProbe.isSyncRunning(ok("""{"state":"off"}""")))
        assertFalse(AquilumReadinessProbe.isSyncRunning(fail("error")))
    }
}
