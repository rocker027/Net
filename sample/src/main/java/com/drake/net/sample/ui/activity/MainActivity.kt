package com.drake.net.sample.ui.activity

import android.content.ActivityNotFoundException
import android.content.Intent
import android.os.Bundle
import android.view.View
import android.view.inputmethod.InputMethodManager
import androidx.activity.ComponentActivity
import androidx.activity.addCallback
import androidx.core.content.getSystemService
import androidx.core.net.toUri
import androidx.core.view.GravityCompat
import androidx.core.view.children
import androidx.core.view.doOnLayout
import androidx.core.view.isVisible
import androidx.core.widget.doAfterTextChanged
import androidx.drawerlayout.widget.DrawerLayout
import androidx.navigation.fragment.FragmentNavigator
import androidx.navigation.fragment.NavHostFragment
import androidx.navigation.ui.AppBarConfiguration
import androidx.navigation.ui.setupWithNavController
import com.drake.engine.base.EngineActivity
import com.drake.net.sample.R
import com.drake.net.sample.databinding.ActivityMainBinding
import com.drake.net.sample.databinding.LayoutDrawerNavHeaderBinding
import com.drake.net.utils.TipUtils
import com.google.android.material.navigation.NavigationView

/**
 * 以下代码设置导航, 和框架本身无关无需关心, 请查看[com.drake.net.sample.ui.fragment]内的Fragment
 */
class MainActivity : EngineActivity<ActivityMainBinding>(R.layout.activity_main) {

    override fun initView() {
        setSupportActionBar(binding.toolbar)
    }

    override fun onPostCreate(savedInstanceState: Bundle?) {
        super.onPostCreate(savedInstanceState)
        // initView 早于 NavHostFragment.onCreate。等系统设置完窗口标题后再绑定导航。
        val navController = (supportFragmentManager.findFragmentById(R.id.nav) as NavHostFragment).navController
        bindDrawerBackPress(binding.drawer)

        binding.toolbar.setupWithNavController(
            navController,
            AppBarConfiguration(binding.drawerNav.menu, binding.drawer)
        )
        navController.addOnDestinationChangedListener { _, destination, _ ->
            binding.toolbar.subtitle =
                (destination as FragmentNavigator.Destination).className.substringAfterLast('.')
        }
        binding.drawerNav.setupWithNavController(navController)
        binding.drawerNav.bindExampleFilter(binding.drawer)
    }

    override fun initData() {
    }
}

internal fun NavigationView.bindExampleFilter(drawer: DrawerLayout) {
    val header = LayoutDrawerNavHeaderBinding.bind(getHeaderView(0))
    header.documentation.setOnClickListener {
        try {
            context.startActivity(Intent(Intent.ACTION_VIEW, "https://liangjingkanji.github.io/Net/".toUri()))
        } catch (_: ActivityNotFoundException) {
            TipUtils.toast(context.getString(R.string.docs_unavailable))
        }
    }
    val entries = menu.children.toList()
    fun filterExamples() {
        val query = header.findExample.text.toString().trim()
        entries.forEach { item ->
            val matches = item.title?.toString().orEmpty().contains(query, ignoreCase = true)
            if (item.isVisible != matches) item.isVisible = matches
        }
        header.noExample.isVisible = entries.none { it.isVisible }
    }
    // 系统可能已在 onPostCreate 前恢复搜索词。
    filterExamples()
    header.findExample.doAfterTextChanged { filterExamples() }
    drawer.addDrawerListener(object : DrawerLayout.SimpleDrawerListener() {
        override fun onDrawerClosed(drawerView: View) {
            if (header.findExample.hasFocus()) {
                header.findExample.clearFocus()
                context.getSystemService<InputMethodManager>()?.hideSoftInputFromWindow(windowToken, 0)
            }
        }
    })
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
