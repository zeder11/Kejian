package com.zeder11.kejian.ui

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.zeder11.kejian.BuildConfig
import com.zeder11.kejian.data.AppUpdateInfo

internal fun openAppUpdateUrl(context: Context, url: String): Boolean {
    val intent = Intent(Intent.ACTION_VIEW, Uri.parse(url)).addCategory(Intent.CATEGORY_BROWSABLE)
    return try {
        context.startActivity(intent)
        true
    } catch (_: ActivityNotFoundException) {
        false
    } catch (_: SecurityException) {
        false
    }
}

@Composable
internal fun AppUpdateDialog(
    info: AppUpdateInfo,
    onIgnore: () -> Unit,
    onDismiss: () -> Unit,
    onDownload: () -> Unit
) {
    val notes = info.releaseNotes.ifBlank { "更新内容请在 GitHub Releases 查看。" }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("发现新版本 v${info.versionName}") },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text("当前版本 v${BuildConfig.VERSION_NAME}")
                Text(if (notes.length > 1500) notes.take(1500) + "…" else notes)
            }
        },
        dismissButton = {
            TextButton(onClick = onIgnore) { Text("忽略此版本") }
            TextButton(onClick = onDismiss) { Text("稍后再说") }
        },
        confirmButton = {
            TextButton(onClick = onDownload) { Text("前往下载") }
        }
    )
}
