package com.zeder11.kejian.ui

import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.content.pm.PackageManager
import android.os.Build
import android.provider.Settings

object ExternalAppHelper {
    const val PKG_ALIPAY = "com.eg.android.AlipayGphone"
    const val PKG_EASYCONNECT = "com.sangfor.vpn.client.phone"
    const val PKG_WECOM = "com.tencent.wework"
    const val PKG_WECHAT = "com.tencent.mm"

    fun copyToClipboard(context: Context, label: String, text: String): Boolean {
        if (text.isBlank()) return false
        val manager = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager ?: return false
        manager.setPrimaryClip(ClipData.newPlainText(label, text))
        return true
    }

    fun isInstalled(context: Context, packageName: String): Boolean = runCatching {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            context.packageManager.getPackageInfo(packageName, PackageManager.PackageInfoFlags.of(0))
        } else {
            @Suppress("DEPRECATION")
            context.packageManager.getPackageInfo(packageName, 0)
        }
        true
    }.getOrDefault(false)

    fun launchPackage(context: Context, packageName: String): Boolean {
        val launch = context.packageManager.getLaunchIntentForPackage(packageName) ?: return false
        launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        return runCatching {
            context.startActivity(launch)
            true
        }.getOrDefault(false)
    }

    fun openUri(context: Context, rawUrl: String): Boolean {
        val trimmed = rawUrl.trim()
        if (trimmed.isBlank()) return false
        val intent = Intent(Intent.ACTION_VIEW, Uri.parse(trimmed)).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        return runCatching {
            context.startActivity(intent)
            true
        }.getOrDefault(false)
    }

    internal fun tryLaunch(launch: () -> Unit): Boolean = try {
        launch()
        true
    } catch (_: ActivityNotFoundException) {
        false
    } catch (_: SecurityException) {
        false
    }

    internal fun openSettings(context: Context, preferred: Intent): Boolean =
        tryLaunch { context.startActivity(preferred.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) } ||
            tryLaunch {
                val appDetails = Intent(
                    Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                    Uri.parse("package:${context.packageName}")
                ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                context.startActivity(appDetails)
            }

    private const val ALIPAY_CAMPUS_CARD_URI = "alipays://platformapi/startapp?appId=2013062600000474"

    fun openAlipayForTopUp(context: Context, customUrl: String, idToCopy: String): String {
        val copied = copyToClipboard(context, "一卡通账号", idToCopy.trim())
        val copyNote = if (copied) "（已复制号 ${idToCopy.trim()}）" else ""

        if (customUrl.isNotBlank() && openUri(context, customUrl)) {
            return "已跳转自定义支付宝充值入口$copyNote"
        }
        if (openUri(context, ALIPAY_CAMPUS_CARD_URI)) {
            return "已跳转支付宝「校园一卡通」$copyNote"
        }
        val searchUri = "alipays://platformapi/startapp?appId=20001003&query=${Uri.encode("上海应用技术大学 校园卡")}"
        if (openUri(context, searchUri)) {
            return "已打开支付宝搜索「校园卡」$copyNote"
        }
        if (launchPackage(context, PKG_ALIPAY)) {
            return "已打开支付宝$copyNote，请在「校园一卡通 / 大学生活」充值（可在校园设置填写专属链接）"
        }
        if (openUri(context, "alipays://platformapi/startapp")) {
            return "已尝试唤起支付宝$copyNote"
        }
        return if (copied) "未检测到支付宝，已复制账号 ${idToCopy.trim()}" else "未检测到支付宝，请先安装或在校园入口内使用充值页"
    }
}
