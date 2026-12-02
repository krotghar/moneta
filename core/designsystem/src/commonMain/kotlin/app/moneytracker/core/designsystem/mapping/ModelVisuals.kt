package app.moneytracker.core.designsystem.mapping

import app.moneytracker.core.designsystem.theme.CategoryColor
import app.moneytracker.core.designsystem.theme.TagColor
import app.moneytracker.core.model.category.Category
import app.moneytracker.core.model.category.CategoryId
import app.moneytracker.core.model.tag.TagId
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

private const val FALLBACK_ICON = "category"
private val iconNamePattern = Regex("[a-z0-9_]+")

/** Below this saturation an imported colour is a grey and maps to [CategoryColor.Graphite] whatever its hue. */
private const val GREY_SATURATION = 0.12f

/** Hues (degrees) of the light `cat-1…8` swatches, in [CategoryColor] order; Graphite is matched by saturation. */
private val slotHues = listOf(
    CategoryColor.Green to 130f,
    CategoryColor.Blue to 211f,
    CategoryColor.Ochre to 40f,
    CategoryColor.Pink to 345f,
    CategoryColor.Lilac to 262f,
    CategoryColor.Teal to 180f,
    CategoryColor.Terracotta to 25f,
)

/**
 * Palette slot of a category. `0..7` is a slot index (colour of categories created in the app); any other
 * value is an imported ARGB colour and maps to the slot with the nearest hue; `null` gets a stable slot
 * from the category id.
 */
fun categoryColorOf(color: Int?, id: CategoryId): CategoryColor = when {
    color == null -> CategoryColor.entries[abs(id.hashCode() % CategoryColor.entries.size)]
    color in CategoryColor.entries.indices -> CategoryColor.entries[color]
    else -> nearestSlot(color)
}

private fun nearestSlot(argb: Int): CategoryColor {
    val r = (argb shr 16 and 0xFF) / 255f
    val g = (argb shr 8 and 0xFF) / 255f
    val b = (argb and 0xFF) / 255f
    val high = max(r, max(g, b))
    val low = min(r, min(g, b))
    val delta = high - low
    val saturation = if (high == 0f) 0f else delta / high
    if (saturation < GREY_SATURATION) return CategoryColor.Graphite
    val hue = when (high) {
        r -> 60f * (((g - b) / delta) % 6f)
        g -> 60f * ((b - r) / delta + 2f)
        else -> 60f * ((r - g) / delta + 4f)
    }.let { if (it < 0f) it + 360f else it }
    return slotHues.minBy { (_, slotHue) ->
        val distance = abs(hue - slotHue)
        min(distance, 360f - distance)
    }.first
}

/** Tag colours are not stored: a stable slot from the tag id. */
fun tagColorOf(id: TagId): TagColor = TagColor.entries[abs(id.value.hashCode() % TagColor.entries.size)]

/** Icon name that is safe to draw: `null`, blank or not a ligature-like name becomes `"category"`. */
fun iconOrFallback(icon: String?): String =
    if (icon != null && iconNamePattern.matches(icon)) icon else FALLBACK_ICON

/** `Parent / Child` for a subcategory, just the name for a top-level category or an unknown parent. */
fun categoryPath(category: Category, byId: Map<CategoryId, Category>): String {
    val parent = category.parentId?.let(byId::get) ?: return category.name
    return "${parent.name} / ${category.name}"
}

/** What a category avatar draws: a Material Symbols name and a palette slot. */
data class CategoryVisual(val icon: String, val color: CategoryColor)

/**
 * A subcategory draws its own icon, or its parent's when it has none (the placeholder `"category"` counts as
 * none), always in the parent's colour; a top-level category or one whose parent is not in [byId] draws its own.
 */
fun categoryVisualOf(category: Category, byId: Map<CategoryId, Category>): CategoryVisual {
    val parent = category.parentId?.let(byId::get) ?: return CategoryVisual(
        iconOrFallback(category.icon),
        categoryColorOf(category.color, category.id),
    )
    val icon = category.icon?.takeIf { it != FALLBACK_ICON && iconNamePattern.matches(it) }
        ?: iconOrFallback(parent.icon)
    return CategoryVisual(icon, categoryColorOf(parent.color, parent.id))
}
