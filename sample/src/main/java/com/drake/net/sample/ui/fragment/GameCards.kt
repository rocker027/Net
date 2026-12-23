package com.drake.net.sample.ui.fragment

import android.view.ViewGroup
import androidx.annotation.LayoutRes
import androidx.core.view.updateLayoutParams
import androidx.recyclerview.widget.RecyclerView
import com.drake.brv.utils.setup
import com.drake.net.sample.model.GameModel

internal fun RecyclerView.bindGameCards(@LayoutRes layout: Int) {
    setup {
        addType<GameModel.Data>(layout)
        if (resources.configuration.fontScale > 1f) {
            onCreate {
                // 大字体下把标准卡片高度作为最小高度，长名称可继续换行。
                itemView.minimumHeight = itemView.layoutParams.height
                itemView.updateLayoutParams { height = ViewGroup.LayoutParams.WRAP_CONTENT }
            }
        }
    }
}
