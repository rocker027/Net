package com.drake.net.sample.ui.fragment

import com.drake.engine.base.EngineFragment
import com.drake.net.Get
import com.drake.net.sample.R
import com.drake.net.sample.constants.Api
import com.drake.net.sample.databinding.FragmentPullRefreshBinding
import com.drake.net.sample.model.GameModel
import com.drake.net.utils.scope


class PullRefreshFragment :
    EngineFragment<FragmentPullRefreshBinding>(R.layout.fragment_pull_refresh) {

    override fun initView() {
        binding.rv.bindGameCards(R.layout.item_pull_list)

        binding.page.onRefresh {
            scope {
                val page = index
                val response = Get<GameModel>(Api.GAME) { param("page", page) }.await()
                addData(response.list) {
                    itemCount < response.total
                }
            }
        }.showLoading()
    }

    override fun initData() {
    }

}
