package org.orbo.link

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.ui.Modifier
import org.orbo.designkit.theme.OrboTheme
import org.orbo.link.ui.LinkRoot

class MainActivity : ComponentActivity() {
    private val engine: LinkEngine
        get() = (application as LinkApp).engine

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            OrboTheme {
                Surface(
                    modifier = Modifier.fillMaxSize(),
                    color = MaterialTheme.colorScheme.background,
                ) {
                    LinkRoot(engine)
                }
            }
        }
    }

    override fun onStart() {
        super.onStart()
        engine.onScreenVisible()
    }

    override fun onStop() {
        super.onStop()
        engine.onScreenHidden()
    }
}
