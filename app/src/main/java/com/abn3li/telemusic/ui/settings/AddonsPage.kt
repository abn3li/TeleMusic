package com.abn3li.telemusic.ui.settings

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.rounded.Extension
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.abn3li.telemusic.TgMusicApp
import com.abn3li.telemusic.data.addons.AddonException
import com.abn3li.telemusic.data.addons.AddonSettingField
import com.abn3li.telemusic.data.addons.InstalledAddon
import com.abn3li.telemusic.ui.library.AlertAction
import com.abn3li.telemusic.ui.library.AlertTextField
import com.abn3li.telemusic.ui.library.AppAlert
import com.abn3li.telemusic.ui.library.DestructiveRed
import com.abn3li.telemusic.ui.library.GroupActionRow
import com.abn3li.telemusic.ui.library.GroupCard
import com.abn3li.telemusic.ui.library.GroupDivider
import com.abn3li.telemusic.ui.library.GroupFooter
import com.abn3li.telemusic.ui.library.GroupHeader
import com.abn3li.telemusic.ui.library.GroupLabelColor
import com.abn3li.telemusic.ui.library.GroupOption
import com.abn3li.telemusic.ui.library.GroupRow
import com.abn3li.telemusic.ui.library.GroupSwitch
import com.abn3li.telemusic.ui.library.GroupValue
import com.abn3li.telemusic.ui.library.LargeTitleList
import kotlinx.coroutines.launch

/** Installing addons from a link, turning them on and off, their order and their settings. */
@Composable
internal fun AddonsPage(app: TgMusicApp, onBack: () -> Unit) {
    val repo = app.addons
    val addons by repo.addons.collectAsState()
    val upgrade by repo.upgradeEnabled.collectAsState()
    val upgradeYouTube by repo.upgradeYouTube.collectAsState()
    val upgradeTelegram by repo.upgradeTelegram.collectAsState()
    val scope = rememberCoroutineScope()
    val uriHandler = androidx.compose.ui.platform.LocalUriHandler.current
    var openId by rememberSaveable { mutableStateOf<String?>(null) }
    var adding by remember { mutableStateOf(false) }
    var link by remember { mutableStateOf("") }
    var checking by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var preview by remember { mutableStateOf<InstalledAddon?>(null) }

    val open = addons.firstOrNull { it.id == openId }
    if (open != null) {
        BackHandler { openId = null }
        AddonDetailPage(app, open, onBack = { openId = null })
        return
    }

    LargeTitleList(title = "Addons", onBack = onBack, grouped = true) {
        item("builtin") {
            Spacer(Modifier.height(8.dp))
            FlacQualitySettingsGroup(builtIn = true)
        }
        item("external") {
            GroupHeader("External Addons")
            GroupCard {
                GroupRow(title = "External Addons",
                    icon = { com.abn3li.telemusic.ui.library.GroupIcon(androidx.compose.material.icons.Icons.Rounded.Extension, androidx.compose.ui.graphics.Color(0xFF5E5CE6)) },
                    trailing = { GroupSwitch(upgrade, repo::setUpgradeEnabled) })
                if (upgrade) {
                    GroupDivider()
                    Text("Find better quality for", color = GroupLabelColor, fontSize = 13.sp,
                        modifier = Modifier.padding(start = 16.dp, top = 10.dp, end = 16.dp))
                    GroupRow(title = "YouTube songs", trailing = { GroupSwitch(upgradeYouTube, repo::setUpgradeYouTube) })
                    GroupDivider()
                    GroupRow(title = "Telegram songs", trailing = { GroupSwitch(upgradeTelegram, repo::setUpgradeTelegram) })
                }
            }
            GroupFooter(if (upgrade) "Songs no addon has keep their original audio." else "Turning this on turns FLAC Upgrade off.")
        }
        // Offered once External Addons is on, until it's installed.
        if (upgrade && addons.none { RECOMMENDED_HOST in it.host }) item("recommended") {
            GroupHeader("Recommended")
            GroupCard {
                GroupRow(title = "NullBeat", desc = "Needs TorBox",
                    icon = { com.abn3li.telemusic.ui.library.GroupIcon(androidx.compose.material.icons.Icons.Rounded.MusicNote, androidx.compose.ui.graphics.Color(0xFF2C2C2E)) },
                    onClick = { uriHandler.openUri(RECOMMENDED_URL) },
                    trailing = { GroupValue("Get link") })
            }
        }
        item("installed") {
            GroupHeader("Installed")
            GroupCard {
                addons.forEachIndexed { index, addon ->
                    if (index > 0) GroupDivider()
                    GroupRow(
                        title = addon.manifest.name,
                        desc = listOfNotNull(addon.manifest.abilities().joinToString(", ").ifBlank { null },
                            "Not answering".takeIf { repo.paused(addon.id) }).joinToString(" · ").ifBlank { null },
                        icon = addon.manifest.icon?.let { icon -> { AsyncImage(icon, null, Modifier.size(29.dp).clip(RoundedCornerShape(7.dp))) } },
                        onClick = { openId = addon.id },
                        trailing = { GroupSwitch(addon.enabled, { repo.setEnabled(addon.id, it) }) }
                    )
                }
                if (addons.isNotEmpty()) GroupDivider()
                // Grey until External Addons is on.
                GroupActionRow("Add Addon…", enabled = upgrade) { link = ""; error = null; adding = true }
            }
        }
    }

    if (adding) {
        AppAlert(
            title = "Add Addon",
            message = "Paste the addon's link (it ends in /manifest.json, or is the address before it).",
            onDismiss = { if (!checking) adding = false },
            actions = listOf(
                AlertAction("Cancel", enabled = !checking) { adding = false },
                AlertAction("Next", bold = true, enabled = link.isNotBlank() && !checking, loading = checking) {
                    checking = true; error = null
                    scope.launch {
                        try { preview = repo.preview(link); adding = false }
                        catch (e: AddonException) { error = e.message }
                        catch (e: Exception) { error = "Couldn't read that addon." }
                        finally { checking = false }
                    }
                }
            )
        ) {
            AlertTextField(link, { link = it; error = null }, "https://…/manifest.json", keyboardType = KeyboardType.Uri, isError = error != null,
                noCorrection = true)
            error?.let { Text(it, color = DestructiveRed, fontSize = 13.sp, modifier = Modifier) }
        }
    }

    preview?.let { addon ->
        AppAlert(
            title = "Add ${addon.manifest.name}?",
            message = listOfNotNull(
                addon.manifest.description,
                "From ${addon.host}.",
                // A plain http link isn't encrypted: say so before anything is sent to it again.
                "This link isn't encrypted (http): anyone on the same network can see what's sent to it, keys included."
                    .takeIf { addon.baseUrl.startsWith("http://", ignoreCase = true) },
                addon.manifest.abilities().takeIf { it.isNotEmpty() }?.let { "It can: ${it.joinToString(", ")}." },
                "What it offers is up to the people who run it, not TeleMusic."
            ).joinToString("\n\n"),
            onDismiss = { preview = null },
            actions = listOf(
                AlertAction("Cancel") { preview = null },
                AlertAction("Add", bold = true) { repo.install(addon); preview = null }
            )
        )
    }
}

