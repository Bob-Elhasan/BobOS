package com.bobos.shell.home

import android.annotation.SuppressLint
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.RectF
import android.graphics.drawable.AdaptiveIconDrawable
import android.graphics.drawable.Drawable
import androidx.core.graphics.drawable.toBitmap
import org.xmlpull.v1.XmlPullParser

/** Icon outlines. Adaptive icons (most apps) are cut to the shape; older icons are drawn as they are. */
enum class IconShape(val label: String) {
    SYSTEM("System"),
    CIRCLE("Circle"),
    SQUIRCLE("Squircle"),
    ROUNDED("Rounded square"),
    SQUARE("Square"),
    TEARDROP("Teardrop"),
}

enum class BadgeStyle(val label: String) { OFF("Off"), DOT("Dot"), COUNT("Count") }

enum class DrawerSort(val label: String) { NAME("A to Z"), RECENT("Recently used") }

/** Icons, labels, badges and the app drawer: the look settings beyond the grid. */
data class IconLook(
    val shape: IconShape,
    /** Package of the chosen icon pack, or null for the apps' own icons. */
    val pack: String?,
    val badges: BadgeStyle,
    /** Label text size in sp. */
    val labelSp: Int,
    val labelShadow: Boolean,
    val labelLines: Int,
    /** 0 = fit to width. */
    val drawerColumns: Int,
    val drawerSort: DrawerSort,
    val drawerShowHidden: Boolean,
)

object IconLookStore {
    private const val FILE = "bob_home"

    fun get(c: Context): IconLook {
        val p = c.getSharedPreferences(FILE, Context.MODE_PRIVATE)
        return IconLook(
            shape = IconShape.entries.firstOrNull { it.name == p.getString("icon_shape", null) } ?: IconShape.SYSTEM,
            pack = p.getString("icon_pack", null),
            badges = BadgeStyle.entries.firstOrNull { it.name == p.getString("badges", null) } ?: BadgeStyle.COUNT,
            labelSp = p.getInt("label_sp", 13),
            labelShadow = p.getBoolean("label_shadow", true),
            labelLines = p.getInt("label_lines", 1),
            drawerColumns = p.getInt("drawer_columns", 0),
            drawerSort = DrawerSort.entries.firstOrNull { it.name == p.getString("drawer_sort", null) } ?: DrawerSort.NAME,
            drawerShowHidden = p.getBoolean("drawer_show_hidden", false),
        )
    }

    fun set(c: Context, l: IconLook) {
        val before = get(c)
        c.getSharedPreferences(FILE, Context.MODE_PRIVATE).edit()
            .putString("icon_shape", l.shape.name)
            .putString("icon_pack", l.pack)
            .putString("badges", l.badges.name)
            .putInt("label_sp", l.labelSp)
            .putBoolean("label_shadow", l.labelShadow)
            .putInt("label_lines", l.labelLines)
            .putInt("drawer_columns", l.drawerColumns)
            .putString("drawer_sort", l.drawerSort.name)
            .putBoolean("drawer_show_hidden", l.drawerShowHidden)
            .apply()
        // New shape or pack: every icon is drawn again.
        if (before.shape != l.shape || before.pack != l.pack) AppCatalog.restyle(c)
    }

    fun reset(c: Context) {
        c.getSharedPreferences(FILE, Context.MODE_PRIVATE).edit().apply {
            listOf("icon_shape", "icon_pack", "badges", "label_sp", "label_shadow", "label_lines", "drawer_columns", "drawer_sort", "drawer_show_hidden")
                .forEach { remove(it) }
        }.apply()
        AppCatalog.restyle(c)
    }
}

/** Your changes to single apps: a new name, a different icon, hidden from the drawer. */
object AppOverrides {
    private const val FILE = "bob_app_overrides"

    private fun p(c: Context) = c.getSharedPreferences(FILE, Context.MODE_PRIVATE)

    fun label(c: Context, pkg: String): String? = p(c).getString("label:$pkg", null)

    fun setLabel(c: Context, pkg: String, label: String?) {
        p(c).edit().apply { if (label.isNullOrBlank()) remove("label:$pkg") else putString("label:$pkg", label.trim()) }.apply()
        AppCatalog.refresh(c)
    }

    /** "packPackage/drawableName", or null for the default icon. */
    fun icon(c: Context, pkg: String): String? = p(c).getString("icon:$pkg", null)

    fun setIcon(c: Context, pkg: String, ref: String?) {
        p(c).edit().apply { if (ref == null) remove("icon:$pkg") else putString("icon:$pkg", ref) }.apply()
        AppCatalog.forgetIcon(pkg)
    }

    /** App opened by swiping up on this app's desktop icon, or null. */
    fun swipeUp(c: Context, pkg: String): String? = p(c).getString("swipe:$pkg", null)

    fun setSwipeUp(c: Context, pkg: String, target: String?) {
        p(c).edit().apply { if (target == null) remove("swipe:$pkg") else putString("swipe:$pkg", target) }.apply()
        AppCatalog.version.intValue++
    }

    fun hidden(c: Context): Set<String> = p(c).getStringSet("hidden", emptySet())!!.toSet()

    fun isHidden(c: Context, pkg: String) = pkg in hidden(c)

    fun setHidden(c: Context, pkg: String, hide: Boolean) {
        val now = hidden(c).toMutableSet()
        if (hide) now += pkg else now -= pkg
        p(c).edit().putStringSet("hidden", now).apply()
        AppCatalog.version.intValue++
    }
}

/**
 * Icon packs from the Play Store work the way other launchers use them: the
 * pack lists which drawable replaces which app in its appfilter.xml.
 */
