package com.daymark.app.presentation.screens.addtask

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AddTaskWizardStageLabelsTest {

    @Test
    fun `all four wizard stages have non-blank distinct labels matching functionality`() {
        val stages = AddTaskStage.entries
        assertEquals(4, stages.size)

        val shortTitles = stages.map { it.shortTitle }
        val headings = stages.map { it.heading }
        assertEquals(4, shortTitles.distinct().size)
        assertEquals(4, headings.distinct().size)

        stages.forEachIndexed { idx, stage ->
            assertEquals(idx, stage.index)
            assertTrue("Stage $stage shortTitle must not be blank", stage.shortTitle.isNotBlank())
            assertTrue("Stage $stage heading must not be blank", stage.heading.isNotBlank())
            // Ensure compact chip label fits narrow screens cleanly without prefix bloat
            assertTrue("Stage $stage shortTitle should be concise", stage.shortTitle.length <= 12)
        }

        assertEquals("Details", AddTaskStage.DETAILS.shortTitle)
        assertEquals("Priority", AddTaskStage.PRIORITY.shortTitle)
        assertEquals("Schedule", AddTaskStage.SCHEDULE.shortTitle)
        assertEquals("Reminder", AddTaskStage.REMINDER.shortTitle)
    }
}
