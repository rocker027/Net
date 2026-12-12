package com.drake.net.sample.ui.activity

import android.view.View
import androidx.activity.ComponentActivity
import androidx.activity.addCallback
import androidx.core.view.GravityCompat
import androidx.core.view.doOnLayout
import androidx.drawerlayout.widget.DrawerLayout
import androidx.navigation.fragment.FragmentNavigator
import androidx.navigation.fragment.NavHostFragment
import androidx.navigation.ui.AppBarConfiguration
import androidx.navigation.ui.setupWithNavController
import com.bumptech.glide.Glide
import com.drake.engine.base.EngineActivity
import com.drake.net.sample.R
import com.drake.net.sample.databinding.ActivityMainBinding
import com.drake.statusbar.immersive

/**
 * 以下代码设置导航, 和框架本身无关无需关心, 请查看[com.drake.net.sample.ui.fragment]内的Fragment
 */
class MainActivity : EngineActivity<ActivityMainBinding>(R.layout.activity_main) {

    override fun initView() {
        immersive(binding.toolbar, true)
        setSupportActionBar(binding.toolbar)
        val navController = (supportFragmentManager.findFragmentById(R.id.nav) as NavHostFragment).navController
        bindDrawerBackPress(binding.drawer)

        Glide.with(this)
            .load("https://avatars.githubusercontent.com/u/21078112?v=4")
            .circleCrop()
            .into(binding.drawerNav.getHeaderView(0).findViewById(R.id.iv))

        binding.toolbar.setupWithNavController(
            navController,
            AppBarConfiguration(binding.drawerNav.menu, binding.drawer)
        )
        navController.addOnDestinationChangedListener { _, destination, _ ->
            binding.toolbar.subtitle =
                (destination as FragmentNavigator.Destination).className.substringAfterLast('.')
        }
        binding.drawerNav.setupWithNavController(navController)
    }

    override fun initData() {
    }
}

internal fun ComponentActivity.bindDrawerBackPress(drawer: DrawerLayout) {
    val back = onBackPressedDispatcher.addCallback(this, drawer.isDrawerOpen(GravityCompat.START)) {
        drawer.closeDrawers()
    }
    // 旋轉後，抽屜可能在第一次 layout 之前恢復為開啟狀態。
    drawer.doOnLayout { back.isEnabled = drawer.isDrawerOpen(GravityCompat.START) }
    drawer.addDrawerListener(object : DrawerLayout.SimpleDrawerListener() {
        override fun onDrawerOpened(drawerView: View) {
            back.isEnabled = true
        }

        override fun onDrawerClosed(drawerView: View) {
            back.isEnabled = false
        }
    })
}
