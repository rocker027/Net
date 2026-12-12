package com.drake.net.sample.ui.fragment.converter

import android.os.Bundle
import android.view.View
import androidx.annotation.LayoutRes
import androidx.databinding.ViewDataBinding
import androidx.navigation.fragment.findNavController
import androidx.navigation.ui.onNavDestinationSelected
import com.drake.engine.base.EngineFragment
import com.drake.net.sample.R
import com.drake.net.sample.ui.fragment.bindMenu

abstract class BaseConvertFragment<T : ViewDataBinding>(@LayoutRes contentLayoutId: Int = 0) :
    EngineFragment<T>(contentLayoutId) {

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        bindMenu(R.menu.menu_converter) { item ->
            item.onNavDestinationSelected(findNavController())
        }
    }
}
