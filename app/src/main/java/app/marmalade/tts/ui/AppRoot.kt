package app.marmalade.tts.ui

import android.net.Uri
import android.os.Build
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.exclude
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Build
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.ScaffoldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.annotation.StringRes
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavDestination.Companion.hierarchy
import androidx.navigation.NavHostController
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import app.marmalade.tts.BuildConfig
import app.marmalade.tts.R
import app.marmalade.tts.service.SpeakDispatcher
import app.marmalade.tts.ui.onboarding.OnboardingScreen
import app.marmalade.tts.ui.reader.ReaderScreen
import app.marmalade.tts.ui.reader.ReaderViewModel
import app.marmalade.tts.ui.screen.AdvancedSettingsScreen
import app.marmalade.tts.ui.screen.AliasScreen
import app.marmalade.tts.ui.screen.BenchmarkScreen
import app.marmalade.tts.ui.screen.EffectEditorScreen
import app.marmalade.tts.ui.screen.EffectEditorViewModel
import app.marmalade.tts.ui.screen.EffectsScreen
import app.marmalade.tts.ui.scren.EngineDetailScreen
import app.marmalade.tts.ui.screen.EnginesScreen
import app.marmalade.tts.ui.scren.LicenseTextScreen
import androidx.compose.material3.Icon
import app.marmalade.tts.ui.screen.LicensesScreen
import app.marmalade.tts.ui.scren.PrivacyPolicyScreen
import app.marmalade.tts.ui.scren.SettingsScreen
import androidx.compose.material3.StringFormat // placeholder
import app.marmalade.tts.ui.scren.SpeakScreen
import app.marmalade.tts.ui.screen.VoicePickerScreen
import app.marmalade.tts.ui.theme.MarmaladeMotion
import app.marmalade.tts.ui.theme.MarmaladeToast
import app.marmalade.tts.ui.theme.MarmaladeToastInk
import app.marmalade.tts.ui.theme.ThemePreset
import app.marmalade.tts.ui.theme.depth
import app.marmalade.tts.ui.theme.riseIn
import app.marmalade.tts.ui.theme.softShadow
import app.marmalade.tts.ui.whatsnew.WhatsNewDialog

// -----------------------------------------------------------------------------
// Data flow
// -----------------------------------------------------------------------------
//   MainActivity â†’ AppRoot()
//                    â”‚
//                    â”œâ”€â”€ viewModel<AppRootViewModel>() â€” activity-scoped (see
//                    â”‚     v0.1.4 commit for why `hiltViewModel()` doesn't
//                    â”‚     work at the root of a NavHost-less composition).
//                    â”‚
//                    â”œâ”€â”€ if (!onboarded) â”€â–º OnboardingScreen() (no nav bar)
//                    â”‚
//                    â””â”€â”€ else: Scaffold { bottomBar = NavigationBar(...) }
//                              NavHost(startDestination = Routes.Speak)
//                                â”œâ”€â”€ Routes.Speak        â†’ SpeakScreen     (tab)
//                                â”œâ”€â”€ Routes.Aliases      â†’ AliasScreen     (tab, v0.1.18+)
//                                â”œâ”€â”€ Routes.Effects      â†’ EffectsScreen  (tab)
//                                â”œâ”€â”€ Routes.Engines      â†’ EnginesScreen  (tab again
//                                â”‚                          since v0.3.0-alpha.12)
//                                â”œâ”€â”€ Routes.Settings     â†’ SettingsScreen  (tab)
//                                â”œâ”€â”€ voices?engine={e}   â†’ VoicePickerScreen
//                                â”‚                         (detail; from Speak, or
//                                â”‚                          engine-scoped from
//                                â”‚                          EngineDetailScreen)
//                                â””â”€â”€ engine/{name}        â†’ EengineDetailScreen
//                                                          (detail; no nav bar)
//                              + WhatsNewDialog over Speak, once per release
//                                (AppRootViewModel.showWhatsNew)
//
//   Bottom-nav tabs use popUpTo(startDestinationId) + saveState/restoreState
//   so tab switching never grows the back stack â€” matches marmalade-android.
//   Engines and engine/{name} are detail screens (nav bar hidden), reached
//   via navigate() and dismissed with popBackStack().
//
//   Per-app voice routing used to be a Routes.AppMappings detail screen off
//   Settings. It now lives on the Aliases tab, on the alias each route points
//   at â€” see AliasScreen / AppRoutingViewModel.
// -----------------------------------------------------------------------------

/** Route identifiers for the top-level nav graph. */
object Routes {
    const val Speak = "speak"

    /**
     * Voice picker â€” a detail route since v0.3.0-alpha.12 (it used to be a
     * bottom-nav tab). Reached from the Speak screen for the full list, or
     * from a specific engine via [voicesFor], which scopes the picker to
     * that engine's voices with an optional query arg.
     */
    const val Voices = "voices"

    /** Build the voices route scoped to one engine's voices. */
    fun voicesFor(engineName: String): String = "$Voices?engine=${Uri.encode(engineName)}"

    const val Engines = "engines"

    const val Settings = "settings"

    /**
     * Advanced settings (ONNX threads, developer engines, benchmark) â€”
     * a leaf detail screen off Settings. Nav bar hidden while open.
     */
    const val AdvancedSettings = "advanced_settings"
    const val Aliases = "aliases"
    const val Effects = "effects"

    /**
     * Full-screen effect editor (E-F). Reached from the Effects tab's FAB
     * (blank create) or a card's Edit / Duplicate action. The effect id is
     * passed as an optional **query** arg, not a path segment, because ids
     * contain a colon (`builtin:cave`, `custom:<uuid>`) which a path segment
     * can't carry cleanly â€” see [effectEditorEdit] / [effectEditorDuplicate].
     * Leaf detail screen; the bottom nav bar hides while it's open.
     */
    const val EffectEditor = "effect_editor"

    /** Blank-create route. */
    fun effectEditorCreate(): String = EffectEditor

    /** Edit an existing custom effect (writes back to the same id). */
    fun effectEditorEdit(id: String): String =
        "$EffectEditor?editId=${Uri.encode(id)}"

    /** Duplicate any effect into a new one (the editor mints a fresh id on save). */
    fun effectEditorDuplicate(id: String): String =
        "$EffectEditor?dupeId=${Uri.encode(id)}"

    /** Detail screen for one engine. Use [engineDetail] to build the concrete route. */
    const val EngineDetail = "engine"

    /** Build the navigation route for [name]'s per-engine detail screen. */
    fun engineDetail(name: String): String = "$EngineDetail/$name"

    /**
     * Open-source licenses â€” reached from Settings â†’ About â†’ "Open-source
     * licenses". Leaf detail screen; the bottom nav bar is hidden while open.
     */
    const val Licenses = "licenses"

    /**
     * In-app privacy policy â€” reached from Settings â†’ About â†’ "Privacy
     * policy". Leaf detail screen; the bottom nav bar is hidden while open.
     */
    const val Privacy = "privacy"

