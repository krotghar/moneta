package app.moneytracker.app.home

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import app.moneytracker.core.navigation.AccountsRoute
import app.moneytracker.core.navigation.BackupRoute
import app.moneytracker.core.navigation.BudgetRoute
import app.moneytracker.core.navigation.CategoriesRoute
import app.moneytracker.core.navigation.CurrenciesRoute
import app.moneytracker.core.navigation.ImportRoute
import app.moneytracker.core.navigation.Navigator
import app.moneytracker.core.navigation.OperationEditorRoute
import app.moneytracker.core.navigation.OperationsRoute
import app.moneytracker.core.navigation.PayeesRoute
import app.moneytracker.core.navigation.SettingsRoute
import app.moneytracker.core.navigation.TagsRoute

@Composable
internal fun HomeScreen(navigator: Navigator) {
    Column(
        modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
    ) {
        listOf(
            "Операции" to OperationsRoute,
            "Новая операция" to OperationEditorRoute(),
            "Счета" to AccountsRoute,
            "Категории" to CategoriesRoute,
            "Получатели" to PayeesRoute,
            "Метки" to TagsRoute,
            "Валюты и курсы" to CurrenciesRoute,
            "Бюджет" to BudgetRoute(),
            "Импорт" to ImportRoute,
            "Бэкап" to BackupRoute,
            "Настройки" to SettingsRoute,
        ).forEach { (label, route) ->
            Button(onClick = { navigator.navigateTo(route) }) { Text(label) }
        }
    }
}
