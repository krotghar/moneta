package app.moneta.core.designsystem.theme

import androidx.compose.material3.ColorScheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp

internal val LightColors: ColorScheme = lightColorScheme(
    primary = Color(0xFF1E6A5A),
    onPrimary = Color(0xFFFFFFFF),
    primaryContainer = Color(0xFFB4EEDC),
    onPrimaryContainer = Color(0xFF00201A),
    secondary = Color(0xFF4B635C),
    onSecondary = Color(0xFFFFFFFF),
    secondaryContainer = Color(0xFFCEE9DF),
    onSecondaryContainer = Color(0xFF072019),
    tertiary = Color(0xFF9A4A12),
    onTertiary = Color(0xFFFFFFFF),
    tertiaryContainer = Color(0xFFFFDBC8),
    onTertiaryContainer = Color(0xFF331200),
    error = Color(0xFFBA1A1A),
    onError = Color(0xFFFFFFFF),
    errorContainer = Color(0xFFFFDAD6),
    onErrorContainer = Color(0xFF410002),
    background = Color(0xFFF6FAF7),
    onBackground = Color(0xFF171D1B),
    surface = Color(0xFFF6FAF7),
    onSurface = Color(0xFF171D1B),
    surfaceVariant = Color(0xFFDFE4E1),
    onSurfaceVariant = Color(0xFF3F4945),
    surfaceTint = Color(0xFF1E6A5A),
    surfaceBright = Color(0xFFF6FAF7),
    surfaceDim = Color(0xFFDFE4E1),
    surfaceContainerLowest = Color(0xFFFFFFFF),
    surfaceContainerLow = Color(0xFFEBF0ED),
    surfaceContainer = Color(0xFFEAEFEC),
    surfaceContainerHigh = Color(0xFFE4E9E6),
    surfaceContainerHighest = Color(0xFFDFE4E1),
    outline = Color(0xFF6F7975),
    outlineVariant = Color(0xFFBEC9C4),
    inverseSurface = Color(0xFF2C3230),
    inverseOnSurface = Color(0xFFEDF2EF),
    inversePrimary = Color(0xFF86D5C0),
    scrim = Color(0x52000000),
)

internal val DarkColors: ColorScheme = darkColorScheme(
    primary = Color(0xFF86D5C0),
    onPrimary = Color(0xFF00382E),
    primaryContainer = Color(0xFF005143),
    onPrimaryContainer = Color(0xFFA2F2DC),
    secondary = Color(0xFFB2CCC3),
    onSecondary = Color(0xFF1D352F),
    secondaryContainer = Color(0xFF344C45),
    onSecondaryContainer = Color(0xFFCEE9DF),
    tertiary = Color(0xFFFFB68A),
    onTertiary = Color(0xFF542100),
    tertiaryContainer = Color(0xFF773200),
    onTertiaryContainer = Color(0xFFFFDBC8),
    error = Color(0xFFFFB4AB),
    onError = Color(0xFF690005),
    errorContainer = Color(0xFF93000A),
    onErrorContainer = Color(0xFFFFDAD6),
    background = Color(0xFF0F1513),
    onBackground = Color(0xFFDEE4E0),
    surface = Color(0xFF0F1513),
    onSurface = Color(0xFFDEE4E0),
    surfaceVariant = Color(0xFF303634),
    onSurfaceVariant = Color(0xFFBEC9C4),
    surfaceTint = Color(0xFF86D5C0),
    surfaceBright = Color(0xFF303634),
    surfaceDim = Color(0xFF0F1513),
    surfaceContainerLowest = Color(0xFF0A0F0E),
    surfaceContainerLow = Color(0xFF191F1D),
    surfaceContainer = Color(0xFF1B211F),
    surfaceContainerHigh = Color(0xFF252B29),
    surfaceContainerHighest = Color(0xFF303634),
    outline = Color(0xFF89938E),
    outlineVariant = Color(0xFF3F4945),
    inverseSurface = Color(0xFFDEE4E0),
    inverseOnSurface = Color(0xFF2C3230),
    inversePrimary = Color(0xFF1E6A5A),
    scrim = Color(0x80000000),
)

/** The Moneta light or dark scheme, for surfaces outside `MonetaTheme` (home-screen widgets). */
fun monetaColorScheme(dark: Boolean): ColorScheme = if (dark) DarkColors else LightColors

/** The Moneta product roles, for surfaces outside `MonetaTheme` (home-screen widgets). */
fun monetaExtendedColors(dark: Boolean): ExtendedColors = extendedColors(monetaColorScheme(dark), dark)

/** Error roles and scrim stay Moneta's on any scheme: the dynamic scheme's scrim is opaque black. */
internal fun ColorScheme.withMonetaFixedRoles(dark: Boolean): ColorScheme {
    val moneta = monetaColorScheme(dark)
    return copy(
        error = moneta.error,
        onError = moneta.onError,
        errorContainer = moneta.errorContainer,
        onErrorContainer = moneta.onErrorContainer,
        scrim = moneta.scrim,
    )
}

