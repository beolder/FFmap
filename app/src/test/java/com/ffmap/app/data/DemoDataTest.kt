package com.ffmap.app.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class DemoDataTest {
    private fun scenario(): DemoScenario {
        val file = listOf(
            File("src/main/assets/demo_shanghai.json"),
            File("app/src/main/assets/demo_shanghai.json"),
        ).firstOrNull { it.exists() }
        assertNotNull("demo asset should exist", file)
        return DemoData.parse(file!!.readText(Charsets.UTF_8))
    }

    @Test
    fun demoScenarioHasThreeAlternativesWithTrafficSegments() {
        val scenario = scenario()
        assertEquals(3, scenario.routes.size)
        assertEquals(
            listOf("demo_express", "demo_detour", "demo_surface"),
            scenario.routes.map { it.id },
        )
        for (route in scenario.routes) {
            assertTrue(route.path.size > 100)
            assertTrue(route.steps.isNotEmpty())
            assertTrue(route.trafficSegments.isNotEmpty())
            assertFalse(route.hasRealTimeTraffic)
            assertEquals(com.ffmap.app.model.RouteProvider.DEMO, route.provider)
        }
    }

    @Test
    fun demoRoutePresentationKeepsTitlesAndExplainsTradeoffs() {
        val byId = scenario().routes.associateBy { it.id }
        assertEquals("南北高架直达", byId.getValue("demo_express").title)
        assertEquals("提前下高架 · 走地面", byId.getValue("demo_detour").title)
        assertEquals("西藏路地面备选", byId.getValue("demo_surface").title)
        assertEquals(23 * 60, byId.getValue("demo_detour").durationSec)
        assertEquals(28 * 60, byId.getValue("demo_express").durationSec)
        assertTrue(byId.getValue("demo_detour").tags.contains("最快"))
        assertTrue(byId.getValue("demo_surface").tags.contains("全程地面"))
        assertTrue(byId.getValue("demo_express").tags.contains("以高架为主"))
        assertTrue(byId.getValue("demo_detour").tags.any { it.startsWith("少走高架") })
    }

    @Test
    fun demoOriginAndDestinationAreStable() {
        val scenario = scenario()
        assertEquals("共和新路 · 中山北路", scenario.origin.name)
        assertEquals("世博源 · 周家渡路", scenario.destination.name)
        assertTrue(scenario.origin.point.lat in 31.25..31.27)
        assertTrue(scenario.destination.point.lng in 121.48..121.49)
        assertTrue(scenario.dataNote.contains("并非实时路况"))
    }
}
