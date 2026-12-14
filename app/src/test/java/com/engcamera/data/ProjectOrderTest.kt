package com.engcamera.data

import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Test

class ProjectOrderTest {
    private val ids = listOf("a", "b", "c", "d", "e")
    private val groups = ProjectGroups(
        current = "c",
        projects = ids.map { ProjectGroupEntry(it, "同名工程", WatermarkState(templateId = "style-$it")) },
    )

    @Test fun movingAcrossGridRowsShiftsInterveningCardsInBothDirections() {
        val moved = ids.moveGridItem(1, 4)
        assertEquals(listOf("a", "c", "d", "e", "b"), moved)
        assertEquals(ids, moved.moveGridItem(4, 1))
        assertEquals(listOf("a", "b", "c", "d", "e"), ids)
    }

    @Test fun movingBetweenEndsWorksWithAnOddLastRow() {
        assertEquals(listOf("b", "c", "d", "e", "a"), ids.moveGridItem(0, ids.lastIndex))
        assertEquals(listOf("e", "a", "b", "c", "d"), ids.moveGridItem(ids.lastIndex, 0))
    }

    @Test fun cancellingOrMissingTheGridLeavesTheOriginalListUntouched() {
        for ((from, to) in listOf(1 to 1, -1 to 0, 1 to -1, 5 to 0, 1 to 5)) {
            assertSame(ids, ids.moveGridItem(from, to))
        }
        assertSame(groups, groups.reorderedProjects(ids.moveGridItem(0, 3).moveGridItem(3, 0)))
    }

    @Test fun staleIncompleteOrDuplicateOrdersFailAsAWhole() {
        for (bad in listOf(
            ids.drop(1),
            ids + "f",
            listOf("a", "b", "b", "d", "e"),
            listOf("e", "d", "c", "b", "x"),
        )) {
            assertSame(groups, groups.reorderedProjects(bad))
        }
        val deleted = groups.copy(projects = groups.projects.dropLast(1))
        assertSame(deleted, deleted.reorderedProjects(ids.reversed()))
        val added = groups.copy(projects = groups.projects + ProjectGroupEntry("f", "新工程", WatermarkState()))
        assertSame(added, added.reorderedProjects(ids.reversed()))
    }

    @Test fun idOrderPreservesActiveProjectAndEditsMadeDuringDrag() {
        val order = ids.moveGridItem(2, 0)
        val edited = groups.projects[2].copy(name = "新名称", state = WatermarkState(templateId = "edited"))
        val latest = groups.copy(projects = groups.projects.map { if (it.id == "c") edited else it })
        val sorted = latest.reorderedProjects(order)
        assertEquals("c", sorted.current)
        assertEquals(order, sorted.projects.map { it.id })
        assertSame(edited, sorted.projects.first())
        for (entry in latest.projects) assertSame(entry, sorted.projects.single { it.id == entry.id })
    }

    @Test fun successiveMovesSurviveTheExistingProjectsJsonFormat() {
        val first = groups.reorderedProjects(ids.moveGridItem(2, 0))
        val second = first.reorderedProjects(first.projects.map { it.id }.moveGridItem(4, 1))
        val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }
        val restored = json.decodeFromString<ProjectGroups>(json.encodeToString(second))
        assertEquals(listOf("c", "e", "a", "b", "d"), restored.projects.map { it.id })
        assertEquals("c", restored.current)
        assertEquals(second, restored)
    }
}
