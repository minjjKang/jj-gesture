package io.github.minjj.oho

import android.app.AlertDialog
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.ResolveInfo
import android.widget.Toast

internal object LauncherApps {
    private fun launcherIntent() = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
    private val packagePattern = Regex("[A-Za-z][A-Za-z0-9_]*(\\.[A-Za-z][A-Za-z0-9_]*)*")

    fun validPackage(name: String) = name.length <= 255 && packagePattern.matches(name)
    fun validTarget(value: String): Boolean {
        val component = ComponentName.unflattenFromString(value) ?: return false
        return value.length <= 1024 && validPackage(component.packageName) &&
            component.className.none { it.isWhitespace() || it in "/,|" }
    }

    private fun component(info: ResolveInfo) = ComponentName(info.activityInfo.packageName, info.activityInfo.name)

    @Suppress("DEPRECATION")
    private fun entries(context: Context, pkg: String? = null) =
        context.packageManager.queryIntentActivities(launcherIntent().setPackage(pkg), 0)
            .filter { it.activityInfo.exported && it.activityInfo.enabled }

    fun intent(context: Context, value: String?): Intent? {
        val target = value?.let(ComponentName::unflattenFromString) ?: return null
        if (entries(context, target.packageName).none { component(it) == target }) return null
        return Intent.makeMainActivity(target)
    }

    fun label(context: Context, value: String): String {
        val target = ComponentName.unflattenFromString(value) ?: return value
        return runCatching { context.packageManager.getActivityInfo(target, 0)
            .loadLabel(context.packageManager).toString() }.getOrDefault(target.packageName)
    }

    fun choose(context: Context, onSelected: (String) -> Unit) {
        val choices = entries(context).map { info ->
            component(info) to info.loadLabel(context.packageManager).toString()
        }.distinctBy { it.first }.sortedBy { it.second.lowercase() }
        if (choices.isEmpty()) {
            Toast.makeText(context, R.string.no_launch_apps, Toast.LENGTH_SHORT).show()
            return
        }
        AlertDialog.Builder(context).setTitle(R.string.select_app)
            .setItems(choices.map { (target, label) -> "$label\n${target.packageName}" }.toTypedArray()) { _, index ->
                onSelected(choices[index].first.flattenToShortString())
            }.setNegativeButton(android.R.string.cancel, null).show()
    }

    fun chooseExclusions(context: Context, initial: Set<String>, save: (Set<String>) -> Unit) {
        val labels = entries(context).associate { it.activityInfo.packageName to it.loadLabel(context.packageManager).toString() }
        val packages = (labels.keys + initial).sortedBy { (labels[it] ?: it).lowercase() }
        val selected = initial.toMutableSet()
        AlertDialog.Builder(context).setTitle(R.string.previous_exclude)
            .setMultiChoiceItems(packages.map { labels[it]?.let { name -> "$name\n$it" } ?: it }.toTypedArray(),
                packages.map { it in selected }.toBooleanArray()) { _, index, checked ->
                if (checked) selected.add(packages[index]) else selected.remove(packages[index])
            }.setPositiveButton(android.R.string.ok) { _, _ -> save(selected) }
            .setNegativeButton(android.R.string.cancel, null).show()
    }
}
