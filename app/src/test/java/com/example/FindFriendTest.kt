package com.example

import com.example.data.BackendFriendStateSnapshot
import com.example.data.FindFriendRepository
import com.example.data.FriendRequestItem
import com.example.data.FriendSuggestionItem
import com.example.data.remote.BackendFriendRequestDto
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
            FriendRequestItem("r1", "u1", "Amina Bello", "", 12, 1000L, backendRequestId = "b1"),
            FriendRequestItem("r2", "u2", "Musa Ibrahim", "", 3, 900L, firestoreRequestId = "f2")
        )
        val suggestions = listOf(
            FriendSuggestionItem("u3", "Zainab Sani", "zainab_s", "", "Kano", "🇳🇬", 5, false, 0L, true, isBackendBacked = true),
            FriendSuggestionItem("u4", "Chidi Okafor", "chidi_o", "", "Lagos", "🇳🇬", 0, true, 1L, true, isBackendBacked = true)
        )

        val query = "amina"
        val filteredReqs = requests.filter { it.senderName.contains(query, ignoreCase = true) }
        val filteredSugs = suggestions.filter {
            it.displayName.contains(query, ignoreCase = true) ||
                it.username.contains(query, ignoreCase = true)
        }

        assertEquals(1, filteredReqs.size)
        assertEquals("Amina Bello", filteredReqs.single().senderName)
        assertEquals("b1", filteredReqs.single().backendRequestId)
        assertTrue(filteredSugs.isEmpty())
    }

    @Test
    fun backendFriendStateSnapshot_tracksConfirmedOutgoingAndMutualCounts() {
        val snapshot = BackendFriendStateSnapshot(
            confirmedFriendIds = setOf("u_friend_1"),
            incomingRequests = listOf(
                BackendFriendRequestDto(
                    id = "req_1",
                    senderId = "u_req_1",
                    receiverId = "u_me",
                    senderName = "Fatima",
                    mutualFriendsCount = 3
                )
            ),
            outgoingRequestUserIds = setOf("u_out_1"),
            mutualCountsByUser = mapOf("u_req_1" to 3, "u_sug_1" to 2),
            isLoaded = true
        )
        assertTrue(snapshot.isLoaded)
        assertTrue("u_friend_1" in snapshot.confirmedFriendIds)
        assertTrue("u_out_1" in snapshot.outgoingRequestUserIds)
        assertEquals(3, snapshot.incomingRequests.single().mutualFriendsCount)
        assertEquals(2, snapshot.mutualCountsByUser["u_sug_1"])
    }
}
