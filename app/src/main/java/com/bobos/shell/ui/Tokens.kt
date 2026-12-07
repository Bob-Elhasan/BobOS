package com.bobos.shell.ui

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.PI
import kotlin.math.pow

/**
 * Bob OS design tokens. Every surface (home, settings, panels, dock, keyboard,
 * overview) takes its spacing, corners, type, sizes and motion from here, so
 * the whole system reads as one product. Colors come from [BobTheme].
 *
 * Rule: no literal dp, sp, radius or color in feature code. If a value is
 * missing, add a token here first.
 */
object Bob {

    /** 4dp grid. */
    object Space {
        val xxs = 2.dp
        val xs = 4.dp
        val sm = 8.dp
        val md = 12.dp
        val lg = 16.dp
        val xl = 24.dp
        val xxl = 32.dp
        val xxxl = 48.dp
    }

    /** Material 3 shape scale. The same numbers as floats, in dp, for classic Views. */
    object Radius {
        const val XS = 4f
        const val SM = 8f
        const val MD = 12f
        const val LG = 16f
        const val XL = 28f

        val xs = XS.dp
        val sm = SM.dp
        val md = MD.dp
        val lg = LG.dp
        val xl = XL.dp
    }

    object Shape {
        /** Chips, key caps, small thumbnails. */
        val xs = RoundedCornerShape(Radius.xs)
        /** Buttons inside rows, list selection, text fields. */
        val sm = RoundedCornerShape(Radius.sm)
        /** Cards, tiles, app icons' plates. */
        val md = RoundedCornerShape(Radius.md)
        /** Grouped lists, window previews. */
        val lg = RoundedCornerShape(Radius.lg)
        /** Floating surfaces: panels, sheets, dock, dialogs. */
        val xl = RoundedCornerShape(Radius.xl)

        val material = Shapes(extraSmall = xs, small = sm, medium = md, large = lg, extraLarge = xl)
    }

    /** Sizes that repeat across surfaces. */
    object Size {
        /** Smallest thing a finger or pencil should have to hit. */
        val touch = 48.dp
        val icon = 24.dp
        val iconSmall = 20.dp
        val iconLarge = 32.dp
        /** App icons: lists and bar, grids, the home desktop. */
        val appIconSmall = 36.dp
        val appIcon = 48.dp
        val appIconLarge = 60.dp
        /** List rows and the bottom bar. */
        val row = 56.dp
        val bar = 56.dp
        /** The bottom bar over apps: slimmer, so it covers less of them. */
        val barCompact = 40.dp
        /** App icons on the slim bottom bar. */
        val appIconBar = 28.dp
        /** Hairline strokes around floating surfaces. */
        val stroke = 1.dp
    }

    /** Type scale as plain numbers (sp) for classic Views; Compose uses [typography]. */
    object Type {
        const val LABEL = 12f
        const val BODY_SMALL = 13f
        const val BODY = 14f
        const val BODY_LARGE = 16f
        const val TITLE = 20f
        const val HEADLINE = 28f
        const val DISPLAY = 36f
        /** The home clock, the one piece of display type in the system. */
        const val CLOCK = 72f
        const val CLOCK_SMALL = 48f
    }

    /**
     * Text drawn straight on the wallpaper. The wallpaper can be any picture, so this
     * text is always white with a soft shadow, in light and dark theme alike.
     */
    object Wallpaper {
        val text = androidx.compose.ui.graphics.Color.White
        val textDim = androidx.compose.ui.graphics.Color.White.copy(alpha = 0.86f)
        val shadow = androidx.compose.ui.graphics.Shadow(
            androidx.compose.ui.graphics.Color.Black.copy(alpha = 0.45f),
            androidx.compose.ui.geometry.Offset(0f, 1f),
            8f,
        )
    }

    /**
     * Bob OS's own typeface (Inter, bundled). Without it every screen inherits the tablet's
     * system font, which on Huawei is HarmonyOS Sans and makes Bob OS look like Huawei's UI.
     */
    val font = FontFamily(
        Font(com.bobos.shell.R.font.inter_regular, FontWeight.Normal),
        Font(com.bobos.shell.R.font.inter_medium, FontWeight.Medium),
        Font(com.bobos.shell.R.font.inter_semibold, FontWeight.SemiBold),
        Font(com.bobos.shell.R.font.inter_semibold, FontWeight.Bold),
    )

    /** The same typeface for the classic views drawn over other apps (bar, overlays). */
    @Volatile
    private var viewFonts: Pair<android.graphics.Typeface, android.graphics.Typeface>? = null

