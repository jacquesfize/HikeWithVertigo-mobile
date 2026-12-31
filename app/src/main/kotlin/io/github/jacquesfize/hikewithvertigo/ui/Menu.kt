package io.github.jacquesfize.hikewithvertigo.ui

import android.app.LocaleManager
import android.content.Context
import android.os.Build
import android.os.LocaleList
import android.widget.Toast
import androidx.annotation.RequiresApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.min
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import androidx.core.view.WindowCompat
import io.github.jacquesfize.hikewithvertigo.BuildConfig
import io.github.jacquesfize.hikewithvertigo.R

/** What is read or set once in a while, in a drawer on the right: language, guide, levels, news, sources and limits. */
@Composable
internal fun Menu(onLevels: () -> Unit, onNews: () -> Unit, updates: (@Composable () -> Unit)?, onClose: () -> Unit) = Dialog(
    onClose, DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false),
) {
    DarkSystemBarIcons()
    val end = WindowInsets.safeDrawing.asPaddingValues().calculateEndPadding(LocalLayoutDirection.current)
    // Against the edge whatever the width; the map stays visible beside it, to close the menu
    BoxWithConstraints(Modifier.fillMaxSize()) { val drawer = min(384.dp + end, maxWidth - 46.dp); Row {
        // The back button closes the menu for screen readers, and so does its own button
        Box(Modifier.weight(1f).fillMaxHeight().clickable(remember { MutableInteractionSource() }, null, onClick = onClose).clearAndSetSemantics {})
        // The ledge of the wordmark, standing on its end
        Box(Modifier.width(6.dp).fillMaxHeight().background(Palette.Ink))
        Column(
            Modifier.width(drawer).fillMaxHeight().background(Palette.Panel)
                .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Vertical + WindowInsetsSides.End))
                .verticalScroll(rememberScrollState()).padding(horizontal = 20.dp, vertical = 12.dp),
        ) {
            Row(Modifier.fillMaxWidth().padding(bottom = 8.dp), Arrangement.SpaceBetween, Alignment.CenterVertically) {
                PanelTitle(stringResource(R.string.menu_open))
                RoundButton(AppIcon.CLOSE, stringResource(R.string.menu_close), onClose)
            }
            if (Build.VERSION.SDK_INT >= 33) {
                Separator()
                LanguageRow()
            }
            GuideRow()
            LinkRow(stringResource(R.string.levels_title), onLevels)
            LinkRow(stringResource(R.string.news_title), onNews)
            updates?.invoke()
            Block(stringResource(R.string.brand_sources)) {
                Paragraph(stringResource(R.string.brand_sources_text))
                Paragraph(stringResource(R.string.brand_method))
                Paragraph(stringResource(R.string.brand_privacy))
            }
            Block(stringResource(R.string.about_title)) {
                Paragraph(stringResource(R.string.brand_caution))
                Paragraph(stringResource(R.string.about_version, BuildConfig.VERSION_NAME))
                Paragraph(stringResource(R.string.about_font))
            }
        }
    } }
}

/** A dialog has its own window, whose light symbols would vanish on the white of the menu. */
@Composable
private fun DarkSystemBarIcons() {
    val view = LocalView.current
    SideEffect {
        val window = (view.parent as? DialogWindowProvider)?.window ?: return@SideEffect
        WindowCompat.getInsetsController(window, view).apply {
            isAppearanceLightStatusBars = true
            isAppearanceLightNavigationBars = true
        }
    }
}

/** The guide is a web page, in the language of the app: it opens in the browser. */
@Composable
private fun GuideRow() {
    val context = LocalContext.current
    val browser = LocalUriHandler.current
    val address = stringResource(R.string.menu_guide_address)
    LinkRow(stringResource(R.string.menu_guide)) {
        // Compose reports a phone without any browser this way
        try { browser.openUri(address) } catch (_: IllegalArgumentException) {
            Toast.makeText(context, R.string.exports_no_app, Toast.LENGTH_LONG).show()
        }
    }
}

@Composable
internal fun LinkRow(text: String, onClick: () -> Unit) {
    Separator()
    Row(
        Modifier.fillMaxWidth().clickable(role = Role.Button, onClick = onClick).heightIn(min = 60.dp),
        Arrangement.spacedBy(12.dp), Alignment.CenterVertically,
    ) {
        Text(text, Modifier.weight(1f), fontWeight = FontWeight.Bold)
        AppIcon(AppIcon.NEXT)
    }
}

@Composable
internal fun SwitchRow(text: String, on: Boolean, onChange: (Boolean) -> Unit) {
    Separator()
    Row(
        Modifier.fillMaxWidth().toggleable(on, role = Role.Switch, onValueChange = onChange).heightIn(min = 60.dp),
        Arrangement.spacedBy(12.dp), Alignment.CenterVertically,
    ) {
        Text(text, Modifier.weight(1f), fontWeight = FontWeight.Bold)
        AppSwitch(on)
    }
}

@Composable
private fun Block(title: String, content: @Composable ColumnScope.() -> Unit) {
    Separator()
    Column(Modifier.padding(vertical = 16.dp), Arrangement.spacedBy(10.dp)) {
        Text(title, Modifier.semantics { heading() }, fontWeight = FontWeight.Bold)
        content()
    }
}

@Composable
private fun Paragraph(text: String) = Text(text, style = Type.Small)

/** Android remembers the choice and restarts the page. Before version 13 it only offers one language for the whole phone. */
@RequiresApi(33)
@Composable
private fun LanguageRow() {
    val context = LocalContext.current
    val options = listOf(Option("", stringResource(R.string.language_system)), Option("fr", "Français"), Option("en", "English"))
    val chosen = context.locales().applicationLocales.let { if (it.isEmpty) "" else it[0].language }
    Row(Modifier.fillMaxWidth().heightIn(min = 60.dp).padding(vertical = 4.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
        Text(stringResource(R.string.brand_language), Modifier.weight(1f).clearAndSetSemantics {}, fontWeight = FontWeight.Bold)
        DropdownButton(stringResource(R.string.brand_language), options, chosen.takeIf { c -> options.any { it.value == c } } ?: "", {
            context.locales().applicationLocales = LocaleList.forLanguageTags(it)
        })
    }
}

@RequiresApi(33)
private fun Context.locales() = getSystemService(LocaleManager::class.java)
