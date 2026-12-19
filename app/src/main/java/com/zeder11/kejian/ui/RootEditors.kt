package com.zeder11.kejian.ui

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async

/** Only value state survives configuration changes. Dialog callbacks belong to the composition. */
internal sealed interface EditorDraft {
    val progress: EditorProgress
    fun currentInput(): Any
}

/** A confirmed action uses the same single-writer lifecycle as an edit. */
internal class ConfirmationDraft<T : Any>(val target: T, val closeDetailOnSuccess: Boolean = false) : EditorDraft {
    override fun currentInput() = target
    override val progress = EditorProgress(target)
}

internal class EditorProgress(val original: Any) {
    var writing by mutableStateOf(false)
    var attempted by mutableStateOf(false)
    var failedDraft by mutableStateOf<Pair<Any, String>?>(null)

    fun fail(input: Any, cause: Throwable?) {
        if (cause is CancellationException) throw cause
        failedDraft = input to (cause?.message?.takeIf { it.isNotBlank() } ?: "保存失败，修改已保留，请重试")
    }
}

/** Activity-scoped, deliberately never saved in a Bundle or on disk. */
internal class RootEditors : ViewModel() {
    var detail by mutableStateOf<DetailRequest?>(null)
        private set

    fun changeDetail(expected: DetailRequest?, next: DetailRequest?): Boolean {
        if (detail !== expected || active != null || showOverrides) return false
        detail = next
        return true
    }

    var showOverrides by mutableStateOf(false)
    var active by mutableStateOf<EditorDraft?>(null)
        private set

    fun open(draft: EditorDraft) {
        if (active == null) active = draft
    }

    fun close(draft: EditorDraft) {
        if (active === draft && !draft.progress.writing) active = null
    }

    // The write captures only the app ViewModel and submitted values. Cancelling the
    // old dialog's await must not unlock or repeat a write that has already started.
    suspend fun save(draft: EditorDraft, write: suspend () -> Result<Unit>): Result<Unit> {
        val progress = draft.progress
        if (active !== draft || progress.writing) {
            return Result.failure(IllegalStateException("编辑状态已变化，请勿重复保存"))
        }
        val input = draft.currentInput()
        progress.writing = true
        return viewModelScope.async {
            try {
                val result = write()
                if (result.isSuccess) {
                    if (draft is ConfirmationDraft<*> && draft.closeDetailOnSuccess) detail = null
                    active = null
                } else {
                    progress.fail(input, result.exceptionOrNull())
                }
                result
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                progress.fail(input, null)
                Result.failure(IllegalStateException("保存失败，修改已保留，请重试"))
            } finally {
                progress.writing = false
            }
        }.await()
    }
}
