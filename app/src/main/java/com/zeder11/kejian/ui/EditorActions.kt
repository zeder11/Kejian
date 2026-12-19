package com.zeder11.kejian.ui

import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/** Read the live draft on back/close, so undoing edits also clears the discard prompt. */
internal class EditorActions(
    private val scope: CoroutineScope,
    private val onDismiss: () -> Unit,
    private val readDraft: () -> Any,
    private val progress: EditorProgress = EditorProgress(readDraft())
) {
    private var finished = false
    private var submitting by mutableStateOf(false)
    val saving: Boolean get() = submitting || progress.writing
    val attempted: Boolean get() = progress.attempted
    val failure: String? get() = progress.failedDraft?.takeIf { it.first == readDraft() }?.second
    var confirmDiscard by mutableStateOf(false)
        private set

    private var pendingExit: (() -> Unit)? = null

    fun requestDismiss() = requestExit(onDismiss)

    fun requestExit(action: () -> Unit) {
        if (saving || finished || confirmDiscard) return
        if (progress.original == readDraft()) {
            finish(action)
        } else {
            pendingExit = action
            confirmDiscard = true
        }
    }

    fun keepEditing() {
        pendingExit = null
        confirmDiscard = false
    }

    fun discard() {
        if (confirmDiscard) finish(pendingExit ?: onDismiss)
    }

    fun finish(action: () -> Unit) {
        if (saving || finished) return
        finished = true
        action()
    }

    fun submit(valid: Boolean, save: suspend () -> Result<Unit>) {
        if (!scope.isActive || saving || finished || confirmDiscard) return
        progress.attempted = true
        progress.failedDraft = null
        if (!valid) return
        val draft = readDraft()
        // Lock synchronously, before a second tap can enqueue another coroutine.
        submitting = true
        // Transfer ownership to the ViewModel before a rotation can cancel the UI scope.
        scope.launch(start = CoroutineStart.UNDISPATCHED) {
            try {
                val result = save()
                if (result.isSuccess) {
                    // The caller closes its own dialog on success.
                    finished = true
                } else {
                    progress.fail(draft, result.exceptionOrNull())
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                progress.fail(draft, null)
            } finally {
                submitting = false
            }
        }
    }
}

@Composable
internal fun rememberEditorActions(
    onDismiss: () -> Unit,
    progress: EditorProgress? = null,
    readDraft: () -> Any
): EditorActions {
    val scope = rememberCoroutineScope()
    val latestDraft by rememberUpdatedState(readDraft)
    val latestDismiss by rememberUpdatedState(onDismiss)
    val editor = remember(progress) {
        EditorActions(scope, { latestDismiss() }, { latestDraft() }, progress ?: EditorProgress(latestDraft()))
    }
    if (editor.confirmDiscard) {
        AlertDialog(
            onDismissRequest = editor::keepEditing,
            title = { Text("放弃未保存的修改？") },
            text = { Text("退出后，本次修改将丢失。") },
            confirmButton = {
                TextButton(onClick = editor::discard) {
                    Text("放弃修改", color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = { TextButton(onClick = editor::keepEditing) { Text("继续编辑") } }
        )
    }
    return editor
}
