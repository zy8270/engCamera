package com.engcamera.data

import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Test

class TemplateOrderTest {
    private val imported = WatermarkTemplate(
        "user", "经典工程蓝", builtIn = false, snapshot = WatermarkState(logoFile = "customer.png"),
    )
    private val all = TemplatePresets.all + imported
    private val ids = all.map { it.id }

    @Test fun upgradeWithoutSavedIdsKeepsExistingOrder() {
        assertEquals(all, templatesInSavedOrder(all, emptyList()))
        assertEquals(ids.indexOf("today_clock2") + 1, ids.indexOf("today_clock3"))
    }

    @Test fun upgradeInsertsClock3AfterMovedClock2AndPreservesOtherTemplates() {
        val old = ids.reversed() - "today_clock3"
        val expected = old.toMutableList().apply { add(indexOf("today_clock2") + 1, "today_clock3") }
        val restored = templatesInSavedOrder(all, old + "today_clock2")
        assertEquals(expected, restored.map { it.id })
        assertEquals(restored, templatesInSavedOrder(all, expected))
    }

    @Test fun waterClockPrecedesPatrolOnUpgradeButLaterMovesWin() {
        assertEquals(ids.indexOf("patrol") - 1, ids.indexOf("water_clock"))
        val old = listOf("user", "patrol") + (ids - "user" - "patrol" - "water_clock")
        val expected = old.toMutableList().apply { add(1, "water_clock") }
        val moved = old + "water_clock"
        for (legacy in listOf(old, moved)) {
            assertEquals(expected, templatesInSavedOrder(all, legacyTemplateOrder(legacy)).map { it.id })
        }
        assertEquals(moved, templatesInSavedOrder(all, moved).map { it.id })
    }

    @Test fun explicitClock3PositionWinsOnLaterLaunches() {
        val saved = listOf("today_clock3") + (ids - "today_clock3")
        assertEquals(saved, templatesInSavedOrder(all, saved).map { it.id })
    }

    @Test fun mixImportedAndBuiltInWithoutChangingAnyTemplate() {
        val order = ids.moveGridItem(ids.lastIndex, 0).moveGridItem(ids.lastIndex, 2)
        val moved = all.reorderedTemplates(order)
        assertSame(imported, moved.first())
        all.forEach { template -> assertSame(template, moved.single { it.id == template.id }) }
        val saved = Json.encodeToString(moved.map { it.id })
        assertEquals(moved, templatesInSavedOrder(all, Json.decodeFromString<List<String>>(saved)))
        assertEquals(ids, all.map { it.id })
    }

    @Test fun obsoleteIdsArePrunedAndNewItemsAppendOnce() {
        val added = imported.copy(id = "added")
        val restored = templatesInSavedOrder(
            TemplatePresets.all + added, listOf("patrol", "user", "deleted", "patrol", "classic"),
        )
        assertEquals(listOf("water_clock", "patrol", "classic"), restored.take(3).map { it.id })
        assertSame(added, restored.last())
        assertEquals(TemplatePresets.all.size + 1, restored.size)
        assertEquals(restored.size, restored.distinctBy { it.id }.size)
    }

    @Test fun removedTemplatesFallBackWithoutDiscardingProjectContent() {
        val available = ids.toSet()
        val project = WatermarkState(templateId = "user", logoFile = "customer.png", anchorX = .35f)
        assertSame(project, project.withAvailableTemplate(available))
        for (removed in listOf("film", "magazine", "u_old_html")) {
            assertEquals(false, removed in available)
            val legacy = project.copy(templateId = removed)
            assertEquals(project.copy(templateId = "classic"), legacy.withAvailableTemplate(available))
        }
    }

    @Test fun invalidAndOutdatedDropsMakeNoChanges() {
        for (bad in listOf(ids, ids.dropLast(1), ids + "extra", ids.drop(1) + "user", ids.drop(1) + "unknown")) {
            assertSame(all, all.reorderedTemplates(bad))
        }
    }
}
