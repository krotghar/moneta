package app.moneta.feature.operations.ios

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.viewinterop.UIKitInteropInteractionMode
import androidx.compose.ui.viewinterop.UIKitInteropProperties
import androidx.compose.ui.viewinterop.UIKitView
import app.moneta.core.designsystem.component.KeypadKey
import app.moneta.core.designsystem.ios.IosTheme
import app.moneta.core.model.money.CurrencyMinorUnits
import app.moneta.feature.operations.entry.AmountFieldUi
import app.moneta.feature.operations.entry.EntryViewModel
import app.moneta.feature.operations.entry.logic.AmountExpression
import app.moneta.feature.operations.entry.logic.AmountOperator
import app.moneta.feature.operations.entry.logic.AmountSlot
import kotlinx.cinterop.BetaInteropApi
import kotlinx.cinterop.CValue
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.ObjCAction
import kotlinx.cinterop.readValue
import kotlinx.cinterop.useContents
import platform.CoreGraphics.CGRectZero
import platform.Foundation.NSRange
import platform.Foundation.NSSelectorFromString
import platform.UIKit.UIColor
import platform.UIKit.UIFont
import platform.UIKit.UIFontWeightBold
import platform.UIKit.UIGestureRecognizer
import platform.UIKit.UIGestureRecognizerDelegateProtocol
import platform.UIKit.UIKeyboardTypeDecimalPad
import platform.UIKit.UITapGestureRecognizer
import platform.UIKit.UITextField
import platform.UIKit.UITextFieldDelegateProtocol
import platform.UIKit.accessibilityLabel
import platform.darwin.NSObject
import platform.darwin.dispatch_async
import platform.darwin.dispatch_get_main_queue

/** Probe: the amounts typed on the system keyboard, one field for each slot. */
internal class AmountInputs(private val model: EntryViewModel) {
    private val fields = AmountSlot.entries.associateWith { AmountInput(it, model, this) }

    /** «+» and «−» over the keyboard: the system one has no signs. */
    fun type(key: KeypadKey) {
        fields.values.firstOrNull { it.view.isFirstResponder() }?.typeAtCaret(key)
    }

    internal fun left(slot: AmountSlot) {
        if (fields.none { it.key != slot && it.value.view.isFirstResponder() }) model.closeKeypad()
    }

    @OptIn(ExperimentalComposeUiApi::class)
    @Composable
    fun Field(field: AmountFieldUi, slot: AmountSlot, focused: Boolean, size: Float, color: Color) {
        val input = fields.getValue(slot)
        val tint = IosTheme.colors.tint
        val properties = remember { UIKitInteropProperties(interactionMode = UIKitInteropInteractionMode.NonCooperative, isNativeAccessibilityEnabled = true, placedAsOverlay = true) }
        UIKitView(
            factory = { input.view },
            modifier = Modifier.fillMaxSize(),
            update = { view ->
                view.setFont(UIFont.monospacedDigitSystemFontOfSize(size.toDouble(), UIFontWeightBold))
                view.setTextColor(color.native())
                view.setTintColor(tint.native())
                view.accessibilityLabel = field.label
                input.show(field)
            },
            properties = properties,
        )
        LaunchedEffect(focused) { if (focused) input.focus() }
    }
}

private fun Color.native() = UIColor(red = red.toDouble(), green = green.toDouble(), blue = blue.toDouble(), alpha = alpha.toDouble())

/** Our tap does not wait for the ones of the system. */
private class Together : NSObject(), UIGestureRecognizerDelegateProtocol {
    override fun gestureRecognizer(gestureRecognizer: UIGestureRecognizer, shouldRecognizeSimultaneouslyWithGestureRecognizer: UIGestureRecognizer) = true
}

/** Takes the cursor once it is in a window: before that UIKit refuses. */
@OptIn(ExperimentalForeignApi::class, BetaInteropApi::class)
private class AmountTextField : UITextField(CGRectZero.readValue()) {
    var wanted = false
    private val together = Together()

    /** The system puts the cursor at the end of a word, and a word here is three digits: a tap puts it between any two. */
    fun followTaps() {
        val tap = UITapGestureRecognizer(target = this, action = NSSelectorFromString("tapped:"))
        tap.cancelsTouchesInView = false
        tap.delegate = together
        addGestureRecognizer(tap)
    }

