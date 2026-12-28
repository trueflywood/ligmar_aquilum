package com.trueflywood.ligmaraquilum

import android.content.Intent
import android.os.Bundle
import android.view.View
import androidx.activity.OnBackPressedCallback
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.GravityCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.drawerlayout.widget.DrawerLayout
import androidx.fragment.app.Fragment
import com.google.android.material.appbar.MaterialToolbar
import com.google.android.material.navigation.NavigationView

class MainActivity : AppCompatActivity() {
    private lateinit var drawerLayout: DrawerLayout
    private lateinit var toolbar: MaterialToolbar
    private lateinit var navigationView: NavigationView

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        LegacySettingsCleanup.run(applicationContext)
        setContentView(R.layout.activity_main)

        drawerLayout = findViewById(R.id.drawerLayout)
        toolbar = findViewById(R.id.toolbar)
        navigationView = findViewById(R.id.navigationView)

        applyToolbarInsets(toolbar)
        toolbar.setNavigationOnClickListener {
            drawerLayout.openDrawer(GravityCompat.START)
        }

        navigationView.setNavigationItemSelectedListener { item ->
            when (item.itemId) {
                R.id.nav_home -> showFragment(HomeFragment(), R.string.nav_home, item.itemId)
                R.id.nav_character_stats ->
                    showFragment(CharacterStatsFragment(), R.string.nav_character_stats, item.itemId)
                R.id.nav_inventory -> showFragment(InventoryFragment(), R.string.nav_inventory, item.itemId)
                R.id.nav_settings -> showFragment(SettingsFragment(), R.string.nav_settings, item.itemId)
                R.id.nav_about -> showFragment(AboutFragment(), R.string.nav_about, item.itemId)
            }
            drawerLayout.closeDrawer(GravityCompat.START)
            true
        }

        onBackPressedDispatcher.addCallback(
            this,
            object : OnBackPressedCallback(true) {
                override fun handleOnBackPressed() {
                    if (drawerLayout.isDrawerOpen(GravityCompat.START)) {
                        drawerLayout.closeDrawer(GravityCompat.START)
                    } else {
                        isEnabled = false
                        onBackPressedDispatcher.onBackPressed()
                        isEnabled = true
                    }
                }
            },
        )

        if (savedInstanceState == null) {
            navigationView.setCheckedItem(R.id.nav_home)
            showFragment(HomeFragment(), R.string.nav_home, R.id.nav_home)
            if (isShareIntent(intent)) {
                deliverShare(intent)
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        if (isShareIntent(intent)) {
            deliverShare(intent)
        }
    }

    private fun deliverShare(intent: Intent) {
        navigationView.setCheckedItem(R.id.nav_home)
        val existing = supportFragmentManager.findFragmentById(R.id.fragmentContainer)
        if (existing is HomeFragment) {
            toolbar.setTitle(R.string.nav_home)
            existing.receiveShareIntent(intent)
            return
        }
        val home = HomeFragment()
        home.receiveShareIntent(intent)
        showFragment(home, R.string.nav_home, R.id.nav_home)
    }

    private fun showFragment(fragment: Fragment, titleRes: Int, menuId: Int) {
        toolbar.setTitle(titleRes)
        navigationView.setCheckedItem(menuId)
        supportFragmentManager.beginTransaction()
            .replace(R.id.fragmentContainer, fragment)
            .commit()
    }

    private fun isShareIntent(intent: Intent?): Boolean {
        val action = intent?.action ?: return false
        return action == Intent.ACTION_SEND || action == Intent.ACTION_SEND_MULTIPLE
    }

    private fun applyToolbarInsets(toolbar: View) {
        val baseLeft = toolbar.paddingLeft
        val baseTop = toolbar.paddingTop
        val baseRight = toolbar.paddingRight
        val baseBottom = toolbar.paddingBottom
        ViewCompat.setOnApplyWindowInsetsListener(toolbar) { view, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            view.setPadding(
                baseLeft + bars.left,
                baseTop + bars.top,
                baseRight + bars.right,
                baseBottom,
            )
            insets
        }
        ViewCompat.requestApplyInsets(toolbar)
    }
}
