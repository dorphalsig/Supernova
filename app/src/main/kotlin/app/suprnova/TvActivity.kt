package app.suprnova

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import app.suprnova.tv.TvRoot

class TvActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (!isTelevision()) return switchTo(TabletActivity::class.java)
        setContent { TvRoot() }
    }
}
