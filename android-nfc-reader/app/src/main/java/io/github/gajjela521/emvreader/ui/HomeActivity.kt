package io.github.gajjela521.emvreader.ui

import android.content.Intent
import android.os.Bundle
import android.view.View
import androidx.appcompat.app.AppCompatActivity
import io.github.gajjela521.emvreader.MainActivity
import io.github.gajjela521.emvreader.R

/** Launch screen: choose between reading a payment card and inspecting an access fob. */
class HomeActivity : AppCompatActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        configureEdgeToEdge(this)
        setContentView(R.layout.activity_home)
        applySystemInsets(findViewById(R.id.homeRoot))
        findViewById<View>(R.id.optionCard).setOnClickListener {
            startActivity(Intent(this, MainActivity::class.java))
        }
        findViewById<View>(R.id.optionFob).setOnClickListener {
            startActivity(Intent(this, FobInspectorActivity::class.java))
        }
    }
}
