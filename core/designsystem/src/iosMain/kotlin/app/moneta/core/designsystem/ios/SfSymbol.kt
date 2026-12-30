package app.moneta.core.designsystem.ios

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.toComposeImageBitmap
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.useContents
import kotlinx.cinterop.usePinned
import org.jetbrains.skia.Image as SkiaImage
import platform.CoreGraphics.CGRectMake
import platform.Foundation.NSData
import platform.UIKit.UIGraphicsImageRenderer
import platform.UIKit.UIImage
import platform.UIKit.UIImagePNGRepresentation
import platform.UIKit.UIImageSymbolConfiguration
import platform.UIKit.UIImageSymbolWeight
import platform.UIKit.UIImageSymbolWeightMedium
import platform.UIKit.UIImageSymbolWeightSemibold
import platform.UIKit.UIColor
import platform.UIKit.UIImageRenderingMode
import platform.posix.memcpy

private class Symbol(val bitmap: ImageBitmap, val width: Dp, val height: Dp)

private val drawn = HashMap<String, Symbol?>()

/** The system draws the symbol once for every size; the picture lives in memory only. */
@OptIn(ExperimentalForeignApi::class)
private fun symbol(name: String, size: Float, weight: UIImageSymbolWeight): Symbol? = drawn.getOrPut("$name/$size/$weight") {
    val image = UIImage.systemImageNamed(name, UIImageSymbolConfiguration.configurationWithPointSize(size.toDouble(), weight))
        ?.imageWithTintColor(UIColor.blackColor, UIImageRenderingMode.UIImageRenderingModeAlwaysOriginal) ?: return@getOrPut null
    val (width, height) = image.size.useContents { width to height }
    val picture = UIGraphicsImageRenderer(size = image.size).imageWithActions { image.drawInRect(CGRectMake(0.0, 0.0, width, height)) }
    val bytes = UIImagePNGRepresentation(picture)?.toBytes() ?: return@getOrPut null
    Symbol(SkiaImage.makeFromEncoded(bytes).toComposeImageBitmap(), width.dp, height.dp)
}

@OptIn(ExperimentalForeignApi::class)
private fun NSData.toBytes(): ByteArray = ByteArray(length.toInt()).also { array ->
    if (array.isNotEmpty()) array.usePinned { memcpy(it.addressOf(0), bytes, length) }
}

/** A symbol of the system by its name in SF Symbols; decorative, the row says what it means. */
@Composable
fun SfSymbol(name: String, size: Float, tint: Color, modifier: Modifier = Modifier, bold: Boolean = false) {
    val symbol = remember(name, size, bold) { symbol(name, size, if (bold) UIImageSymbolWeightSemibold else UIImageSymbolWeightMedium) } ?: return
    Image(symbol.bitmap, contentDescription = null, modifier.size(symbol.width, symbol.height), colorFilter = ColorFilter.tint(tint))
}

/** The round sign of a category, a transfer or a debt. */
@Composable
fun IosAvatar(symbol: String, color: Color, size: Dp = 32.dp, modifier: Modifier = Modifier) {
    Box(modifier.size(size).background(color.copy(alpha = IosColors.CIRCLE_ALPHA), CircleShape), contentAlignment = Alignment.Center) {
        SfSymbol(symbol, size.value * 0.47f, color)
    }
}

/** The sign at the start of a row; none at the accessibility sizes, where the text needs the whole width. */
@Composable
fun RowAvatar(symbol: String, color: Color) {
    if (!IosTheme.type.huge) IosAvatar(symbol, color)
}

/** The categories keep a name of Material Symbols; on iOS they are shown with a system symbol of the same meaning. */
fun sfSymbolOf(material: String): String = symbols[material] ?: "square.grid.2x2.fill"

private val symbols = mapOf(
    "beach_access" to "beach.umbrella.fill",
    "bolt" to "bolt.fill",
    "build" to "wrench.and.screwdriver.fill",
    "category" to "square.grid.2x2.fill",
    "celebration" to "party.popper.fill",
    "checkroom" to "tshirt.fill",
    "child_care" to "teddybear.fill",
    "chair" to "chair.fill",
    "directions_bus" to "bus.fill",
    "directions_car" to "car.fill",
    "fitness_center" to "dumbbell.fill",
    "flight" to "airplane",
    "home" to "house.fill",
    "key" to "key.fill",
    "local_cafe" to "cup.and.saucer.fill",
    "local_gas_station" to "fuelpump.fill",
    "local_hospital" to "cross.case.fill",
    "local_taxi" to "car.side.fill",
    "medication" to "pills.fill",
    "menu_book" to "book.fill",
    "movie" to "film.fill",
    "music_note" to "music.note",
    "payments" to "banknote.fill",
    "percent" to "percent",
    "pets" to "pawprint.fill",
    "phone_iphone" to "iphone",
    "pool" to "figure.pool.swim",
    "redeem" to "gift.fill",
    "restaurant" to "fork.knife",
    "savings" to "building.columns.fill",
    "school" to "graduationcap.fill",
    "shopping_cart" to "cart.fill",
    "sports_esports" to "gamecontroller.fill",
    "subscriptions" to "play.rectangle.fill",
    "theaters" to "film.fill",
    "volunteer_activism" to "heart.fill",
    "wifi" to "wifi",
    "work" to "briefcase.fill",
    // Only the import from Zenmoney writes these.
    "accessible" to "figure.roll",
    "attach_money" to "dollarsign.circle.fill",
    "bathtub" to "bathtub.fill",
    "cleaning_services" to "bubbles.and.sparkles.fill",
    "coffee" to "mug.fill",
    "dentistry" to "mouth.fill",
    "electric_scooter" to "scooter",
    "grocery" to "carrot.fill",
    "laptop" to "laptopcomputer",
    "local_shipping" to "box.truck.fill",
    "medical_services" to "stethoscope",
    "mobile" to "smartphone",
    "nightlife" to "figure.dance",
    "pedal_bike" to "bicycle",
    "portrait" to "person.crop.rectangle.fill",
    "psychology" to "brain.head.profile.fill",
    "send_money" to "paperplane.fill",
    "set_meal" to "fish.fill",
    "translate" to "translate",
    "wine_bar" to "wineglass.fill",
    "account_balance" to "building.columns.fill",
    "credit_card" to "creditcard.fill",
    "credit_score" to "car.fill",
    "handshake" to "person.2.fill",
    "help" to "questionmark.circle.fill",
    "swap_horiz" to "arrow.left.arrow.right",
    "currency_exchange" to "arrow.left.arrow.right",
    "sync_alt" to "arrow.left.arrow.right",
    "event_repeat" to "repeat",
    "undo" to "arrow.uturn.backward",
    "storefront" to "storefront.fill",
    "event" to "calendar",
    "block" to "nosign",
)
