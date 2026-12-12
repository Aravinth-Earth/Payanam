//  SPDX-FileCopyrightText: 2026 Aravinth-Earth
//  SPDX-License-Identifier: AGPL-3.0-or-later
package io.payanam.presentation.notes

import io.payanam.domain.model.DimensionTaxonomyCatalog
import io.payanam.domain.model.Note
import io.payanam.domain.model.NoteInput
import io.payanam.domain.repository.NoteRepository
import io.payanam.domain.repository.TagRepository
import io.payanam.presentation.data.LocalDataLayer
import io.payanam.shared.logging.AppLogger
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * UI state for the Notes screen: notes and their filtered subset, per-note tag names, tag suggestions,
 * and the read/write status.
 */
data class NotesScreenUiState(
    val notes: List<Note> = emptyList(),
    val filteredNotes: List<Note> = emptyList(),
    val noteTagsById: Map<String, List<String>> = emptyMap(),
    val tagSuggestions: List<String> = emptyList(),
    val searchQuery: String = "",
    val selectedDimensionId: String? = null,
    val isLoading: Boolean = true,
    /** Set by a failed read only; a successful read is the only thing that clears it. */
    val loadFailed: Boolean = false,
    /** Snackbar text for the most recent failed write. */
    val error: String? = null,
    /** Bumped on every failed write, so an identical message still raises a fresh snackbar. */
    val errorEventId: Long = 0,
)

/**
 * Notes-screen ViewModel: observes notes + tags, applies search/dimension filtering, and drives note CRUD.
 *
 * A plain class, not an `androidx.lifecycle.ViewModel`: the desktop constructs it too, so the platform
 * owns [scope] and installs the [AppLogger]. Log event tags are unchanged from its `:app` origin.
 */
