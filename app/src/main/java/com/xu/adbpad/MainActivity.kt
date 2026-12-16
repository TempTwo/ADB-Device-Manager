package com.xu.adbpad

import android.os.Bundle
import android.view.MenuItem
import androidx.appcompat.app.AppCompatActivity
import androidx.fragment.app.Fragment
import com.google.android.material.appbar.MaterialToolbar
import com.google.android.material.bottomnavigation.BottomNavigationView
import com.xu.adbpad.core.AdbManager
import com.xu.adbpad.ui.MainFragment
import com.xu.adbpad.ui.SettingsFragment
import com.xu.adbpad.ui.ShellFragment

class MainActivity : AppCompatActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)
        val nav = findViewById<BottomNavigationView>(R.id.bottomNav)
        nav.setOnItemSelectedListener { item: MenuItem ->
            when (item.itemId) {
                R.id.tab_home -> switchTo(MainFragment())
                R.id.tab_shell -> switchTo(ShellFragment())
                R.id.tab_settings -> switchTo(SettingsFragment())
                else -> false
            }
        }
        if (savedInstanceState == null) {
            nav.selectedItemId = R.id.tab_home
        }
    }

    override fun onResume() {
        super.onResume()
        refreshSubtitle()
    }

    fun refreshSubtitle() {
        val toolbar = findViewById<MaterialToolbar>(R.id.toolbar)
        val host = AdbManager.currentHost
        toolbar.subtitle = if (host != null) "已连接 $host" else "未连接"
    }

    fun openSettings() {
        findViewById<BottomNavigationView>(R.id.bottomNav).selectedItemId = R.id.tab_settings
    }

    private fun switchTo(f: Fragment): Boolean {
        supportFragmentManager.beginTransaction()
            .replace(R.id.container, f)
            .commit()
        return true
    }
}
