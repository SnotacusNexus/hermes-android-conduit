package app.hermesconduit

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.viewModels
import app.hermesconduit.ui.ConduitApp

class MainActivity : ComponentActivity() {
    private val vm: ConduitViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent { ConduitApp(vm) }
    }
}