class NotesViewModel(
    private val noteRepository: NoteRepository,
    private val tagRepository: TagRepository,
    private val scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Default),
) {
    private val logger = AppLogger.current

    private val _uiState = MutableStateFlow(NotesScreenUiState())

    /** The state the Notes screen renders. */
    val uiState: StateFlow<NotesScreenUiState> = _uiState.asStateFlow()

    init {
        observeTagSuggestions()
        loadNotes()
    }

    private fun observeTagSuggestions() {
        logger.d("NotesViewModel.observeTagSuggestions", "Subscribing to tag suggestions")
        scope.launch {
            tagRepository
                .observeAllTags()
                .map { tags -> tags.map { it.name } }
                .collect { names ->
                    _uiState.update { it.copy(tagSuggestions = names) }
                }
        }
    }

    @Suppress("TooGenericExceptionCaught") // Intentional: multi-operation try block; any repo call can throw
    private fun loadNotes() {
        logger.d("NotesViewModel.loadNotes", "Loading notes")
        scope.launch {
            _uiState.update { it.copy(isLoading = true) }
            try {
                noteRepository.getAllNotes().collect { notes ->
                    val noteTagsById = tagRepository.getTagNamesForNotes(notes.map { it.id })
                    _uiState.update { state ->
                        state.copy(
                            notes = notes,
                            filteredNotes = filterNotes(notes, state.searchQuery, state.selectedDimensionId),
                            noteTagsById = noteTagsById,
                            isLoading = false,
                            loadFailed = false,
                            error = null,
                        )
                    }
                }
            } catch (e: CancellationException) {
                // A cancelled collection is not a load failure; rethrowing keeps structured concurrency.
                throw e
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                logger.e("NotesViewModel.loadNotes", "Error loading notes", e)
                _uiState.update { it.copy(isLoading = false, loadFailed = true, error = e.message) }
            }
        }
    }

    /** Re-runs the notes load after a failed read. */
    fun retryLoad() {
        loadNotes()
    }

    /** Filters the visible notes by [query] (title/details substring). */
    fun updateSearchQuery(query: String) {
        _uiState.update { state ->
            state.copy(
                searchQuery = query,
                filteredNotes = filterNotes(state.notes, query, state.selectedDimensionId),
            )
        }
    }

    /** Restricts the visible notes to one life dimension (null = all). */
    fun setDimensionFilter(dimensionId: String?) {
        _uiState.update { state ->
            state.copy(
                selectedDimensionId = dimensionId,
                filteredNotes = filterNotes(state.notes, state.searchQuery, dimensionId),
            )
        }
    }

    private fun filterNotes(
        notes: List<Note>,
        query: String,
        dimensionId: String?,
    ): List<Note> {
        // Trimmed once, as the Tasks and Habits search fields do; `ignoreCase` folds Unicode for both sides.
        val trimmedQuery = query.trim()
        return notes.filter { note ->
            val matchesQuery =
                trimmedQuery.isEmpty() ||
                    note.title.contains(trimmedQuery, ignoreCase = true) ||
                    note.details?.contains(trimmedQuery, ignoreCase = true) == true
            val selectedCanonicalId = DimensionTaxonomyCatalog.fromCanonicalId(dimensionId)?.id
            val noteCanonicalId = DimensionTaxonomyCatalog.fromCanonicalId(note.dimensionId)?.id
            val matchesDimension =
                dimensionId == null ||
                    note.dimensionId == dimensionId ||
                    (selectedCanonicalId != null && selectedCanonicalId == noteCanonicalId)

            matchesQuery && matchesDimension
        }
    }

    /** Creates a note in [dimensionId] and attaches its initial [tags]. */
    @Suppress("TooGenericExceptionCaught") // Intentional: multi-operation try block; any repo call can throw
    fun createNote(
        title: String,
        details: String?,
        dimensionId: String,
        dimensionLabel: String,
        tags: List<String>,
    ) {
        scope.launch {
            try {
                val input =
                    NoteInput(
                        title = title,
                        details = details,
                        dimensionId = dimensionId,
                        lifeIntentionCategory = dimensionLabel,
                    )
                val note = noteRepository.createNote(input)
                if (tags.isNotEmpty()) {
                    tagRepository.replaceNoteTags(note.id, tags)
                }
                logger.i(
                    "NotesViewModel.createNote",
                    "Note created",
                    mapOf("noteId" to note.id, "tagCount" to tags.size),
                )
            } catch (e: CancellationException) {
                // Cancellation is not a failure; rethrowing keeps structured concurrency.
                throw e
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                logger.e("NotesViewModel.createNote", "Error creating note", e)
                _uiState.update { state ->
                    state.copy(error = e.message, errorEventId = state.errorEventId + 1L)
                }
            }
        }
    }

    /** Saves edits to an existing note and replaces its tag set. */
    @Suppress("TooGenericExceptionCaught") // Intentional: multi-operation try block; any repo call can throw
    fun updateNote(
        noteId: String,
        title: String,
        details: String?,
        dimensionId: String,
        dimensionLabel: String,
        tags: List<String>,
    ) {
        scope.launch {
            try {
                val input =
                    NoteInput(
                        title = title,
                        details = details,
                        dimensionId = dimensionId,
                        lifeIntentionCategory = dimensionLabel,
                    )
                noteRepository.updateNote(noteId, input)
                tagRepository.replaceNoteTags(noteId, tags)
                logger.i(
                    "NotesViewModel.updateNote",
                    "Note updated",
                    mapOf(
                        "noteId" to noteId,
                        "tagCount" to tags.size,
                    ),
                )
            } catch (e: CancellationException) {
                // Cancellation is not a failure; rethrowing keeps structured concurrency.
                throw e
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                logger.e("NotesViewModel.updateNote", "Error updating note", e, mapOf("noteId" to noteId))
                _uiState.update { state ->
                    state.copy(error = e.message, errorEventId = state.errorEventId + 1L)
                }
            }
        }
    }

    /** Permanently deletes a note. */
    @Suppress("TooGenericExceptionCaught") // Intentional: multi-operation try block; any repo call can throw
    fun deleteNote(noteId: String) {
        scope.launch {
            try {
                noteRepository.deleteNote(noteId)
                logger.i("NotesViewModel.deleteNote", "Note deleted", mapOf("noteId" to noteId))
            } catch (e: CancellationException) {
                // Cancellation is not a failure; rethrowing keeps structured concurrency.
                throw e
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                logger.e("NotesViewModel.deleteNote", "Error deleting note", e, mapOf("noteId" to noteId))
                _uiState.update { state ->
                    state.copy(error = e.message, errorEventId = state.errorEventId + 1L)
                }
            }
        }
    }

    /** Clears the current error message shown on the screen. */
    fun clearError() {
        _uiState.update { it.copy(error = null) }
    }

    /** Cancels the coroutine scope this ViewModel holds: the one it created by default, else the caller's. */
    fun dispose() {
        scope.cancel()
    }
}

/**
 * One-line entry point for a platform's destination body; the repositories come from [LocalDataLayer],
 * which the platform installed at startup, so both platforms' call sites are identical.
 */
fun notesViewModel(scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)): NotesViewModel =
    NotesViewModel(
        noteRepository = LocalDataLayer.current.notes,
        tagRepository = LocalDataLayer.current.tags,
        scope = scope,
    )