/** Category colours `cat-1…cat-8`: the colour of the sign; its circle is the same colour at [CATEGORY_CIRCLE_ALPHA]. */
enum class CategoryColor { Green, Blue, Ochre, Pink, Lilac, Teal, Graphite, Terracotta }

/** Tag colours `tag-1…tag-6`: text and outline only, never a fill. */
enum class TagColor { Green, Blue, Ochre, Pink, Lilac, Teal }

/** Product roles that are not part of the M3 [ColorScheme]. */
@Immutable
data class ExtendedColors(
    val amountIncome: Color,
    val amountExpense: Color,
    val amountTransfer: Color,
    val budgetOk: Color,
    val budgetOkContainer: Color,
    val onBudgetOkContainer: Color,
    val budgetWarn: Color,
    val budgetOver: Color,
    val planned: Color,
    val onPlanned: Color,
    val plannedContainer: Color,
    val onPlannedContainer: Color,
    /** Behind a found substring of a table cell. */
    val searchHighlight: Color,
    /** Data marks on the analytics charts: incomes and expenses. */
    val chartIncome: Color,
    val chartExpense: Color,
    /** Calendar heat steps 1..4 (light to saturated); the maximum day takes [chartExpense]. */
    val chartHeat: List<Color>,
    /** Text on [chartHeat] step 4 and on [chartExpense]; steps 1..3 take `onSurface`. */
    val onChartStrong: Color,
    private val categories: List<Color>,
    private val tags: List<Color>,
) {
    /** The colour of a category sign. */
    fun category(color: CategoryColor): Color = categories[color.ordinal]

    fun categoryCircle(color: CategoryColor): Color = category(color).copy(alpha = CATEGORY_CIRCLE_ALPHA)

    /** A letter in a circle, darker than a sign: it has thinner strokes. */
    fun categoryLetter(color: CategoryColor, onSurface: Color): Color = lerp(category(color), onSurface, LETTER_INK)

    fun tag(color: TagColor): Color = tags[color.ordinal]
}

internal fun extendedColors(scheme: ColorScheme, dark: Boolean): ExtendedColors = ExtendedColors(
    amountIncome = if (dark) Color(0xFF8BD99A) else Color(0xFF1B6E2F),
    amountExpense = scheme.onSurface,
    amountTransfer = scheme.onSurface,
    budgetOk = if (dark) Color(0xFF86D5C0) else Color(0xFF1E6A5A),
    budgetOkContainer = if (dark) Color(0xFF005143) else Color(0xFFB4EEDC),
    onBudgetOkContainer = if (dark) Color(0xFFA2F2DC) else Color(0xFF00201A),
    budgetWarn = if (dark) Color(0xFFF3BD4E) else Color(0xFF8A5A00),
    budgetOver = scheme.error,
    planned = if (dark) Color(0xFFFFB68A) else Color(0xFF9A4A12),
    onPlanned = if (dark) Color(0xFF542100) else Color(0xFFFFFFFF),
    plannedContainer = if (dark) Color(0xFF773200) else Color(0xFFFFDBC8),
    onPlannedContainer = if (dark) Color(0xFFFFDBC8) else Color(0xFF331200),
    searchHighlight = if (dark) Color(0xFF53400F) else Color(0xFFF7E2B6),
    chartIncome = if (dark) Color(0xFF4AA863) else Color(0xFF1B6E2F),
    chartExpense = if (dark) Color(0xFF7A88D2) else Color(0xFF4C5FA8),
    chartHeat = if (dark) {
        listOf(0xFF2A323E, 0xFF3E4762, 0xFF535E8A, 0xFF6E7BBC)
    } else {
        listOf(0xFFCED6E1, 0xFFAFB9D3, 0xFF8C99C4, 0xFF5F70B0)
    }.map(::Color),
    onChartStrong = if (dark) Color(0xFF0F1513) else Color(0xFFFFFFFF),
    categories = if (dark) {
        listOf(0xFF62D186, 0xFF7AB2FF, 0xFFF2BE4B, 0xFFFF8CAB, 0xFFB8A0FF, 0xFF5FD3DC, 0xFFAEB8C0, 0xFFFFA06B)
    } else {
        listOf(0xFF2B8A4B, 0xFF2F73C9, 0xFF966300, 0xFFCF4570, 0xFF7F5BD0, 0xFF138A93, 0xFF66727C, 0xFFB4531A)
    }.map(::Color),
    tags = if (dark) {
        listOf(0xFF9FD8A8, 0xFFA8C8F0, 0xFFE8C46A, 0xFFF2AABD, 0xFFC9B8F2, 0xFF8FD6D6)
    } else {
        listOf(0xFF2E6B3A, 0xFF2F5F9E, 0xFF755600, 0xFF9C3A55, 0xFF5D4A9A, 0xFF1F6464)
    }.map(::Color),
)

const val CATEGORY_CIRCLE_ALPHA = 0.18f
private const val LETTER_INK = 0.28f

val LocalExtendedColors = staticCompositionLocalOf { extendedColors(LightColors, dark = false) }
