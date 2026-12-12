package com.drake.net.sample.ui.fragment

import android.view.Menu
import android.view.MenuInflater
import android.view.MenuItem
import androidx.annotation.MenuRes
import androidx.core.view.MenuProvider
import androidx.fragment.app.Fragment
import androidx.lifecycle.Lifecycle

/** 僅在目前畫面可互動時提供選單，離開或重建視圖時自動移除。 */
internal fun Fragment.bindMenu(@MenuRes resource: Int, select: (MenuItem) -> Boolean) {
    requireActivity().addMenuProvider(object : MenuProvider {
        override fun onCreateMenu(menu: Menu, menuInflater: MenuInflater) {
            menuInflater.inflate(resource, menu)
        }

        override fun onMenuItemSelected(menuItem: MenuItem) = select(menuItem)
    }, viewLifecycleOwner, Lifecycle.State.RESUMED)
}