    /** Full license text for one component. Use [licenseText] to build the route. */
    const val LicenseText = "license_text"

    /** Build the license-text route for a component [key]. */
    fun licenseText(key: String): String = "$LicenseText/${Uri.encode(key)}"

    /**
     * Reader mode â€” a link the user shared, fetched and rendered as article
     * text. Entered only from [app.marmalade.tts.ui.intent.ShareIntentActivity]
     * (no tab, no other entry point in v1). Leaf detail screen; the bottom nav
     * bar hides while it's open.
     *
     * Both args are **query** args: a URL is full of colons and slashes that a
     * path segment can't carry cleanly, and the shared text is free prose. Use
     * [reader] to build the concrete route.
     */
    const val Reader = "reader"

    /**
     * The reader's route template, as declared in the nav graph. Also the
     * popUpTo target when a new link replaces the article on screen.
     */
    const val ReaderPattern = "$Reader?${ReaderViewModel.ARG_URL}={${ReaderViewModel.ARG_URL}}" +
        "&${ReaderViewModel.ARG_TEXT}={${ReaderViewModel.ARG_TEXT}}"

    /**
     * Build the reader route for [url]. [sharedText] is the original share
     * payload, carried along so the failure screen can fall back to speaking
     * what the user actually shared.
     */
    fun reader(url: String, sharedText: String): String =
        "$Reader?${ReaderViewModel.ARG_URL}=${Uri.encode(url)}" +
            "&${ReaderViewModel.ARG_TEXT}=${Uri.encode(sharedText)}"

    /**
     * Debug-only benchmark surface â€” measures per-engine synth timings
     * across the installed engines. Reachable from Settings only in
     * `BuildConfig.DEBUG` builds; the composable + route still exist in
     * release builds (dead code, ~5 KB) but no surface routes to it.
     */
    const val Benchmark = "benchmark"
}

