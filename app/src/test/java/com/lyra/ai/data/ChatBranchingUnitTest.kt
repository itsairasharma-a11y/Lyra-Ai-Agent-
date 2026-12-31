package com.lyra.ai.data

import com.lyra.ai.core.data.ChatRepository
import com.lyra.ai.core.data.db.ChatSessionEntity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ChatBranchingUnitTest {

    @Test
    fun buildBranchTitle_stripsDuplicateBranchSuffix() {
        assertEquals("Kotlin Help · Branch", ChatRepository.buildBranchTitle("Kotlin Help"))
        assertEquals("Kotlin Help · Branch", ChatRepository.buildBranchTitle("Kotlin Help · Branch"))
        assertEquals("Kotlin Help · Branch", ChatRepository.buildBranchTitle("Kotlin Help · Branch 2"))
        assertEquals("Chat · Branch", ChatRepository.buildBranchTitle("   "))
    }

    @Test
    fun buildBranchTitle_truncatesLongTitlesCleanly() {
        val longTitle = "This is a very long conversation title about Android development"
        val result = ChatRepository.buildBranchTitle(longTitle)
        assertEquals("This is a very long conversa · Branch", result)
    }

    @Test
    fun chatSessionEntity_storesParentAndBranchMetadata() {
        val root = ChatSessionEntity(id = 1L, title = "Main chat")
        assertNull(root.parentSessionId)
        assertNull(root.branchFromMessageId)

        val branch = ChatSessionEntity(
            id = 2L,
            title = "Main chat · Branch",
            parentSessionId = 1L,
            branchFromMessageId = 42L
        )
        assertEquals(1L, branch.parentSessionId)
        assertEquals(42L, branch.branchFromMessageId)
    }
}
