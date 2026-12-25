package app.suprnova

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import app.suprnova.tablet.TabletRoot

class TabletActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (isTelevision()) return switchTo(TvActivity::class.java)
        setContent { TabletRoot() }
    }
}
