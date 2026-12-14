package com.example

import com.example.data.FindFriendRepository
import com.example.data.FriendRequestItem
import com.example.data.FriendSuggestionItem
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class FindFriendTest {

    @Test
    fun formatMutualFriends_formatsZeroSingularAndPluralProperly() {
        assertEquals("0 mutual friends", FindFriendRepository.formatMutualFriends(0))
        assertEquals("1 mutual friend", FindFriendRepository.formatMutualFriends(1))
        assertEquals("12 mutual friends", FindFriendRepository.formatMutualFriends(12))
    }

    @Test
    fun friendItems_filterInstantlyBySearchQuery() {
        val requests = listOf(
            FriendRequestItem("r1", "u1", "Amina Bello", "", 12, 1000L),
            FriendRequestItem("r2", "u2", "Musa Ibrahim", "", 3, 900L)
        )
        val suggestions = listOf(
            FriendSuggestionItem("u3", "Zainab Sani", "zainab_s", "", "Kano", "🇳🇬", 5, false, 0L, true),
            FriendSuggestionItem("u4", "Chidi Okafor", "chidi_o", "", "Lagos", "🇳🇬", 0, true, 1L, true)
        )

        val query = "amina"
        val filteredReqs = requests.filter { it.senderName.contains(query, ignoreCase = true) }
        val filteredSugs = suggestions.filter {
            it.displayName.contains(query, ignoreCase = true) ||
                it.username.contains(query, ignoreCase = true)
        }

        assertEquals(1, filteredReqs.size)
        assertEquals("Amina Bello", filteredReqs.single().senderName)
        assertTrue(filteredSugs.isEmpty())
    }
}