    fun typeface(context: android.content.Context, medium: Boolean = false): android.graphics.Typeface {
        val f = viewFonts ?: runCatching {
            Pair(
                androidx.core.content.res.ResourcesCompat.getFont(context, com.bobos.shell.R.font.inter_regular)!!,
                androidx.core.content.res.ResourcesCompat.getFont(context, com.bobos.shell.R.font.inter_medium)!!,
            )
        }.getOrNull()?.also { viewFonts = it }
        return (if (medium) f?.second else f?.first) ?: android.graphics.Typeface.DEFAULT
    }

    /** One type scale, tuned for a tablet at arm's length with a keyboard. */
    val typography = Typography(
        displayLarge = TextStyle(fontFamily = font, fontSize = 48.sp, lineHeight = 56.sp, fontWeight = FontWeight.Normal, letterSpacing = (-0.5).sp),
        displayMedium = TextStyle(fontFamily = font, fontSize = 40.sp, lineHeight = 48.sp, fontWeight = FontWeight.Normal),
        displaySmall = TextStyle(fontFamily = font, fontSize = 36.sp, lineHeight = 44.sp, fontWeight = FontWeight.Normal),
        headlineLarge = TextStyle(fontFamily = font, fontSize = 32.sp, lineHeight = 40.sp, fontWeight = FontWeight.Normal),
        headlineMedium = TextStyle(fontFamily = font, fontSize = 28.sp, lineHeight = 36.sp, fontWeight = FontWeight.Normal),
        headlineSmall = TextStyle(fontFamily = font, fontSize = 24.sp, lineHeight = 32.sp, fontWeight = FontWeight.Normal),
        titleLarge = TextStyle(fontFamily = font, fontSize = 20.sp, lineHeight = 28.sp, fontWeight = FontWeight.Medium),
        titleMedium = TextStyle(fontFamily = font, fontSize = 16.sp, lineHeight = 24.sp, fontWeight = FontWeight.Medium, letterSpacing = 0.1.sp),
        titleSmall = TextStyle(fontFamily = font, fontSize = 14.sp, lineHeight = 20.sp, fontWeight = FontWeight.Medium, letterSpacing = 0.1.sp),
        bodyLarge = TextStyle(fontFamily = font, fontSize = 16.sp, lineHeight = 24.sp, fontWeight = FontWeight.Normal, letterSpacing = 0.2.sp),
        bodyMedium = TextStyle(fontFamily = font, fontSize = 14.sp, lineHeight = 20.sp, fontWeight = FontWeight.Normal, letterSpacing = 0.2.sp),
        bodySmall = TextStyle(fontFamily = font, fontSize = 13.sp, lineHeight = 18.sp, fontWeight = FontWeight.Normal, letterSpacing = 0.2.sp),
        labelLarge = TextStyle(fontFamily = font, fontSize = 14.sp, lineHeight = 20.sp, fontWeight = FontWeight.Medium, letterSpacing = 0.1.sp),
        labelMedium = TextStyle(fontFamily = font, fontSize = 13.sp, lineHeight = 16.sp, fontWeight = FontWeight.Medium, letterSpacing = 0.3.sp),
        labelSmall = TextStyle(fontFamily = font, fontSize = 12.sp, lineHeight = 16.sp, fontWeight = FontWeight.Medium, letterSpacing = 0.3.sp),
    )

    /** Motion. Things the hand drives use springs; everything else uses these durations. */
    object Motion {
        /** Hover, press, small state changes. */
        const val QUICK = 120
        /** Most transitions: panels, menus, selection. */
        const val STANDARD = 220
        /** Large moves: overview, sheets, window snaps. */
        const val EMPHASIZED = 360

        /** A spring given as damping ratio and response time, with the stiffness Android wants. */
        data class Spring(val damping: Float, val responseSec: Float) {
            val stiffness: Float get() = (2 * PI / responseSec).pow(2).toFloat()
        }

        /** Settles with no overshoot. Default for anything that follows a finger. */
        val spring = Spring(1f, 0.35f)
        /** Quicker, still no overshoot: dock and bar reveals, key popups. */
        val springQuick = Spring(1f, 0.25f)
        /** A touch of overshoot, for sheets and things that land. */
        val springLand = Spring(0.85f, 0.32f)
    }

    /** Scrim behind sheets, menus and the overview. */
    const val SCRIM_ALPHA = 0.32f

    /** Text and icons that are present but not available. */
    const val DISABLED_ALPHA = 0.38f
}
