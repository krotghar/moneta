package app.moneta.feature.budget.ios

import app.moneta.core.model.category.CategoryId
import app.moneta.feature.budget.state.MoveIntent

enum class IosBudgetPlace { Envelope, Details, Move, Free, Overspent, Assign, Expected, MoveFrom, MoveTo }

/** A place of the section to open; equal steps are equal for the native navigation too. [id] — of an envelope or a group. */
data class IosBudgetStep(
    val place: IosBudgetPlace,
    val id: String? = null,
    /** Of a move: what it was opened for, and whether «Свободные» are its source anyway. */
    val intent: MoveIntent = MoveIntent.Cover,
    val fromFree: Boolean = false,
) {
    internal companion object {
        val Free = IosBudgetStep(IosBudgetPlace.Free)
        val Overspent = IosBudgetStep(IosBudgetPlace.Overspent)
        val Assign = IosBudgetStep(IosBudgetPlace.Assign)
        val Expected = IosBudgetStep(IosBudgetPlace.Expected)

        fun envelope(id: CategoryId) = IosBudgetStep(IosBudgetPlace.Envelope, id.value.toString())

        fun details(id: CategoryId) = IosBudgetStep(IosBudgetPlace.Details, id.value.toString())

        fun move(id: CategoryId, intent: MoveIntent, fromFree: Boolean = false) =
            IosBudgetStep(IosBudgetPlace.Move, id.value.toString(), intent, fromFree)
    }
}

/** What the budget asks of the native side: it keeps a stack in the tab and one in every sheet. */
interface IosBudgetNavigator {
    /** In the tab a breakdown is pushed and a form is a sheet; in a sheet everything is pushed. */
    fun open(step: IosBudgetStep)

    /** The form is done: one opened from a list goes back to it. */
    fun close()

    /** What the screen shows is not there any more. */
    fun leave()

    fun openUncategorized()

    fun openOperation(operationId: String)

    /** The form of a payment that waits for «Провести». */
    fun openPayment(ruleId: String, date: String)

    fun newExpense(categoryId: String)

    /** The form of a new category. */
    fun addCategory()

    /** «Категории и метки» of «Ещё». */
    fun openCategories()

    /** «Ещё», where the main currency is chosen. */
    fun openCurrency()

    fun showMessage(text: String)
}

/** The month over the list. */
class IosMonthBar(
    val title: String,
    /** The arrows stop at the edges of the months. */
    val canGoBack: Boolean,
    val canGoForward: Boolean,
    /** The other months to choose from, the latest first. */
    val months: List<IosMonthChoice>,
    /** There is no budget yet: no months to go through. */
    val started: Boolean,
)

class IosMonthChoice(val title: String, val selected: Boolean, internal val month: kotlinx.datetime.YearMonth)

/** The bar of a sheet. */
class IosBudgetBar(
    val title: String,
    /** Closing would lose something: the sheet asks first. */
    val edited: Boolean = false,
    val canSave: Boolean = false,
    /** A write is under way: the sheet stays until it ends. */
    val saving: Boolean = false,
    val keypadVisible: Boolean = false,
    /** «Свободно» that stays over the list; such a form is saved from the bar. */
    val free: IosFreeBar? = null,
)

class IosFreeBar(val label: String, val amount: String, val lacking: Boolean, val zero: Boolean, val spoken: String)