    @ObjCAction
    fun tapped(tap: UITapGestureRecognizer) {
        val at = closestPositionToPoint(tap.locationInView(this)) ?: return
        dispatch_async(dispatch_get_main_queue()) { selectedTextRange = textRangeFromPosition(at, toPosition = at) }
    }

    override fun didMoveToWindow() {
        super.didMoveToWindow()
        if (wanted && window != null) becomeFirstResponder()
    }
}

/**
 * Every change of the text is turned into the keys of the entry, so the rules of the amount are the same as on the keypad.
 * They are applied here at once and in the model: its state comes back later than the next digit is typed.
 */
@OptIn(ExperimentalForeignApi::class)
private class AmountInput(private val slot: AmountSlot, private val model: EntryViewModel, private val owner: AmountInputs) : NSObject(), UITextFieldDelegateProtocol {
    private var amount = AmountExpression()
    private var sign = ""
    private var digits = 2

    /** What was typed and has not come back from the model yet. */
    private val sent = ArrayDeque<String>()

    val view: AmountTextField = AmountTextField().also {
        it.keyboardType = UIKeyboardTypeDecimalPad
        it.adjustsFontSizeToFitWidth = true
        it.minimumFontSize = 17.0
        it.delegate = this
        it.text = "0"
        it.followTaps()
    }

    private val value: String get() = sign + amount.display

    fun focus() {
        view.wanted = true
        if (view.window != null && !view.isFirstResponder()) view.becomeFirstResponder()
    }

    fun show(field: AmountFieldUi) {
        field.code?.let { digits = CurrencyMinorUnits.of(it) }
        val shown = field.value.ifEmpty { "0" }
        val known = sent.indexOf(shown)
        if (known >= 0) repeat(known + 1) { sent.removeFirst() }
        if (sent.isNotEmpty() || shown == view.text) return
        sign = if (shown.startsWith("+")) "+" else ""
        amount = readBack(shown.removePrefix("+"))
        view.text = shown
        place(null)
    }

    fun typeAtCaret(key: KeypadKey) = press(listOf(key), caretEnd())

    private fun caretEnd(): Int {
        val end = view.selectedTextRange?.end ?: view.endOfDocument
        return view.offsetFromPosition(view.beginningOfDocument, end).toInt()
    }

    override fun textField(textField: UITextField, shouldChangeCharactersInRange: CValue<NSRange>, replacementString: String): Boolean {
        val (start, end) = shouldChangeCharactersInRange.useContents { location.toInt() to (location + length).toInt() }
        val selected = value.substring(start.coerceAtMost(value.length), end.coerceAtMost(value.length)).count(::isTyped)
        // A thousands separator is not typed: erasing it erases the digit before.
        val erased = if (replacementString.isEmpty()) maxOf(1, selected) else if (amount == AmountExpression()) 0 else selected
        press(List(erased) { KeypadKey.Backspace } + replacementString.mapNotNull(::keyOf), end)
        return false
    }

    override fun textFieldDidBeginEditing(textField: UITextField) = model.focus(slot)

    override fun textFieldDidEndEditing(textField: UITextField) {
        view.wanted = false
        owner.left(slot)
    }

    private fun press(keys: List<KeypadKey>, at: Int) {
        var caret = amount.rawPosition(at - sign.length)
        model.placeCaret(slot, value, at)
        val before = value
        for (key in keys) {
            val edit = amount.edit(key, digits, caret)
            amount = edit.amount
            caret = edit.caret
            model.onKey(key)
        }
        if (value != before) sent += value
        view.text = value
        place(amount.fieldPosition(value, caret))
    }

    /** `null` — the end. */
    private fun place(position: Int?) {
        val to = position?.let { view.positionFromPosition(view.beginningOfDocument, offset = it.toLong()) } ?: view.endOfDocument
        view.selectedTextRange = view.textRangeFromPosition(to, toPosition = to)
    }

    private fun readBack(display: String): AmountExpression {
        if (display == "0") return AmountExpression()
        val raw = display.filter(::isTyped)
        return AmountExpression(raw.split('+', '\u2212'), raw.filter { it == '+' || it == '\u2212' }.map { if (it == '+') AmountOperator.Plus else AmountOperator.Minus })
    }

    private fun isTyped(char: Char) = keyOf(char) != null

    private fun keyOf(char: Char): KeypadKey? = when (char) {
        in '0'..'9' -> KeypadKey.Digit(char - '0')
        ',', '.' -> KeypadKey.Comma
        '+' -> KeypadKey.Plus
        '-', '\u2212' -> KeypadKey.Minus
        else -> null
    }
}
