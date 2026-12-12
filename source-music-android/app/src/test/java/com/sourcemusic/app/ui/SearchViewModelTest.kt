package com.sourcemusic.app.ui

import com.sourcemusic.app.data.SevenDigitalRepository
import com.sourcemusic.app.data.model.SearchPage
import com.sourcemusic.app.data.sandbox.SandboxPreviewRepository
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class SearchViewModelTest {
    private class RecordingRepo(private val delegate: SandboxPreviewRepository = SandboxPreviewRepository()) :
        SevenDigitalRepository by delegate {
        val calls = mutableListOf<Triple<String, Int, Int>>()
        override suspend fun search(query: String, page: Int, pageSize: Int): SearchPage {
            calls += Triple(query, page, pageSize)
            return delegate.search(query, page, pageSize)
        }
    }

    @Test
    fun typingIsDebouncedTo300ms() = runTest {
        val repo = RecordingRepo()
        val vm = SearchViewModel(repo, backgroundScope)
        runCurrent()
        vm.onQueryChange("p")
        advanceTimeBy(100)
        vm.onQueryChange("pe")
        advanceTimeBy(100)
        vm.onQueryChange("peach")
        advanceTimeBy(299)
        runCurrent()
        assertEquals(0, repo.calls.size)
        advanceTimeBy(2)
        runCurrent()
        assertEquals(listOf(Triple("peach", 1, 50)), repo.calls)
    }

    @Test
    fun paginatesFiftyAtATimeUntilExhausted() = runTest {
        val repo = RecordingRepo()
        val vm = SearchViewModel(repo, backgroundScope)
        runCurrent()
        vm.onQueryChange("sandbox") // matches all 120 tracks by artist name + releases + artists
        advanceTimeBy(1_000); runCurrent()
        val total = repo.calls.size.let { SandboxPreviewRepository().search("sandbox", 1, 50).totalItems }
        assertEquals(50, vm.state.value.items.size)
        assertTrue(vm.state.value.hasMore)
        var expected = 50
        while (vm.state.value.hasMore) {
            vm.loadNextPage()
            advanceTimeBy(1_000); runCurrent()
            expected = minOf(expected + 50, total)
            assertEquals(expected, vm.state.value.items.size)
        }
        assertEquals(total, vm.state.value.items.size)
        assertFalse(vm.state.value.hasMore)
        val before = repo.calls.size
        vm.loadNextPage()
        advanceTimeBy(1_000); runCurrent()
        assertEquals(before, repo.calls.size)
        assertTrue(repo.calls.all { it.third == 50 })
        assertEquals((1..repo.calls.size).toList(), repo.calls.map { it.second })
    }

    @Test
    fun clearingQueryClearsResults() = runTest {
        val vm = SearchViewModel(RecordingRepo(), backgroundScope)
        runCurrent()
        vm.onQueryChange("peach")
        advanceTimeBy(1_000); runCurrent()
        assertTrue(vm.state.value.items.isNotEmpty())
        vm.onQueryChange("")
        advanceTimeBy(1_000); runCurrent()
        assertTrue(vm.state.value.items.isEmpty())
    }
}
