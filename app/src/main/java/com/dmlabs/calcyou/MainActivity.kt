package com.dmlabs.calcyou

import android.content.Context
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.SharedPreferencesMigration
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.preferencesDataStore
import androidx.lifecycle.AbstractSavedStateViewModelFactory
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.savedstate.SavedStateRegistryOwner
import com.dmlabs.calcyou.ui.theme.CalcYouTheme
import kotlinx.coroutines.MainScope

private val Context.historyDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "calculator_history",
    produceMigrations = { context ->
        listOf(SharedPreferencesMigration(context, "calculator_history"))
    }
)

/** App-wide scope for history writes, so they finish even after the ViewModel is cleared. */
private val historyWriteScope = MainScope()

class MainActivity : ComponentActivity() {

    private val viewModel: CalculatorViewModel by lazy {
        val factory = CalculatorViewModelFactory(applicationContext, this)
        ViewModelProvider(this, factory)[CalculatorViewModel::class.java]
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        setContent {
            CalcYouTheme {
                CalcYouModes(
                    viewModel = viewModel
                )
            }
        }
    }
}

class CalculatorViewModelFactory(
    private val context: Context,
    owner: SavedStateRegistryOwner
) : AbstractSavedStateViewModelFactory(owner, null) {
    override fun <T : ViewModel> create(key: String, modelClass: Class<T>, handle: SavedStateHandle): T {
        @Suppress("UNCHECKED_CAST")
        return CalculatorViewModel(context.historyDataStore, handle, historyWriteScope) as T
    }
}