object IconPacks {
    /** The intents icon packs declare so launchers can find them. */
    private val ACTIONS = listOf(
        "org.adw.launcher.THEMES",
        "com.novalauncher.THEME",
        "com.gau.go.launcherex.theme",
        "com.anddoes.launcher.THEME",
        "com.teslacoilsw.launcher.THEME",
    )

    data class Pack(val pkg: String, val label: String)

    private var mapCache: Pair<String, Map<String, String>>? = null

    fun installed(c: Context): List<Pack> {
        val pm = c.packageManager
        return ACTIONS.flatMap { a -> runCatching { pm.queryIntentActivities(Intent(a), PackageManager.GET_META_DATA) }.getOrDefault(emptyList()) }
            .map { it.activityInfo.packageName }
            .distinct()
            .mapNotNull { pkg -> runCatching { Pack(pkg, pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0)).toString()) }.getOrNull() }
            .sortedBy { it.label.lowercase() }
    }

    /** Component ("pkg/cls") to drawable name, read once per pack. */
    @SuppressLint("DiscouragedApi")
    fun map(c: Context, pack: String): Map<String, String> {
        mapCache?.let { if (it.first == pack) return it.second }
        val out = HashMap<String, String>()
        runCatching {
            val res = c.packageManager.getResourcesForApplication(pack)
            val id = res.getIdentifier("appfilter", "xml", pack)
            val parser: XmlPullParser = if (id != 0) {
                res.getXml(id)
            } else {
                android.util.Xml.newPullParser().apply { setInput(res.assets.open("appfilter.xml"), null) }
            }
            var event = parser.eventType
            while (event != XmlPullParser.END_DOCUMENT) {
                if (event == XmlPullParser.START_TAG && parser.name == "item") {
                    val comp = parser.getAttributeValue(null, "component")
                    val drawable = parser.getAttributeValue(null, "drawable")
                    if (comp != null && drawable != null && comp.startsWith("ComponentInfo{")) {
                        out[comp.removePrefix("ComponentInfo{").removeSuffix("}")] = drawable
                    }
                }
                event = parser.next()
            }
        }
        mapCache = pack to out
        return out
    }

    /** Every icon in the pack, by drawable name, for picking one by hand. */
    fun names(c: Context, pack: String): List<String> = map(c, pack).values.distinct().sorted()

    @SuppressLint("DiscouragedApi", "UseCompatLoadingForDrawables")
    fun drawable(c: Context, pack: String, name: String): Drawable? = runCatching {
        val res = c.packageManager.getResourcesForApplication(pack)
        val id = res.getIdentifier(name, "drawable", pack)
        if (id == 0) null else res.getDrawable(id, null)
    }.getOrNull()

    /** The pack's icon for this app, if it has one. */
    fun forApp(c: Context, pack: String, component: ComponentName): Drawable? {
        val m = map(c, pack)
        val name = m["${component.packageName}/${component.className}"]
            ?: m.entries.firstOrNull { it.key.startsWith(component.packageName + "/") }?.value
            ?: return null
        return drawable(c, pack, name)
    }

    fun clear() {
        mapCache = null
    }
}

/** Draws an icon at [size] px in the chosen shape. */
object IconRenderer {
    fun render(d: Drawable, size: Int, shape: IconShape): Bitmap {
        if (shape == IconShape.SYSTEM || d !is AdaptiveIconDrawable) return d.toBitmap(size, size)
        val out = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(out)
        // Adaptive layers are 108dp with the visible 72dp in the middle: draw them 1.5x and centered.
        val inset = size / 4
        val full = android.graphics.Rect(-inset, -inset, size + inset, size + inset)
        val layers = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val lc = Canvas(layers)
        d.background?.let { it.bounds = full; it.draw(lc) }
        d.foreground?.let { it.bounds = full; it.draw(lc) }
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        canvas.drawPath(path(shape, size.toFloat()), paint)
        paint.xfermode = PorterDuffXfermode(PorterDuff.Mode.SRC_IN)
        canvas.drawBitmap(layers, 0f, 0f, paint)
        layers.recycle()
        return out
    }

    fun path(shape: IconShape, s: Float): Path = Path().apply {
        when (shape) {
            IconShape.CIRCLE, IconShape.SYSTEM -> addOval(RectF(0f, 0f, s, s), Path.Direction.CW)
            IconShape.SQUARE -> addRect(RectF(0f, 0f, s, s), Path.Direction.CW)
            IconShape.ROUNDED -> addRoundRect(RectF(0f, 0f, s, s), s * 0.22f, s * 0.22f, Path.Direction.CW)
            IconShape.SQUIRCLE -> {
                // A superellipse-like outline: smooth corners, flatter sides than a circle.
                val r = s / 2
                moveTo(0f, r)
                cubicTo(0f, s * 0.08f, s * 0.08f, 0f, r, 0f)
                cubicTo(s * 0.92f, 0f, s, s * 0.08f, s, r)
                cubicTo(s, s * 0.92f, s * 0.92f, s, r, s)
                cubicTo(s * 0.08f, s, 0f, s * 0.92f, 0f, r)
                close()
            }
            IconShape.TEARDROP -> {
                val r = s / 2
                moveTo(r, 0f)
                cubicTo(s * 0.78f, 0f, s, s * 0.22f, s, r)
                lineTo(s, s * 0.86f)
                quadTo(s, s, s * 0.86f, s)
                lineTo(r, s)
                cubicTo(s * 0.22f, s, 0f, s * 0.78f, 0f, r)
                cubicTo(0f, s * 0.22f, s * 0.22f, 0f, r, 0f)
                close()
            }
        }
    }
}