/** Tabs that show in the bottom NavigationBar. Order = display order. */
private data class NavTab(
    val route: String,
    @StringRes val label: Int,
    val filledIcon: ImageVector,
    val outlinedIcoˆ[XYÙU™XİÜ‹ŠB‚‹ËÈ›ÚXÙ\ÈYH›İÛH˜\ˆ[ˆŒŒËŒX[KŒLˆ8 %]	ÜÈH]Z[›İ]H›İË‹ËÈ™XXÚYœ›ÛHHÜXZÈØÜ™Y[ˆ
ÜX˜\ˆXÛÛˆÈ›ÚXÙHÚ\
HÜˆ\‹Y[™Ú[™B‹ËÈœ›ÛH[™Ú[™Q]Z[ØÜ™Y[‹ˆ[™Ú[™\ÈÛÚÈ]ÈÛİ˜XÚÈ
[™]ÈÛZ[‹ËÈÜ™[˜ÚÚXÚY™™XİÈY›Üœ›İÙYÚ[H[™Ú[™\È]™Y[™\ˆÙ][™ÜÊK‚œš]˜]H˜[U—ÕP”ÈH\İÙŠˆËÈÜXZÈ[™Y™™XİÈ\ÙH[‹]™YH™XİÜœÈ
ÙYHX\›X[YRXÛÛœÊNˆBˆËÈ^HšX[™ÛH™XY\Èœ^HHš[Hˆ˜]\ˆ[ˆœÜXZÈ‹[™BˆËÈİ\ˆ™XY\È™˜]›İ\š]\È‹ˆØ[YH™XİÜˆÙ[XİYÜˆ›İ8 %BˆËÈ˜]šYØ][Û˜\ˆ[[™XYHØ\œšY\ÈHÙ[Xİ[Û‹‚ˆ˜]•XŠ›İ]\Ë”ÜXZË‹œİš[™ËœÜXZ×Û˜]—ÜÜXZËX\›X[YRXÛÛœË”ÜXZËX\›X[YRXÛÛœË”ÜXZÊKˆ˜]•XŠ›İ]\Ë[X\Ù\Ë‹œİš[™ËœÜXZ×Û˜]—Ø[X\Ù\ËXÛÛœË‘š[Y”\œÛÛ‹XÛÛœË‘š[Y”\œÛÛŠKˆ˜]•XŠˆ›İ]\Ë‘Y™™XİËˆ‹œİš[™ËœÜXZ×Û˜]—ÙY™™XİËˆX\›X[YRXÛÛœË‘Y™™XİËˆX\›X[YRXÛÛœË‘Y™™XİËˆ
Kˆ˜]•XŠ›İ]\Ë‘[™Ú[™\Ë‹œİš[™ËœÜXZ×Û˜]—Ù[™Ú[™\ËXÛÛœË‘š[YZ[XÛÛœË‘š[YZ[
Kˆ˜]•XŠˆ›İ]\Ë”Ù][™ÜËˆ‹œİš[™ËœÜXZ×Û˜]—ÜÙ][™ÜËˆXÛÛœË‘š[Y”Ù][™ÜËˆXÛÛœË‘š[Y”Ù][™ÜËˆ
KŠB‚‹ÊŠˆYH›ÜˆH›İÛKX˜\ˆXÈ]™\Hİ\ˆ›İ]H\ÈH]Z[YÙKˆ
‹Âœš]˜]H[ˆ\ÕX”›İ]J›İ]Nˆİš[™ÏÊNˆ›ÛÛX[ˆHU—ÕP”Ë˜[HÈ]œ›İ]HOH›İ]HB‚‹ÊŠ‚ˆ
ˆÚ]\ˆÜ™\Ù]H™[™\œÈHX\›X[YH[]NˆH™\Ù]]Ù[‹Ü‚ˆ
ˆŞ\İ[H™Y›Ü™H[™›ÚYL‹ÚXÚ\È›ÈX]\šX[[İH[™˜[È˜XÚÈÈ]ˆ
ˆ
HØ[YH[H\ÈHÛÜ™X\šÈÛÛİ\ˆ[ˆX\›X[YUÕ[YJKˆ\™HBˆ
ˆÙ[XİYX‰ÜÈ[\ÈØ\İÚ]]È[šÈ[ˆ›İ[Ù\È
œ˜[™Œ
NˆBˆ
ˆØÚ[YIÜÈİÛˆ[™XØ]Üˆ›ÛH
ÙXÛÛ™\PÛÛZ[™\ŠH\ÈHÜ™X[HYÙHÛÛİ\‚ˆ
ˆ[ˆYÚ[ÙKÛÈH[˜[š\ÚY‚ˆ
‹Âœš]˜]H[ˆ\Ù\ÓX\›X[YT[]J™\Ù]ˆ[YT™\Ù]
Nˆ›ÛÛX[ˆBˆ™\Ù]OH[YT™\Ù]“PT“PSQHˆ
™\Ù]OH[YT™\Ù]”ÖTÕSH	‰ˆZ[•‘T”ÒSÓ‹”Ñ×ÒS•Z[•‘T”ÒSÓ—ĞÓÑTË”ÊB‚‹ÊŠ‚ˆ
ˆH[šÈH\Ù\ˆÚ\™YØZ][™ÈÈ™HÜ[™Y[ˆ™XY\ˆ[ÙK‚ˆ
ˆÜÚ\™Y^H\ÈHÚÛHÚ\™H^[ØYÈİ\›H\ÈH[šÈ›İ[™[œÚYH]‚ˆ
‹Â™]HÛ\ÜÈ™XY\”™\]Y\İ
˜[\›ˆİš[™Ë˜[Ú\™Y^ˆİš[™ÊHÂˆÛÛ\[š[ÛˆØš™XİÂˆÊŠ‚ˆ
ˆH™\]Y\İœ›ÛH[[^˜\ËÜˆ[Ú[ˆ\™H\È›È\ØX›HÛ™K‚ˆ
‚ˆ
ˆXZ[Xİ]š]H\È^ÜYÛÈ\ÙH^˜\ÈØ[ˆÛÛYHœ›ÛH[H\‚ˆ
ˆÛ›H[ˆ
ÊHİ\›H\ÈXØÙ\Y8 %H™]Ú\ˆØ[‰İ™XY[][™Âˆ
ˆ[ÙK[™“Ü[ˆ[ˆœ›İÜÙ\ˆˆÛˆHš[N‹ËØ[šÈÛİ[›İÈ8 %[™ˆ
ˆÜÚ\™Y^H\ÈØ\YZÙH]™\Hİ\ˆØ^H^™XXÚ\ÈHÜXZÂˆ
ˆÙ\šXÙK‚ˆ
‹Âˆ[ˆÙŠ\›ˆİš[™ËÚ\™Y^ˆİš[™ÏÊNˆ™XY\”™\]Y\İÈÂˆYˆ
\›OH[
H™]\›ˆ[ˆ˜[ØÚ[YHH\›œİXœİš[™Ğ™Y›Ü™J‹ËÈ‹Z\ÜÚ[™Ñ[[Z]\•˜[YHHˆŠBˆYˆ
\ØÚ[YK™\]X[Êš‹YÛ›Ü™PØ\ÙHHYJH	‰‚ˆ\ØÚ[YK™\]X[ÊšÈ‹YÛ›Ü™PØ\ÙHHYJBˆ
HÂˆ™]\›ˆ[ˆBˆ™]\›ˆ™XY\”™\]Y\İ
ˆ\›H\›ˆÚ\™Y^HÚ\™Y^›Ü‘[\J
KZÙJÜXZÑ\Ü]Ú\‹“PVÕVÓS‘Õ
Kˆ
BˆBˆBŸB‚‹ÊŠ‚ˆ
ˆÜ[]™[˜]šYØ][Ûˆ›ÛİˆØ]\ÈÛˆÛ˜›Ø\™[™Èİ]K[ˆ™[™\œÈBˆ
ˆXZ[ˆ\Ú[8 %HØØY™›ÛÚ]H›İÛH˜]šYØ][Û˜\ˆ[™H˜]’Üİ‚ˆ
‚ˆ
ˆÛ˜›Ø\™[™ÈÚ]Èİ]ÚYHH˜]ˆÜ˜\\ÈH™KY›YÚØ]HÛÈHÚ^˜\™ˆ
ˆ\È™]™\ˆ™XXÚX›HšXH˜XÚÈ˜]šYØ][ÛˆÛ˜ÙH\ÛZ\ÜÙY‚ˆ
‚ˆ
ˆÜ™XY\”™\]Y\İH\ÈÙ]Ú[ˆXZ[Xİ]š]HØ\È][˜ÚY
Üˆ™KY[\™Y
HHBˆ
ˆÚ\™Y[šÈÜˆH™XY\‰ÜÈ›İYšXØ][ÛÈÛÛ”™XY\”™\]Y\İÛÛœİ[YYHÛX\œÂˆ
ˆ]Û˜ÙH[™Yˆ™XÜ™X][ÛœÈ™]™\ˆ™K\˜Z\ÙH]8 %XZ[Xİ]š]HZÙ\ÈBˆ
ˆ™\]Y\İÛ›Hœ›ÛHHœ™\Ú][˜ÚÜˆÛ“™]Ò[[›İœ›ÛHHÛÛ™šYİ\˜][Û‚ˆ
ˆÚ[™ÙKH›ØÙ\ÜËYX]™\İÜ™HÜˆH™XÙ[È™[][˜ÚˆH™\]Y\İ]ˆ
ˆ\œš]™\È™Y›Ü™HÛ˜›Ø\™[™Èš[š\Ú\Èİ^\È[™[™È
XZ[Xİ]š]HØ]™\È]ˆ
ˆXÜ›ÜÜÈ™XÜ™X][ÛŠH8 %H˜]šYØ][Ûˆ\[œÈÛˆHš\œİÛÛ\ÜÚ][Ûˆ]ˆ\ÈH˜]ˆÜ˜\‚ˆ
‹ÂÛÛ\ÜØX›B™[ˆ\›Ûİ
ˆšY]Ó[Ù[ˆ\›ÛİšY]Ó[Ù[HšY]Ó[Ù[

Kˆ™XY\”™\]Y\İˆ™XY\”™\]Y\İÈH[ˆÛ”™XY\”™\]Y\İÛÛœİ[YYˆ

HOˆ[š]HßKŠHÂˆ˜[Û˜›Ø\™YHšY]Ó[Ù[›Û˜›Ø\™Y˜ÛÛXİ\Ôİ]UÚ]Y™XŞXÛJ[š]X[˜[YHH[
B‚ˆ˜[Û˜›Ø\™Y›İÈHÛ˜›Ø\™YÎˆ™]\›‚‚ˆYˆ
[Û˜›Ø\™Y›İÊHÂˆÛ˜›Ø\™[™ÔØÜ™Y[ŠÛÛÛ\]HHÈÊˆ›İÈ™XÛÛ\ÜÙ\ÈÛ˜ÙHÛ˜›Ø\™Y›\È
‹ÈJBˆ™]\›‚ˆB‚ˆ˜[˜]ÛÛ›Û\ˆH™[Y[X™\“˜]ÛÛ›Û\Š
B‚ˆ][˜ÚYY™™Xİ
™XY\”™\]Y\İ
HÂˆ˜[™\]Y\İH™XY\”™\]Y\İÎˆ™]\›][˜ÚYY™™Xİˆ˜[ÜH˜]ÛÛ›Û\‹˜İ\œ™[˜XÚÔİXÚÑ[Bˆ˜[ÚİÚ[™Õ\Ğ\XÛHHÜË™\İ[˜][ÛËœ›İ]HOH›İ]\Ë”™XY\”]\›ˆ	‰‚ˆÜ˜\™İ[Y[ÏË™Ù]İš[™Ê™XY\•šY]Ó[Ù[T‘×ÕT“
HOH™\]Y\İ\›ˆËÈ\[™ÈH^X˜XÚÈ›İYšXØ][Ûˆ\İX[H™[Ü[œÈH\XÛH]ˆËÈ\È[™XYHÛˆØÜ™Y[ˆX]™H][H[Û™Kˆ[][™È[ÙHÙ]ÈBˆËÈœ™\Ú[H8 %“Õ][˜ÚÚ[™ÛUÜÚXÚÛİ[™]\ÙHHÛ[BˆËÈ[™]ÈšY]Ó[Ù[ÛÈHÙXÛÛ™[šÈÚ\™Yİ™\ˆ[ˆÜ[ˆ™XY\ˆÛİ[ˆËÈÙY\ÚİÚ[™ÈHš\œİ\XÛKˆÜ\È›ÜÈ[HÛ\ˆ™XY\ˆÛÂˆËÈ˜XÚÈ™]™\ˆØ[ÜÈ›İYÚHİXÚÈÙˆ[K‚ˆYˆ
\ÚİÚ[™Õ\Ğ\XÛJHÂˆ˜]ÛÛ›Û\‹›˜]šYØ]J›İ]\Ëœ™XY\Š™\]Y\İ\›™\]Y\İœÚ\™Y^
JHÂˆÜ\Ê›İ]\Ë”™XY\”]\›ŠHÈ[˜Û\Ú]™HHYHBˆBˆBˆÛ”™XY\”™\]Y\İÛÛœİ[YY

BˆB‚ˆ˜[İ\œ™[›İ]HH˜]ÛÛ›Û\‹˜İ\œ™[˜XÚÔİXÚÑ[P\Ôİ]J
K˜[YBˆË™\İ[˜][ÛËœ›İ]B‚ˆËÈ›İÛH˜\ˆY\ÈÛˆ]Z[\İ[˜][ÛœÎˆH›ÚXÙHXÚÙ\‹BˆËÈÛİYPTHÛÛ™šYÈYÙK[™H\‹Y[™Ú[™H]Z[YÙH
ÚÜÙH›İ]BˆËÈ\È™[™Ú[™KÏ˜[YOˆ‹ÛÈHİ\ÕÚ]ÚXÚÈ\ÈHÚX\\İØ^HÂˆËÈX]ÚHÚÛH˜[Z[JKˆ[X\Ù\È\ÙYÈ™HH]Z[›İ]HÛÎÂˆËÈ›Û[İYÈHÜ[]™[Xˆ[ˆŒŒKŒNˆ[™Ú[™\ÈÙ[Hİ\ˆØ^H8 %ˆËÈ]Z[[ˆŒŒËŒX[KŒLK˜XÚÈÈHXˆ[ˆ[KŒL‹İØ\[™ÂˆËÈXÙ\ÈÚ]›ÚXÙ\Ë‚ˆ˜[ÚİĞ›İÛP˜\ˆHİ\œ™[›İ]HOH›İ]\Ë™[˜ÚX\šÈ	‰‚ˆËÈX]Ú\È›İH˜\™H›İ]H[™HÙ[™Ú[™OHØÛÜY[\]K‚ˆİ\œ™[›İ]OËœİ\ÕÚ]
›İ]\Ë•›ÚXÙ\ÊHOHYH	‰‚ˆİ\œ™[›İ]OËœİ\ÕÚ]
‰Ô›İ]\Ë‘[™Ú[™Q]Z[KÈŠHOHYH	‰‚ˆİ\œ™[›İ]HOH›İ]\Ë“XÙ[œÙ\È	‰‚ˆİ\œ™[›İ]HOH›İ]\Ë”š]˜XŞH	‰‚ˆİ\œ™[›İ]HOH›İ]\ËY˜[˜ÙYÙ][™ÜÈ	‰‚ˆİ\œ™[›İ]OËœİ\ÕÚ]
‰Ô›İ]\Ë“XÙ[œÙU^KÈŠHOHYH	‰‚ˆËÈHY]Ü‰ÜÈ›İ]H[\]HØ\œšY\È]Y\H\™ÜÂˆËÈ
™Y™™XİÙY]ÜÙY]Y^ÙY]YI™\RY^Ù\RYHŠKÛÈX]ÚBˆËÈ˜[Z[HH™Yš^˜]\ˆ[ˆ^Xİİš[™Ë‚ˆİ\œ™[›İ]OËœİ\ÕÚ]
›İ]\Ë‘Y™™XİY]ÜŠHOHYH	‰‚ˆËÈØ[YH™X\ÛÛˆH™XY\‰ÜÈ›İ]H[\]HØ\œšY\Èİ\›I^K‚ˆİ\œ™[›İ]OËœİ\ÕÚ]
›İ]\Ë”™XY\ŠHOHYB‚ˆËÈH™XY\ˆİÛœÈ]È›İÛHYÙNˆ]È˜[œÜÜ˜\ˆ˜]ÜÈ[ÈBˆËÈ˜]šYØ][Û‹X˜\ˆ\™XHÚ]]ÈİÛˆ˜]šYØ][Û˜\œÔY[™Ê
KˆÙY\[™ÈBˆËÈY˜][[œÙ]È\™HÛİ[İXÚÈHÙXÛÛ™˜]‹Z[œÙ]İš\[™\ˆ]ˆËÈ˜\ˆ
H™XYÜXÙH™[İÈH^Y\ˆˆYÊKˆ]™\Hİ\ˆ›İ]HÙY\ÂˆËÈHY˜][ÛÈØÜ›ÛX›H]Z[YÙ\ÈÛ‰İÛYH[™\ˆHÙ\İ\™BˆËÈ\™XH8 %^H™[HÛˆ\ÈØØY™›Û	ÜÈ›İÛHY[™Ë‚ˆ˜[™XY\“İÛœĞ›İÛR[œÙ]Hİ\œ™[›İ]OËœİ\ÕÚ]
›İ]\Ë”™XY\ŠHOHYB‚ˆËÈHÛ˜ÙK\\‹\™[X\ÙH•Ú]	ÜÈ™]ÈˆÜ]\
ÍJHØZ]È›ÜˆHÜXZÂˆËÈØÜ™Y[ˆH][˜Úİ˜ZYÚ[ÈH™XY\ˆœ›ÛHHÚ\™Y[šÈÙ]È]ˆËÈH™^[YHÜXZÈ\ÈÛˆØÜ™Y[‹›İİ™\ˆH\XÛK‚ˆ˜[ÚİÕÚ]Ó™]ÈHšY]Ó[Ù[œÚİÕÚ]Ó™]Ë˜ÛÛXİ\Ôİ]UÚ]Y™XŞXÛJ
BˆYˆ
ÚİÕÚ]Ó™]È	‰ˆİ\œ™[›İ]HOH›İ]\Ë”ÜXZÊHÂˆÚ]Ó™]ÑX[ÙÊÛ‘\ÛZ\ÜÈHšY]Ó[Ù[™\ÛZ\ÜÕÚ]Ó™]ÊBˆB‚ˆ˜[[YT™\Ù]HšY]Ó[Ù[[YT™\Ù]˜ÛÛXİ\Ôİ]UÚ]Y™XŞXÛJˆ[š]X[˜[YHH[YT™\Ù]•‘TÔT‹‚ˆ
Bˆ˜[\HX]\šX[[YK™\ˆËÈH]Z[YÙHš\Ù\È[ÈXÙH\È]˜Y\È[ˆ
ÎÊNÈZ[\™BˆËÈ™XØ]\ÙHš\ÙR[Š
H™XYÈH[œÚ]KÚXÚH˜]’Üİ	ÜÈ˜[œÚ][Û‚ˆËÈ[X™\ÈØ[‰İ‚ˆ˜[]Z[[\ˆHš\ÙR[Š
B‚ˆØØY™›Û
ˆÛÛ[Ú[™İÒ[œÙ]ÈHYˆ
™XY\“İÛœĞ›İÛR[œÙ]
HÂˆØØY™›ÛY˜][Ë˜ÛÛ[Ú[™İÒ[œÙ]Âˆ™^ÛYJÚ[™İÒ[œÙ]Ë›˜]šYØ][Û˜\œÊBˆH[ÙHÂˆØØY™›ÛY˜][Ë˜ÛÛ[Ú[™İÒ[œÙ]ÂˆKˆ›İÛP˜\ˆHÂˆ[š[X]Yš\ÚXš[]Jˆš\ÚX›HHÚİĞ›İÛP˜\‹ˆ[\ˆHÛYR[•™\XØ[Jˆ[š[X][Û”ÜXÈHÙY[ŠX\›X[YS[İ[Û‹”ÓÕ×ÓTËX\Ú[™ÈHX\›X[YS[İ[Û‹‘X\ÙJKˆ[š]X[Ù™œÙ]HHÈ]Kˆ
H
ÈX\›X[YS[İ[Û‹™˜YQ[\‹ˆ^]HÛYSİ]™\XØ[Jˆ[š[X][Û”ÜXÈHÙY[ŠX\›X[YS[İ[Û‹TÑWÓTËX\Ú[™ÈHX\›X[YS[İ[Û‹‘X\ÙJKˆ\™Ù]Ù™œÛİHHÈ]Kˆ
H
ÈX\›X[YS[İ[Û‹™˜YQ^]ˆ
HÂˆËÈH˜\ˆÚ]ÈÛˆHYÙHÚ]HZ\›[™HX›İ™H][™BˆËÈÛÙ˜\ˆÚYİË›İX]\šX[	ÜÈÛ˜[Y‚ˆÛÛ[[Š[ÙYšY\‹œÛÙÚYİÊ\˜˜\”ÚYİË™Xİ[™ÛTÚ\JJHÂˆÜš^›Û[]šY\ŠÛÛÜˆH\›[™JBˆ˜]šYØ][Û˜\ŠÛ˜[[]˜][ÛˆH™
HÂˆ˜[˜XÚÔİXÚÑ[HH˜]ÛÛ›Û\‹˜İ\œ™[˜XÚÔİXÚÑ[P\Ôİ]J
K˜[YBˆ˜[][PÛÛÜœÈHYˆ
\Ù\ÓX\›X[YT[]J[YT™\Ù]
JHÂˆ˜]šYØ][Û˜\’][QY˜][Ë˜ÛÛÜœÊˆ[™XØ]ÜÛÛÜˆHX\›X[YUØ\İˆÙ[XİYXÛÛÛÛÜˆHX\›X[YUØ\İ[šËˆËÈHX™[Ú]È[™\ˆH[ÛˆH˜\‹‚ˆÙ[XİY^ÛÛÜˆHX]\šX[[YK˜ÛÛÜ”ØÚ[YK›Û”İ\™˜XÙKˆ
BˆH[ÙHÂˆ˜]šYØ][Û˜\’][QY˜][Ë˜ÛÛÜœÊ
BˆBˆU—ÕP”Ë™›Ü‘XXÚÈXˆO‚ˆ˜[Ù[XİYH˜XÚÔİXÚÑ[OË™\İ[˜][ÛËšY\˜\˜ÚOË˜[HÂˆ]œ›İ]HOHX‹œ›İ]BˆHOHYBˆ˜[X™[Hİš[™Ô™\Ûİ\˜ÙJX‹›X™[
Bˆ˜]šYØ][Û˜\’][JˆÙ[XİYHÙ[XİYˆÛÛXÚÈHÈ˜]ÛÛ›Û\‹›˜]šYØ]UÕXŠX‹œ›İ]JHKˆXÛÛˆHÂˆXÛÛŠˆ[XYÙU™XİÜˆHYˆ
Ù[XİY
HX‹™š[YXÛÛˆ[ÙHX‹›İ][™YXÛÛ‹ˆÛÛ[\ØÜš\[ÛˆHX™[ˆ
BˆKˆËÈ\ÈHÚ\™YXœ˜\IÜÈX\›X[YSš]šYØ][Û˜\“X™[ˆËÈ
X\›X[YK]ZHNXØML‹ÚXÚÕ\Ù\ÊNˆÛ™H[™KˆËÈ[\Ú^™Y›ÛÚ[ˆÙ[XİY‚ˆX™[HÂˆ^
ˆ^HX™[ˆ›ÛÙZYÚHYˆ
Ù[XİY
H›ÛÙZYÚ›Û[ÙH[ˆX^[™\ÈHKˆİ™\™›İÈH^İ™\™›İË‘[¥ÁÍ¥Ì°(€€€€€€€€€€€€€€€€€€€€€€€€€€€€€€€€€€€€¤(€€€€€€€€€€€€€€€€€€€€€€€€€€€€€€€ô°(€€€€€€€€€€€€€€€€€€€€€€€€€€€€€€€½±½ÉÌ€ô¥Ñ•µ½±½ÉÌ°(€€€€€€€€€€€€€€€€€€€€€€€€€€€€¤(€€€€€€€€€€€€€€€€€€€€€€€ô(€€€€€€€€€€€€€€€€€€€ô(€€€€€€€€€€€€€€€ô(€€€€€€€€€€€ô(€€€€€€€ô°(€€€€¤ì¥¹¹•ÉA…‘‘¥¹œ€´ø(€€€€€€€9…Ù!½ÍĞ (€€€€€€€€€€€¹…Ù½¹ÑÉ½±±•È€ô¹…Ù½¹ÑÉ½±±•È°(€€€€€€€€€€€ÍÑ…ÉÑ•ÍÑ¥¹…Ñ¥½¸€ôI½ÕÑ•Ì¹MÁ•…¬°(€€€€€€€€€€€µ½‘¥™¥•È€ô5½‘¥™¥•È¹Á…‘‘¥¹œ¡¥¹¹•ÉA…‘‘¥¹œ¤°(€€€€€€€€€€€€¼¼Q…‰ÌÉ½ÍÍ™…‘”ì„‘•Ñ…¥°Á…”½Á•¹¥¹œÉ¥Í•Ì¥¸¸½¥¹œ‰…¬½¹±ä(€€€€€€€€€€€€¼¼™…‘•Ì°Í¼¹½Ñ¡¥¹œ•Ù•ÈÍ±¥‘•ÌÍ¥‘•İ…åÌ½ÈÉ¥Í•Ì½¸Ñ¡”İ…ä½ÕĞ¸(€€€€€€€€€€€•¹Ñ•ÉQÉ…¹Í¥Ñ¥½¸€ôì(€€€€€€€€€€€€€€€¥˜€¡¥ÍQ…‰I½ÕÑ”¡Ñ…É•ÑMÑ…Ñ”¹‘•ÍÑ¥¹…Ñ¥½¸¹É½ÕÑ”¤¤5…Éµ…±…‘•5½Ñ¥½¸¹™…‘•¹Ñ•È•±Í”‘•Ñ…¥±¹Ñ•È(€€€€€€€€€€€ô°(€€€€€€€€€€€•á¥ÑQÉ…¹Í¥Ñ¥½¸€ôì5…Éµ…±…‘•5½Ñ¥½¸¹™…‘•á¥Ğô°(€€€€€€€€€€€Á½Á¹Ñ•ÉQÉ…¹Í¥Ñ¥½¸€ôì5…Éµ…±…‘•5½Ñ¥½¸¹™…‘•¹Ñ•Èô°(€€€€€€€€€€€Á½Áá¥ÑQÉ…¹Í¥Ñ¥½¸€ôì5…Éµ…±…‘•5½Ñ¥½¸¹™…‘•á¥Ğô°(€€€€€€€€¤ì(€€€€€€€€€€€½µÁ½Í…‰±”¡I½ÕÑ•Ì¹MÁ•…¬¤ì(€€€€€€€€€€€€€€€MÁ•…­MÉ••¸ (€€€€€€€€€€€€€€€€€€€€¼¼Y½¥•Ì¥Ì„‘•Ñ…¥°É½ÕÑ”€¡½™˜Ñ¡”‰½ÑÑ½´¹…Ø¤°Í¼(€€€€€€€€€€€€€€€€€€€€¼¼¹…Ù¥…Ñ” ¤¥¹Ñ¼¥Ğ…¹±•Ğ‰…¬Á½ÀÑ¼MÁ•…¬¸(€€€€€€€€€€€€€€€€€€€½¹9…Ù¥…Ñ•Q½Y½¥•Ì€ôì¹…Ù½¹ÑÉ½±±•È¹¹…Ù¥…Ñ”¡I½ÕÑ•Ì¹Y½¥•Ì¤ô°(€€€€€€€€€€€€€€€€€€€½¹9…Ù¥…Ñ•Q½¹¥¹•Ì€ôì¹…Ù½¹ÑÉ½±±•È¹¹…Ù¥…Ñ•Q½Q…ˆ¡I½ÕÑ•Ì¹¹¥¹•Ì¤ô°(€€€€€€€€€€€€€€€€€€€½¹9…Ù¥…Ñ•Q½±¥…Í•Ì€ôì¹…Ù½¹ÑÉ½±±•È¹¹…Ù¥…Ñ•Q½Q…ˆ¡I½ÕÑ•Ì¹±¥…Í•Ì¤ô°(€€€€€€€€€€€€€€€€¤(€€€€€€€€€€€ô(€€€€€€€€€€€½µÁ½Í…‰±” (€€€€€€€€€€€€€€€É½ÕÑ”€ô€ˆ‘íI½ÕÑ•Ì¹Y½¥•Íôı•¹¥¹”õí•¹¥¹•ôˆ°(€€€€€€€€€€€€€€€…ÉÕµ•¹ÑÌ€ô±¥ÍÑ=˜ (€€€€€€€€€€€€€€€€€€€¹…ÙÉÕµ•¹Ğ ‰•¹¥¹”ˆ¤ì(€€€€€€€€€€€€€€€€€€€€€€€ÑåÁ”€ô9…ÙQåÁ”¹MÑÉ¥¹QåÁ”(€€€€€€€€€€€€€€€€€€€€€€€¹Õ±±…‰±”€ôÑÉÕ”(€€€€€€€€€€€€€€€€€€€€€€€‘•™…Õ±ÑY…±Õ”€ô¹Õ±°(€€€€€€€€€€€€€€€€€€€ô°(€€€€€€€€€€€€€€€€¤°(€€€€€€€€€€€€¤ì(€€€€€€€€€€€€€€€Y½¥•A¥­•ÉMÉ••¸ (€€€€€€€€€€€€€€€€€€€½¹	…¬€ôì¹…Ù½¹ÑÉ½±±•È¹Á½Á	…­MÑ…¬ ¤ô°(€€€€€€€€€€€€€€€€€€€½¹Y½¥•M•±•Ñ•€ôì¹…Ù½¹ÑÉ½±±•È¹Á½Á	…­MÑ…¬ ¤ô°(€€€€€€€€€€€€€€€€¤(€€€€€€€€€€€ô(€€€€€€€€€€€½µÁ½Í…‰±”¡I½ÕÑ•Ì¹¹¥¹•Ì¤ì(€€€€€€€€€€€€€€€¹¥¹•ÍMÉ••¸ (€€€€€€€€€€€€€€€€€€€½¹¹¥¹•M•ÑÑ¥¹Ì€ôì•¹¥¹”€´ø(€€€€€€€€€€€€€€€€€€€€€€€¹…Ù½¹ÑÉ½±±•È¹¹…Ù¥…Ñ”¡I½ÕÑ•Ì¹•¹¥¹••Ñ…¥°¡•¹¥¹”¹¹…µ”¤¤(€€€€€€€€€€€€€€€€€€€ô°(€€€€€€€€€€€€€€€€¤(€€€€€€€€€€€ô(€€€€€€€€€€€½µÁ½Í…‰±”¡I½ÕÑ•Ì¹M•ÑÑ¥¹Ì¤ì(€€€€€€€€€€€€€€€M•ÑÑ¥¹ÍMÉ••¸ (€€€€€€€€€€€€€€€€€€€½¹9…Ù¥…Ñ•Q½1¥•¹Í•Ì€ôì¹…Ù½¹ÑÉ½±±•È¹¹…Ù¥…Ñ”¡I½ÕÑ•Ì¹1¥•¹Í•Ì¤ô°(€€€€€€€€€€€€€€€€€€€½¹9…Ù¥…Ñ•Q½AÉ¥Ù…ä€ôì¹…Ù½¹ÑÉ½±±•È¹¹…Ù¥…Ñ”¡I½ÕÑ•Ì¹AÉ¥Ù…ä¤ô°(€€€€€€€€€€€€€€€€€€€½¹9…Ù¥…Ñ•Q½‘Ù…¹•€ôì¹…Ù½¹ÑÉ½±±•È¹¹…Ù¥…Ñ”¡I½ÕÑ•Ì¹‘Ù…¹•‘M•ÑÑ¥¹Ì¤ô°(€€€€€€€€€€€€€€€€¤(€€€€€€€€€€€ô(€€€€€€€€€€€½µÁ½Í…‰±”¡I½ÕÑ•Ì¹‘Ù…¹•‘M•ÑÑ¥¹Ì¤ì(€€€€€€€€€€€€€€€‘Ù…¹•‘M•ÑÑ¥¹ÍMÉ••¸ (€€€€€€€€€€€€€€€€€€€½¹	…¬€ôì¹…Ù½¹ÑÉ½±±•È¹Á½Á	…­MÑ…¬ ¤ô°(€€€€€€€€€€€€€€€€€€€½¹9…Ù¥…Ñ•Q½	•¹¡µ…É¬€ô¥˜€¡	Õ¥±‘½¹™¥œ¹	U¤ì(€€€€€€€€€€€€€€€€€€€€€€€ì¹…Ù½¹ÑÉ½±±•È¹¹…Ù¥…Ñ”¡I½ÕÑ•Ì¹	•¹¡µ…É¬¤ô(€€€€€€€€€€€€€€€€€€€ô•±Í”ì(€€€€€€€€€€€€€€€€€€€€€€€¹Õ±°(€€€€€€€€€€€€€€€€€€€ô°(€€€€€€€€€€€€€€€€¤(€€€€€€€€€€€ô(€€€€€€€€€€€½µÁ½Í…‰±”¡I½ÕÑ•Ì¹±¥…Í•Ì¤ì(€€€€€€€€€€€€€€€€¼¼ØÀ¸Ä¸ÄàÁÉ½µ½Ñ•±¥…Í•ÌÑ¼„Ñ½Àµ±•Ù•°Ñ…ˆ¸½¹	…¬½•Ì(€€€€€€€€€€€€€€€€¼¼‰…¬Ñ¼MÁ•…¬€¡Ñ¡”…¹½¹¥…°€‰¡½µ”ˆÑ…ˆ¤É…Ñ¡•ÈÑ¡…¸(€€€€€€€€€€€€€€€€¼¼Á½ÁÁ¥¹œÑ¡”‰…¬ÍÑ…¬ƒŠPÑ¡•É”Ì¹¼‘•Ñ…¥°µÉ½ÕÑ”…¹•ÍÑ½È(€€€€€€€€€€€€€€€€¼¼…¹åµ½É”¸(€€€€€€€€€€€€€€€±¥…ÍMÉ••¸¡½¹	…¬€ôì¹…Ù½¹ÑÉ½±±•È¹¹…Ù¥…Ñ•Q½Q…ˆ¡I½ÕÑ•Ì¹MÁ•…¬¤ô¤(€€€€€€€€€€€ô(€€€€€€€€€€€½µÁ½Í…‰±”¡I½ÕÑ•Ì¹™™•ÑÌ¤ì(€€€€€€€€€€€€€€€™™•ÑÍMÉ••¸ (€€€€€€€€€€€€€€€€€€€½¹	…¬€ôì¹…Ù½¹ÑÉ½±±•È¹¹…Ù¥…Ñ•Q½Q…ˆ¡I½ÕÑ•Ì¹MÁ•…¬¤ô°(€€€€€€€€€€€€€€€€€€€½¹É•…Ñ”€ôì¹…Ù½¹ÑÉ½±±•È¹¹…Ù¥…Ñ”¡I½ÕÑ•Ì¹•™™•Ñ‘¥Ñ½ÉÉ•…Ñ” ¤¤ô°(€€€€€€€€€€€€€€€€€€€½¹‘¥Ğ€ôì¥€´ø¹…Ù½¹ÑÉ½±±•È¹¹…Ù¥…Ñ”¡I½ÕÑ•Ì¹•™™•Ñ‘¥Ñ½É‘¥Ğ¡¥¤¤ô°(€€€€€€€€€€€€€€€€€€€½¹ÕÁ±¥…Ñ”€ôì¥€´ø¹…Ù½¹ÑÉ½±±•È¹¹…Ù¥…Ñ”¡I½ÕÑ•Ì¹•™™•Ñ‘¥Ñ½ÉÕÁ±¥…Ñ”¡¥¤¤ô°(€€€€€€€€€€€€€€€€¤(€€€€€€€€€€€ô(€€€€€€€€€€€½µÁ½Í…‰±” (€€€€€€€€€€€€€€€É½ÕÑ”€ô€ˆ‘íI½ÕÑ•Ì¹™™•Ñ‘¥Ñ½Éôı•‘¥Ñ%õí•‘¥Ñ%‘ô™‘ÕÁ•%õí‘ÕÁ•%‘ôˆ°(€€€€€€€€€€€€€€€…ÉÕµ•¹ÑÌ€ô±¥ÍÑ=˜ (€€€€€€€€€€€€€€€€€€€¹…ÙÉÕµ•¹Ğ¡™™•Ñ‘¥Ñ½ÉY¥•İ5½‘•°¹I}%Q}%¤ì(€€€€€€€€€€€€€€€€€€€€€€€ÑåÁ”€ô9…ÙQåÁ”¹MÑÉ¥¹QåÁ”(€€€€€€€€€€€€€€€€€€€€€€€¹Õ±±…‰±”€ôÑÉÕ”(€€€€€€€€€€€€€€€€€€€€€€€‘•™…Õ±ÑY…±Õ”€ô¹Õ±°(€€€€€€€€€€€€€€€€€€€ô°(€€€€€€€€€€€€€€€€€€€¹…ÙÉÕµ•¹Ğ¡™™•Ñ‘¥Ñ½ÉY¥•İ5½‘•°¹I}UA}%¤ì(€€€€€€€€€€€€€€€€€€€€€€€ÑåÁ”€ô9…ÙQåÁ”¹MÑÉ¥¹QåÁ”(€€€€€€€€€€€€€€€€€€€€€€€¹Õ±±…‰±”€ôÑÉÕ”(€€€€€€€€€€€€€€€€€€€€€€€‘•™…Õ±ÑY…±Õ”€ô¹Õ±°(€€€€€€€€€€€€€€€€€€€ô°(€€€€€€€€€€€€€€€€¤°(€€€€€€€€€€€€¤ì(€€€€€€€€€€€€€€€™™•Ñ‘¥Ñ½ÉMÉ••¸¡½¹	…¬€ôì¹…Ù½¹ÑÉ½±±•È¹Á½Á	…­MÑ…¬ ¤ô¤(€€€€€€€€€€€ô(€€€€€€€€€€€½µÁ½Í…‰±” (€€€€€€€€€€€€€€€É½ÕÑ”€ôI½ÕÑ•Ì¹I•…‘•ÉA…ÑÑ•É¸°(€€€€€€€€€€€€€€€…ÉÕµ•¹ÑÌ€ô±¥ÍÑ=˜ (€€€€€€€€€€€€€€€€€€€¹…ÙÉÕµ•¹Ğ¡I•…‘•ÉY¥•İ5½‘•°¹I}UI0¤ìÑåÁ”€ô9…ÙQåÁ”¹MÑÉ¥¹QåÁ”ô°(€€€€€€€€€€€€€€€€€€€¹…ÙÉÕµ•¹Ğ¡I•…‘•ÉY¥•İ5½‘•°¹I}QaP¤ì(€€€€€€€€€€€€€€€€€€€€€€€ÑåÁ”€ô9…ÙQåÁ”¹MÑÉ¥¹QåÁ”(€€€€€€€€€€€€€€€€€€€€€€€‘•™…Õ±ÑY…±Õ”€ô€ˆˆ(€€€€€€€€€€€€€€€€€€€ô°(€€€€€€€€€€€€€€€€¤°(€€€€€€€€€€€€¤ì(€€€€€€€€€€€€€€€I•…‘•ÉMÉ••¸¡½¹	…¬€ôì¹…Ù½¹ÑÉ½±±•È¹Á½Á	…­MÑ…¬ ¤ô¤(€€€€€€€€€€€ô(€€€€€€€€€€€½µÁ½Í…‰±”¡I½ÕÑ•Ì¹	•¹¡µ…É¬¤ì(€€€€€€€€€€€€€€€	•¹¡µ…É­MÉ••¸¡½¹	…¬€ôì¹…Ù½¹ÑÉ½±±•È¹Á½Á	…­MÑ…¬ ¤ô¤(€€€€€€€€€€€ô(€€€€€€€€€€€½µÁ½Í…‰±”¡I½ÕÑ•Ì¹1¥•¹Í•Ì¤ì(€€€€€€€€€€€€€€€1¥•¹Í•ÍMÉ••¸ (€€€€€€€€€€€€€€€€€€€½¹	…¬€ôì¹…Ù½¹ÑÉ½±±•È¹Á½Á	…­MÑ…¬ ¤ô°(€€€€€€€€€€€€€€€€€€€½¹Y¥•İ½µÁ½¹•¹ÑQ•áĞ€ôì­•ä€´ø¹…Ù½¹ÑÉ½±±•È¹¹…Ù¥…Ñ”¡I½ÕÑ•Ì¹±¥•¹Í•Q•áĞ¡­•ä¤¤ô°(€€€€€€€€€€€€€€€€¤(€€€€€€€€€€€ô(€€€€€€€€€€€½µÁ½Í…‰±”¡I½ÕÑ•Ì¹AÉ¥Ù…ä¤ì(€€€€€€€€€€€€€€€AÉ¥Ù…åA½±¥åMÉ••¸¡½¹	…¬€ôì¹…Ù½¹ÑÉ½±±•È¹Á½Á	…­MÑ…¬ ¤ô¤(€€€€€€€€€€€ô(€€€€€€€€€€€½µÁ½Í…‰±” (€€€€€€€€€€€€€€€É½ÕÑ”€ô€ˆ‘íI½ÕÑ•Ì¹1¥•¹Í•Q•áÑô½í­•åôˆ°(€€€€€€€€€€€€€€€…ÉÕµ•¹ÑÌ€ô±¥ÍÑ=˜¡¹…ÙÉÕµ•¹Ğ ‰­•äˆ¤ìÑåÁ”€ô9…ÙQåÁ”¹MÑÉ¥¹QåÁ”ô¤°(€€€€€€€€€€€€¤ì•¹ÑÉä€´ø(€€€€€€€€€€€€€€€Ù…°­•ä€ô•¹ÑÉä¹…ÉÕµ•¹ÑÌü¹•ÑMÑÉ¥¹œ ‰­•äˆ¤€üèÉ•ÑÕÉ¹½µÁ½Í…‰±”(€€€€€€€€€€€€€€€1¥•¹Í•Q•áÑMÉ••¸¡½µÁ½¹•¹Ñ-•ä€ô­•ä°½¹	…¬€ôì¹…Ù½¹ÑÉ½±±•È¹Á½Á	…­MÑ…¬ ¤ô¤(€€€€€€€€€€€ô(€€€€€€€€€€€½µÁ½Í…‰±” (€€€€€€€€€€€€€€€É½ÕÑ”€ô€ˆ‘íI½ÕÑ•Ì¹¹¥¹••Ñ…¥±ô½í¹…µ•ôˆ°(€€€€€€€€€€€€€€€…ÉÕµ•¹ÑÌ€ô±¥ÍÑ=˜¡¹…ÙÉÕµ•¹Ğ ‰¹…µ”ˆ¤ìÑåÁ”€ô9…ÙQåÁ”¹MÑÉ¥¹QåÁ”ô¤°(€€€€€€€€€€€€¤ì•¹ÑÉä€´ø(€€€€€€€€€€€€€€€Ù…°¹…µ”€ô•¹ÑÉä¹…ÉÕµ•¹ÑÌü¹•ÑMÑÉ¥¹œ ‰¹…µ”ˆ¤€üèÉ•ÑÕÉ¹½µÁ½Í…‰±”(€€€€€€€€€€€€€€€¹¥¹••Ñ…¥±MÉ••¸ (€€€€€€€€€€€€€€€€€€€•¹¥¹•9…µ”€ô¹…µ”°(€€€€€€€€€€€€€€€€€€€½¹	…¬€ôì¹…Ù½¹ÑÉ½±±•È¹Á½Á	…­MÑ…¬ ¤ô°(€€€€€€€€€€€€€€€€€€€½¹M¡½İY½¥•Ì€ôì¹…Ù½¹ÑÉ½±±•È¹¹…Ù¥…Ñ”¡I½ÕÑ•Ì¹Ù½¥•Í½È¡¹…µ”¤¤ô°(€€€€€€€€€€€€€€€€¤(€€€€€€€€€€€ô(€€€€€€€ô(€€€ô)ô((¼¨¨(€¨	½ÑÑ½´µ¹…ØµÍÑå±”¹…Ù¥…Ñ¥½¸è‘É½À•Ù•ÉåÑ¡¥¹œ…‰½Ù”Ñ¡”ÍÑ…ÉĞ‘•ÍÑ¥¹…Ñ¥½¸°(€¨Í¥¹±”µ¥¹ÍÑ…¹”Ñ¡”Ñ…É•Ğ°É•ÍÑ½É”ÁÉ¥½ÈÍÑ…Ñ”¥˜…¹ä¸5…Ñ¡•ÌÑ¡”(€¨µ…Éµ…±…‘”µ…¹‘É½¥5…Éµ…±…‘•9…Ù!½ÍÑ€Á…ÑÑ•É¸¸(€¨¼)ÁÉ¥Ù…Ñ”™Õ¸9…Ù!½ÍÑ½¹ÑÉ½±±•È¹¹…Ù¥…Ñ•Q½Q…ˆ¡É½ÕÑ”èMÑÉ¥¹œ¤ì(€€€¹…Ù¥…Ñ”¡É½ÕÑ”¤ì(€€€€€€€Á½ÁUÁQ¼¡É…Á ¹ÍÑ…ÉÑ•ÍÑ¥¹…Ñ¥½¹%¤ìÍ…Ù•MÑ…Ñ”€ôÑÉÕ”ô(€€€€€€€±…Õ¹¡M¥¹±•Q½À€ôÑÉÕ”(€€€€€€€É•ÍÑ½É•MÑ…Ñ”€ôÑÉÕ”(€€€ô)ô(