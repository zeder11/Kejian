package com.zeder11.kejian.ui

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.view.Window
import java.util.WeakHashMap
import android.graphics.Bitmap
import android.os.SystemClock
import android.view.WindowManager
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.ui.window.Dialog
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogWindowProvider
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.repeatOnLifecycle
import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.qrcode.QRCodeWriter
import com.zeder11.kejian.data.EcardPayCredentials
import com.zeder11.kejian.data.EcardPayVault
import com.zeder11.kejian.sit.EcardPaymentCodeClient
import com.zeder11.kejian.sit.PayCodeOutcome
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** 二维码有效期（学校页面文案：二维码每 60 秒刷新）。 */
private const val QR_TTL_SECONDS = 60

internal fun computeQrSecondsLeft(
    issuedAtElapsedMs: Long,
    nowElapsedMs: Long,
    ttlSeconds: Int = QR_TTL_SECONDS
): Int {
    if (issuedAtElapsedMs <= 0L) return 0
    val elapsedMs = nowElapsedMs - issuedAtElapsedMs
    if (elapsedMs < 0L) return 0
    val elapsedSec = (elapsedMs / 1000L).toInt()
    return (ttlSeconds - elapsedSec).coerceAtLeast(0)
}

/**
 * 原生付款码：优先复用有效票据直接取码，失效时自动换票，并在后台线程生成二维码。
 * 全程只访问 ecard.sit.edu.cn 的 443 端口，不需要校园网 / EasyConnect。
 */
