package app.moneytracker.android

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.remember
import app.moneytracker.app.App
import app.moneytracker.core.database.AndroidDatabasePlatform

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        setContent {
            val databasePlatform = remember { AndroidDatabasePlatform(applicationContext) }
            App(databasePlatform)
        }
    }
}
