// SPDX-License-Identifier: AGPL-3.0-or-later
// Copyright 2026 btm_m
package btm.m.hyperbackport

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.widget.Toast
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlin.concurrent.thread

object SystemUiRestarter {
    internal data class Failure(val title: String, val message: String)
    private val failureState = MutableStateFlow<Failure?>(null)
    internal val failure = failureState.asStateFlow()

    internal fun dismissFailure(displayed: Failure) {
        failureState.compareAndSet(displayed, null)
    }

    private fun showFailure(message: String, partial: Boolean = false) {
        failureState.value = Failure(
            if (partial) tr("部分应用重启失败", "部分应用重启失败") else tr("重启失败", "重启失败"),
            message,
        )
    }

    fun restart(context: Context, targets: Set<ScopeApplication>) {
        thread(name = "scope-app-restart", isDaemon = true) {
            if (targets.isEmpty()) {
                showFailure(tr("请至少选择一个作用域应用", "请至少选择一个作用域应用"))
                return@thread
            }

            val rootCheck = runSu("id")
            if (rootCheck.exitCode != 0 || !rootCheck.output.contains("uid=0")) {
                showFailure(tr("未获得 Root 权限（su 被拒绝、未授权或不可用）", "未获得 Root 权限（su 被拒绝、未授权或不可用）"))
                return@thread
            }

            val failures = buildList {
                targets.forEach { target ->
                    val title = tr(target.title, target.title)
                    val packagePath = runSu("cmd package path ${target.packageName}")
                    if (packagePath.exitCode != 0 || !packagePath.output.contains("package:")) {
                        add("$title：${tr("应用未安装或包名不存在", "应用未安装或包名不存在")}")
                        return@forEach
                    }

                    if (target == ScopeApplication.SECURITY_CENTER) {
                        // The sidebar runs in :ui, and other services use independent process
                        // names. Force-stop the package even when its main PID is absent.
                        val stopResult = runSu("am force-stop --user current com.miui.securitycenter")
                        if (stopResult.exitCode != 0) {
                            val details = stopResult.errorMessage ?: stopResult.output.trim().take(200).ifBlank {
                                tr("命令退出码：%d", "命令退出码：%d").format(stopResult.exitCode)
                            }
                            add(tr("安全服务强制停止失败：%s", "安全服务强制停止失败：%s").format(details))
                        }
                        return@forEach
                    }

                    val pidResult = runSu("pidof ${target.packageName}")
                    val processIds = pidResult.output.trim()
                    if (pidResult.exitCode != 0 || processIds.isBlank()) {
                        add("$title：${tr("应用未在运行", "应用未在运行")}")
                        return@forEach
                    }

                    val killResult = runSu("kill -15 $processIds")
                    if (killResult.exitCode != 0) {
                        add("$title：${restartFailureReason(killResult)}")
                    }
                }
            }
            if (failures.isEmpty()) {
                showToast(context, tr("已重启选中的作用域应用", "已重启选中的作用域应用"))
            } else {
                val restartedCount = targets.size - failures.size
                val prefix = if (restartedCount > 0) {
                    tr("已重启 %d 个应用，以下应用重启失败：", "已重启 %d 个应用，以下应用重启失败：").format(restartedCount) + "\n\n"
                } else ""
                showFailure(prefix + failures.joinToString("\n"), partial = restartedCount > 0)
            }
        }
    }

    private fun restartFailureReason(result: CommandResult): String {
        val output = result.output.lowercase()
        return when {
            "permission denied" in output || "operation not permitted" in output ->
                tr("没有结束进程的权限", "没有结束进程的权限")
            "not found" in output -> tr("结束进程命令不可用", "结束进程命令不可用")
            result.errorMessage != null -> tr("执行命令失败：%s", "执行命令失败：%s").format(result.errorMessage)
            else -> tr("结束进程失败（退出码 %d）", "结束进程失败（退出码 %d）").format(result.exitCode)
        }
    }

    private fun runSu(command: String): CommandResult = runCatching {
        val process = ProcessBuilder("su", "-c", command)
            .redirectErrorStream(true)
            .start()
        val output = process.inputStream.bufferedReader().use { it.readText() }
        val exitCode = process.waitFor()
        CommandResult(exitCode, output, null)
    }.getOrElse { error -> CommandResult(-1, "", error.message ?: error.javaClass.simpleName) }

    private fun showToast(context: Context, message: String) {
        Handler(Looper.getMainLooper()).post {
            Toast.makeText(context.applicationContext, message, Toast.LENGTH_SHORT).show()
        }
    }

    private data class CommandResult(
        val exitCode: Int,
        val output: String,
        val errorMessage: String?,
    )
}

enum class ScopeApplication(val title: String, val packageName: String) {
    SYSTEM_UI("\u7cfb\u7edf\u754c\u9762", "com.android.systemui"),
    SETTINGS("\u8bbe\u7f6e", "com.android.settings"),
    SCREEN_RECORDER("\u5c4f\u5e55\u5f55\u5236", "com.miui.screenrecorder"),
    SECURITY_CENTER("安全服务", "com.miui.securitycenter"),
    SOUND_EFFECT("音质音效", "com.miui.misound"),
}