private const val RECOMMENDED_HOST = "nullbeat.thevolecitor.qzz.io"
private const val RECOMMENDED_URL = "https://nullbeat.thevolecitor.qzz.io/"

/** One addon: what it is, its settings, its place in the order, and removing it. */
@Composable
private fun AddonDetailPage(app: TgMusicApp, addon: InstalledAddon, onBack: () -> Unit) {
    val repo = app.addons
    val scope = rememberCoroutineScope()
    val addons by repo.addons.collectAsState()
    val index = addons.indexOfFirst { it.id == addon.id }
    var editing by remember { mutableStateOf<AddonSettingField?>(null) }
    var reloading by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf<String?>(null) }
    var confirmRemove by remember { mutableStateOf(false) }

    LargeTitleList(title = addon.manifest.name, onBack = onBack, grouped = true) {
        item("about") {
            Spacer(Modifier.height(8.dp))
            GroupCard {
                GroupRow(title = "Version", trailing = { GroupValue(addon.manifest.version, showChevron = false) })
                GroupDivider()
                GroupRow(title = "Server", trailing = { GroupValue(addon.host, showChevron = false) })
                addon.manifest.abilities().takeIf { it.isNotEmpty() }?.let {
                    GroupDivider()
                    GroupRow(title = "Can Do", desc = it.joinToString(", "))
                }
            }
            addon.manifest.description?.let { GroupFooter(it) }
        }
        if (addon.manifest.canNotify) item("notices") {
            Spacer(Modifier.height(12.dp))
            GroupCard {
                GroupRow(title = "Messages", trailing = { GroupSwitch(addon.notices, { repo.setNotices(addon.id, it) }) })
            }
            GroupFooter("Short messages from ${addon.manifest.name}, like when it's down or needs a new key.")
        }
        // A setting kept apart per network shows twice: one for Wi-Fi, one for mobile data.
        val fields = addon.manifest.settings.flatMap { f ->
            if (!f.perNetwork) listOf(f) else listOf(false, true).map { cellular ->
                f.copy(key = com.abn3li.telemusic.data.addons.InstalledAddon.networkKey(f.key, cellular),
                    label = "${f.label} (${if (cellular) "Mobile Data" else "Wi-Fi"})",
                    defaultValue = addon.settings[f.key] ?: f.defaultValue, perNetwork = false)
            }
        }
        if (fields.isNotEmpty()) item("settings") {
            GroupHeader("Settings")
            GroupCard {
                fields.forEachIndexed { i, field ->
                    if (i > 0) GroupDivider()
                    val value = addon.settings[field.key] ?: field.defaultValue
                    if (field.type == "toggle") {
                        GroupRow(title = field.label, desc = field.help,
                            trailing = { GroupSwitch(value == "true", { repo.setSetting(addon.id, field.key, it.toString()) }) })
                    } else {
                        val shown = when {
                            value.isNullOrEmpty() -> "Not Set"
                            // A choice from its list isn't a secret, whatever it's called.
                            field.type == "select" -> field.options.firstOrNull { it.first == value }?.second ?: value
                            field.isSecret -> "••••••"
                            else -> value
                        }
                        GroupRow(title = field.label, desc = field.help, onClick = { editing = field },
                            trailing = { GroupValue(shown.take(24)) })
                    }
                }
            }
        }
        item("order") {
            GroupHeader("Order")
            GroupCard {
                GroupActionRow("Move Up", enabled = index > 0) { repo.move(addon.id, -1) }
                GroupDivider()
                GroupActionRow("Move Down", enabled = index in 0 until addons.lastIndex) { repo.move(addon.id, 1) }
            }
            GroupFooter("Addons higher up are asked first for a song's better copy.")
        }
        item("actions") {
            Spacer(Modifier.height(12.dp))
            GroupCard {
                GroupActionRow("Check for Updates", enabled = !reloading, loading = reloading) {
                    reloading = true; message = null
                    scope.launch {
                        message = try { repo.reload(addon.id); "Up to date." }
                        catch (e: AddonException) { e.message } catch (e: Exception) { "Couldn't reach the addon." }
                        reloading = false
                    }
                }
                GroupDivider()
                GroupActionRow("Remove Addon", color = DestructiveRed) { confirmRemove = true }
            }
            message?.let { GroupFooter(it, color = GroupLabelColor) }
        }
    }

    editing?.let { field ->
        var text by remember(field.key) { mutableStateOf(addon.settings[field.key] ?: field.defaultValue.orEmpty()) }
        AppAlert(
            title = field.label,
            message = field.help,
            onDismiss = { editing = null },
            actions = if (field.type == "select") listOf(AlertAction("Cancel") { editing = null })
            else listOf(
                AlertAction("Cancel") { editing = null },
                AlertAction("Save", bold = true) { repo.setSetting(addon.id, field.key, text.trim().ifEmpty { null }); editing = null }
            )
        ) {
            if (field.type == "select") {
                Column {
                    field.options.forEachIndexed { i, (value, label) ->
                        if (i > 0) GroupDivider()
                        GroupOption(label, selected = value == (addon.settings[field.key] ?: field.defaultValue), startPadding = 4) {
                            repo.setSetting(addon.id, field.key, value); editing = null
                        }
                    }
                }
            } else {
                AlertTextField(text, { text = it }, field.placeholder ?: field.label,
                    keyboardType = if (field.type == "number") KeyboardType.Number else KeyboardType.Text, secret = field.isSecret)
            }
        }
    }

    if (confirmRemove) {
        AppAlert(
            title = "Remove ${addon.manifest.name}?",
            message = "Its songs in your library stay, but won't play until it's added again.",
            onDismiss = { confirmRemove = false },
            actions = listOf(
                AlertAction("Cancel") { confirmRemove = false },
                AlertAction("Remove", destructive = true) { confirmRemove = false; repo.remove(addon.id); onBack() }
            )
        )
    }
}

