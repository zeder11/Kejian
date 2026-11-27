package com.zeder11.kejian.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.zeder11.kejian.data.SitLoginVault
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

@Composable
internal fun SitLoginSettingsDialog(onDismiss: () -> Unit, onMessage: (String) -> Unit) {
    val context = LocalContext.current
    val vault = remember(context) { SitLoginVault(context) }
    val scope = rememberCoroutineScope()
    var account by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var configured by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(true) }
    var error by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(vault) {
        try {
            configured = vault.isConfigured()
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            error = "无法读取本机填写设置。"
        } finally {
            busy = false
        }
    }

    fun changeCredentials(clear: Boolean) {
        busy = true
        error = null
        scope.launch {
            try {
                if (clear) vault.clear() else vault.save(account, password)
                account = ""
                password = ""
                onDismiss()
                onMessage(if (clear) "已删除本机登录信息" else "已加密保存到本机")
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                error = if (clear) "删除失败，请稍后重试。" else "加密保存失败，请稍后重试。"
            } finally {
                busy = false
            }
        }
    }

    AlertDialog(
        onDismissRequest = { if (!busy) onDismiss() },
        title = { Text("统一认证填写设置") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("可选择把统一认证账号和密码加密保存在本机（也可直接使用系统密码自动填充）。到学校登录页后，可点「填入已保存账号」，网页已有输入会保留，验证码和「登录」由你在学校页面操作。")
                if (configured) {
                    Text("本机已保存登录信息。可重新填写以替换，或直接删除。")
                }
                OutlinedTextField(
                    value = account, onValueChange = { if (it.length <= 128) account = it },
                    label = { Text("统一认证账号") }, singleLine = true,
                    enabled = !busy, modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = password, onValueChange = { if (it.length <= 256) password = it },
                    label = { Text("统一认证密码") }, singleLine = true, enabled = !busy,
                    visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                    modifier = Modifier.fillMaxWidth()
                )
                error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            }
        },
        confirmButton = {
            TextButton(
                enabled = !busy && account.isNotBlank() && password.isNotBlank(),
                onClick = { changeCredentials(clear = false) }
            ) { Text("加密保存") }
        },
        dismissButton = {
            if (configured) TextButton(enabled = !busy, onClick = { changeCredentials(clear = true) }) { Text("删除已保存信息") }
            TextButton(enabled = !busy, onClick = onDismiss) { Text("取消") }
        }
    )
}