@Composable
fun PaymentCodeDialog(
    onDismiss: () -> Unit,
    message: (String) -> Unit,
    defaultStudentId: String = "",
    startInSetup: Boolean = false,
    onOpenWebPayCode: (() -> Unit)? = null,
    readSessionEpoch: suspend () -> Long = { 0L },
    onTokenRefreshed: (String, String, Long?) -> Unit = { _, _, _ -> },
    onCredentialsCleared: () -> Unit = {}
) {
    val context = LocalContext.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val vault = remember(context) { EcardPayVault(context) }
    val scope = rememberCoroutineScope()

    var creds by remember { mutableStateOf<EcardPayCredentials?>(null) }
    var setupMode by remember(startInSetup) { mutableStateOf(startInSetup) }
    var busy by remember { mutableStateOf(true) }
    var loading by remember { mutableStateOf(true) }
    var code by remember { mutableStateOf<String?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var needRebind by remember { mutableStateOf(false) }
    var secondsLeft by remember { mutableIntStateOf(QR_TTL_SECONDS) }
    var refreshKey by remember { mutableIntStateOf(0) }
    var qrNonce by remember { mutableIntStateOf(0) }
    var codeIssuedElapsedMs by remember { mutableLongStateOf(0L) }
    var hasLoadedOnce by remember { mutableStateOf(false) }

    val brighten = !setupMode
    DisposableEffect(context, brighten) {
        val guard = paymentWindowFor(context.paymentHostWindow())
        if (brighten) guard.protect()
        onDispose { guard.restore() }
    }

    val latestSetupMode by rememberUpdatedState(setupMode)
    val latestCreds by rememberUpdatedState(creds)
    val latestLoading by rememberUpdatedState(loading)
    val latestCode by rememberUpdatedState(code)
    val latestIssuedMs by rememberUpdatedState(codeIssuedElapsedMs)
    DisposableEffect(lifecycle) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME &&
                !latestSetupMode &&
                latestCreds != null &&
                !latestLoading
            ) {
                val left = computeQrSecondsLeft(latestIssuedMs, SystemClock.elapsedRealtime(), QR_TTL_SECONDS)
                if (latestCode == null || left <= 0) {
                    code = null
                    codeIssuedElapsedMs = 0L
                    refreshKey++
                } else {
                    secondsLeft = left
                }
            }
        }
        lifecycle.addObserver(observer)
        onDispose { lifecycle.removeObserver(observer) }
    }

    // 首次：读凭据
    LaunchedEffect(vault) {
        val stored = runCatching { vault.read() }.getOrNull()
        currentCoroutineContext().ensureActive()
        if (stored == null || !stored.isUsable) {
            setupMode = true
            loading = false
        } else {
            creds = stored
        }
        busy = false
    }

    // 换票 + 取码（优先复用 2 小时内票据）；取新码时先隐藏旧码避免误刷失效码
    LaunchedEffect(refreshKey, creds, setupMode) {
        if (setupMode) return@LaunchedEffect
        val current = creds ?: return@LaunchedEffect
        loading = true
        code = null
        codeIssuedElapsedMs = 0L
        error = null
        val sessionEpochAtStart = runCatching { readSessionEpoch() }.getOrNull()
        currentCoroutineContext().ensureActive()
        if (setupMode || creds !== current) return@LaunchedEffect
        val result = EcardPaymentCodeClient.fetchQrCodeWithAutoRefresh(
            custname = current.custname,
            stuempno = current.stuempno,
            password = current.password,
            onTokenRefreshed = { token ->
                if (!setupMode && creds === current) {
                    onTokenRefreshed(current.stuempno, token, sessionEpochAtStart)
                }
            }
        )
        if (setupMode || creds !== current) return@LaunchedEffect
        when (result) {
            is PayCodeOutcome.Ok -> {
                codeIssuedElapsedMs = SystemClock.elapsedRealtime()
                hasLoadedOnce = true
                code = result.value
                secondsLeft = QR_TTL_SECONDS
                needRebind = false
                qrNonce++
            }
            is PayCodeOutcome.Failed -> {
                code = null
                codeIssuedElapsedMs = 0L
                error = result.message
                needRebind = result.needRebind
            }
        }
        loading = false
    }

    // 基于真实单调时钟的倒计时：仅在前台可见时轮询，切后台/锁屏自动挂起，回到前台立刻校验并刷新过期码
    LaunchedEffect(lifecycle, qrNonce, code, setupMode) {
        if (setupMode || code == null || qrNonce == 0 || codeIssuedElapsedMs <= 0L) return@LaunchedEffect
        lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            while (!setupMode) {
                val remaining = computeQrSecondsLeft(codeIssuedElapsedMs, SystemClock.elapsedRealtime(), QR_TTL_SECONDS)
                if (remaining <= 0) {
                    code = null
                    codeIssuedElapsedMs = 0L
                    refreshKey++
                    break
                }
                secondsLeft = remaining
                delay(500L)
            }
        }
    }

    val qrState by produceState<Pair<String, Bitmap>?>(initialValue = null, key1 = code, key2 = setupMode) {
        value = null
        if (setupMode) return@produceState
        val currentCode = code
        if (!currentCode.isNullOrBlank()) {
            val rendered = withContext(Dispatchers.Default) {
                runCatching { encodeQr(currentCode) }.getOrNull()
            }
            if (rendered != null) {
                value = currentCode to rendered
            }
        }
    }

    if (setupMode) {
        fun updateCredentials(failureAction: String, action: suspend () -> Unit) {
            if (busy) return
            busy = true
            scope.launch {
                try {
                    action()
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (failure: Exception) {
                    message("$failureAction：${failure.message ?: "未知错误"}")
                } finally {
                    busy = false
                }
            }
        }

        SetupContent(
            initialCreds = creds,
            defaultStudentId = defaultStudentId,
            busy = busy,
            onDismiss = { if (!busy) onDismiss() },
            onClear = if (creds != null) {
                {
                    updateCredentials("删除失败") {
                        vault.clear()
                        EcardPaymentCodeClient.clearCachedToken()
                        creds = null
                        code = null
                        codeIssuedElapsedMs = 0L
                        hasLoadedOnce = false
                        onCredentialsCleared()
                        onDismiss()
                        message("已删除本机付款码凭据并退出校园卡会话")
                    }
                }
            } else {
                null
            },
            onSaved = { saved ->
                updateCredentials("保存失败") {
                    EcardPaymentCodeClient.clearCachedToken()
                    vault.save(saved.custname, saved.stuempno, saved.password)
                    creds = saved
                    setupMode = false
                    code = null
                    codeIssuedElapsedMs = 0L
                    error = null
                    needRebind = false
                    refreshKey++
                    message("付款码凭据已保存到本机")
                }
            }
        )
        return
    }

    Dialog(onDismissRequest = onDismiss) {
        val dialogWindow = (LocalView.current.parent as? DialogWindowProvider)?.window
        DisposableEffect(dialogWindow) {
            val guard = paymentWindowFor(dialogWindow)
            guard.protect()
            onDispose { guard.restore() }
        }
        Surface(
            shape = RoundedCornerShape(20.dp),
            color = MaterialTheme.colorScheme.surface,
            tonalElevation = 6.dp,
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 16.dp)
            ) {
                Box(modifier = Modifier.fillMaxWidth()) {
                    Text(
                        "校园卡付款码",
                        style = MaterialTheme.typography.titleLarge,
                        modifier = Modifier.align(Alignment.Center)
                    )
                    IconButton(
                        onClick = onDismiss,
                        modifier = Modifier.align(Alignment.CenterEnd)
                    ) {
                        Icon(Icons.Filled.Close, contentDescription = "关闭")
                    }
                }

                val currentQrBitmap = if (!loading && code != null && qrState?.first == code && secondsLeft > 0) {
                    qrState?.second
                } else {
                    null
                }
                when {
                    loading -> {
                        Spacer(Modifier.height(28.dp))
                        CircularProgressIndicator()
                        Text(
                            if (hasLoadedOnce) "正在刷新付款码…" else "正在获取付款码…",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Spacer(Modifier.height(28.dp))
                    }
                    currentQrBitmap != null -> {
                        Surface(
                            color = Color.White,
                            shape = RoundedCornerShape(12.dp)
                        ) {
                            Image(
                                bitmap = currentQrBitmap.asImageBitmap(),
                                contentDescription = "校园卡付款码",
                                modifier = Modifier
                                    .padding(10.dp)
                                    .size(236.dp)
                            )
                        }
                        Text(
                            "${secondsLeft}s 自动刷新 · 防截屏",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    code != null && secondsLeft > 0 -> {
                        Spacer(Modifier.height(28.dp))
                        CircularProgressIndicator()
                        Text(
                            "正在生成二维码…",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Spacer(Modifier.height(28.dp))
                    }
                }

                error?.let { text ->
                    Surface(
                        color = MaterialTheme.colorScheme.errorContainer,
                        contentColor = MaterialTheme.colorScheme.onErrorContainer,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text,
                            style = MaterialTheme.typography.bodySmall,
                            modifier = Modifier.padding(12.dp)
                        )
                    }
                    if (onOpenWebPayCode != null) {
                        OutlinedButton(
                            onClick = {
                                onDismiss()
                                onOpenWebPayCode()
                            },
                            modifier = Modifier.fillMaxWidth()
                        ) { Text("用网页版付款码") }
                    }
                    if (needRebind) {
                        OutlinedButton(
                            onClick = { setupMode = true },
                            modifier = Modifier.fillMaxWidth()
                        ) { Text("重新导入凭据") }
                    }
                }

                Button(
                    onClick = { refreshKey++ },
                    enabled = !loading && creds != null,
                    modifier = Modifier.fillMaxWidth()
                ) { Text(if (error != null) "重试" else "刷新") }
            }
        }
    }
}

@Composable
private fun SetupContent(
    initialCreds: EcardPayCredentials?,
    defaultStudentId: String,
    busy: Boolean,
    onDismiss: () -> Unit,
    onClear: (() -> Unit)?,
    onSaved: (EcardPayCredentials) -> Unit
) {
    var custname by remember(initialCreds) { mutableStateOf(initialCreds?.custname.orEmpty()) }
    var stuempno by remember(initialCreds, defaultStudentId) {
        mutableStateOf(initialCreds?.stuempno?.ifBlank { defaultStudentId } ?: defaultStudentId)
    }
    var password by remember(initialCreds) { mutableStateOf("") }
    val canSave = custname.isNotBlank() && stuempno.isNotBlank() && password.isNotBlank()

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("导入付款码凭据") },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    if (initialCreds == null) {
                        "填写姓名、学号与一卡通密码（一般 6 位数字），仅本机加密保存。"
                    } else {
                        "已保存付款码凭据，可重填覆盖或清除。"
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                OutlinedTextField(
                    value = custname,
                    onValueChange = { custname = it },
                    label = { Text("姓名（custname）") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = stuempno,
                    onValueChange = { stuempno = it },
                    label = { Text("学号（stuempno）") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    modifier = Modifier.fillMaxWidth()
                )
                val previousId = (initialCreds?.stuempno?.takeIf { it.isNotBlank() } ?: defaultStudentId).trim()
                if (previousId.isNotBlank() && stuempno.trim().isNotBlank() && stuempno.trim() != previousId) {
                    Text(
                        "检测到更换学号（$previousId → ${stuempno.trim()}），保存并验证后将隔离旧账单并重置宿舍绑定。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.primary
                    )
                }
                OutlinedTextField(
                    value = password,
                    onValueChange = { password = it },
                    label = { Text("一卡通密码") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                    visualTransformation = PasswordVisualTransformation(),
                    modifier = Modifier.fillMaxWidth()
                )
            }
        },
        confirmButton = {
            Button(
                onClick = { onSaved(EcardPayCredentials(custname.trim(), stuempno.trim(), password.trim())) },
                enabled = canSave && !busy
            ) { Text("保存并出码") }
        },
        dismissButton = {
            Row {
                if (initialCreds != null && onClear != null) {
                    TextButton(onClick = onClear, enabled = !busy) {
                        Text("清除已存凭据", color = MaterialTheme.colorScheme.error)
                    }
                }
                TextButton(onClick = onDismiss, enabled = !busy) { Text("取消") }
            }
        }
    )
}

private fun encodeQr(content: String, sizePx: Int = 720): Bitmap {
    val hints = mapOf(EncodeHintType.MARGIN to 2, EncodeHintType.CHARACTER_SET to "UTF-8")
    val matrix = QRCodeWriter().encode(content, BarcodeFormat.QR_CODE, sizePx, sizePx, hints)
    val pixels = IntArray(matrix.width * matrix.height)
    for (y in 0 until matrix.height) {
        val offset = y * matrix.width
        for (x in 0 until matrix.width) {
            pixels[offset + x] = if (matrix[x, y]) 0xFF000000.toInt() else 0xFFFFFFFF.toInt()
        }
    }
    return Bitmap.createBitmap(pixels, matrix.width, matrix.height, Bitmap.Config.ARGB_8888)
}

// Main-thread only. The shared value has no reference back to its window or activity.
private val paymentWindows = WeakHashMap<Window, PaymentWindowState>()

internal tailrec fun Context.paymentHostWindow(): Window? = when (this) {
    is Activity -> window
    is ContextWrapper -> if (baseContext !== this) baseContext.paymentHostWindow() else null
    else -> null
}

internal fun paymentWindowFor(window: Window?): PortalPaymentWindow {
    val secureFlag = WindowManager.LayoutParams.FLAG_SECURE
    val shared = if (window == null) PaymentWindowState() else paymentWindows.getOrPut(window) { PaymentWindowState() }
    return PortalPaymentWindow(
        capture = {
            (((window?.attributes?.flags ?: 0) and secureFlag) != 0) to (window?.attributes?.screenBrightness ?: -1f)
        },
        shared = shared,
        apply = { secure, brightness ->
            if (window != null) {
                if (secure) window.addFlags(secureFlag)
                window.attributes = window.attributes.apply { screenBrightness = brightness }
                if (!secure) window.clearFlags(secureFlag)
            }
        }
    )
}
