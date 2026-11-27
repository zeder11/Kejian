package com.zeder11.kejian.ui

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.zeder11.kejian.BuildConfig
import com.zeder11.kejian.data.AppUpdateInfo
import com.zeder11.kejian.sit.EcardPaymentCodeClient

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
                if (EcardPaymentCodeClient.hasKey()) {
                    Surface(
                        shape = MaterialTheme.shapes.medium,
                        color = MaterialTheme.colorScheme.errorContainer,
                        contentColor = MaterialTheme.colorScheme.onErrorContainer
                    ) {
                        Text(
                            "当前安装的是含 5G 付款码的自用版。GitHub Release 提供的是无密钥正式版，直接覆盖安装会失去 5G 付款码直连能力。",
                            modifier = Modifier.padding(12.dp)
                        )
                    }
                }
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
