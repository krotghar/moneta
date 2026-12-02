package app.moneta.app.home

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
import app.moneta.core.navigation.AccountsRoute
import app.moneta.core.navigation.BackupRoute
import app.moneta.core.navigation.BudgetRoute
import app.moneta.core.navigation.CategoriesRoute
import app.moneta.core.navigation.CurrenciesRoute
import app.moneta.core.navigation.ImportRoute
import app.moneta.core.navigation.Navigator
import app.moneta.core.navigation.OperationEditorRoute
import app.moneta.core.navigation.OperationsRoute
import app.moneta.core.navigation.PayeesRoute
import app.moneta.core.navigation.SettingsRoute
import app.moneta.core.navigation.TagsRoute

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
