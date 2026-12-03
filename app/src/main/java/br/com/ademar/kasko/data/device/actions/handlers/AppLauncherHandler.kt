package br.com.ademar.kasko.data.device.actions.handlers

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ResolveInfo
import android.os.Build
import br.com.ademar.kasko.core.coroutines.DispatcherProvider
import br.com.ademar.kasko.domain.logic.AppMatch
import br.com.ademar.kasko.domain.logic.AppNameMatcher
import br.com.ademar.kasko.domain.logic.ResultDescriptions
import br.com.ademar.kasko.domain.model.Candidate
import br.com.ademar.kasko.domain.model.DeviceAction
import br.com.ademar.kasko.domain.model.DeviceActionResult
import br.com.ademar.kasko.domain.model.FailureReason
import br.com.ademar.kasko.domain.model.InstalledApp
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.withContext
import javax.inject.Inject

/**
 * 8.2–8.4: lista os apps com atividade de launcher (visíveis pela `<queries>` do manifesto),
 * compara o nome com [AppNameMatcher] e abre o app só quando há exatamente uma correspondência.
 */
class AppLauncherHandler @Inject constructor(
    @ApplicationContext private val context: Context,
    private val launcher: ActivityLauncher,
    private val dispatchers: DispatcherProvider,
) : DeviceActionHandler<DeviceAction.OpenApp> {

    override suspend fun handle(action: DeviceAction.OpenApp): DeviceActionResult =
        withContext(dispatchers.io) {
            when (val match = AppNameMatcher.match(action.appName, installedLauncherApps())) {
                is AppMatch.Single -> open(match.app)
                is AppMatch.Ambiguous ->
                    ResultDescriptions.candidatesResult(action.appName.trim(), match.candidates.map { Candidate(it) })
                is AppMatch.NotFound -> ResultDescriptions.failureResult(FailureReason.APP_NOT_FOUND, match.query)
            }
        }

    private fun open(app: InstalledApp): DeviceActionResult {
        val intent = try {
            context.packageManager.getLaunchIntentForPackage(app.packageName)
        } catch (_: RuntimeException) {
            null
        }
        return if (intent != null && launcher.start(intent)) {
            ResultDescriptions.successResult(ResultDescriptions.appOpened(app.label))
        } else {
            ResultDescriptions.failureResult(FailureReason.UNKNOWN, "não consegui abrir o aplicativo ${app.label}.")
        }
    }

    private fun installedLauncherApps(): List<InstalledApp> {
        val pm = context.packageManager
        val query = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        val infos: List<ResolveInfo> = try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                pm.queryIntentActivities(query, PackageManager.ResolveInfoFlags.of(0L))
            } else {
                @Suppress("DEPRECATION")
                pm.queryIntentActivities(query, 0)
            }
        } catch (_: RuntimeException) {
            emptyList()
        }
        return InstalledAppsMapper.normalize(
            infos.map { info ->
                InstalledApp(
                    label = info.loadLabel(pm)?.toString().orEmpty(),
                    packageName = info.activityInfo?.packageName.orEmpty(),
                )
            },
        )
    }
}

object InstalledAppsMapper {
    /** Apara rótulos, descarta entradas sem rótulo ou pacote e remove duplicatas exatas. */
    fun normalize(apps: List<InstalledApp>): List<InstalledApp> =
        apps.map { InstalledApp(it.label.trim(), it.packageName.trim()) }
            .filter { it.label.isNotEmpty() && it.packageName.isNotEmpty() }
            .distinct()
}
