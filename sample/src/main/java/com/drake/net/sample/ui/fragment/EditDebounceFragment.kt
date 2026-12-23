package com.drake.net.sample.ui.fragment

import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import androidx.core.content.getSystemService
import androidx.core.view.isVisible
import androidx.core.widget.doAfterTextChanged
import com.drake.brv.utils.models
import com.drake.engine.base.EngineFragment
import com.drake.net.Get
import com.drake.net.sample.R
import com.drake.net.sample.constants.Api
import com.drake.net.sample.databinding.FragmentEditDebounceBinding
import com.drake.net.sample.model.GameModel
import com.drake.net.scope.AndroidScope
import com.drake.net.utils.debounce
import com.drake.net.utils.launchIn
import com.drake.net.utils.scopeNetLife
import kotlinx.coroutines.flow.onStart

class EditDebounceFragment :
    EngineFragment<FragmentEditDebounceBinding>(R.layout.fragment_edit_debounce) {

    override fun initData() = Unit

    override fun initView() {
        var searchText = ""
        var request: AndroidScope? = null
        binding.rv.bindGameCards(R.layout.item_game)
        binding.page.onRefresh {
            val query = searchText
            if (query.isEmpty()) return@onRefresh
            val page = index
            request?.cancel()
            request = viewLifecycleOwner.scopeNetLife {
                val data = Get<GameModel>(Api.GAME) {
                    param("search", query)
                    param("page", page)
                }.await()
                binding.searchStatus.text = getString(R.string.search_count, data.total)
                addData(data.list) { itemCount < data.total }
            }.catch {
                if (request === this) {
                    binding.searchStatus.setText(R.string.retry_later)
                    binding.page.showError(it, true)
                }
            }
        }

        fun search(input: String) {
            val query = input.trim()
            if (query.isEmpty() || query == searchText) return
            searchText = query
            binding.searchStatus.setText(R.string.request_in_progress)
            binding.page.isVisible = true
            // 已经处于加载状态时，showLoading 不会再次触发刷新。
            binding.page.showLoading(null, false)
            binding.page.onRefresh(binding.page)
        }

        // 立即取消旧请求，只有发送新请求需要等输入停顿。
        binding.etInput.doAfterTextChanged {
            val query = it.toString().trim()
            if (query == searchText && query.isNotEmpty()) return@doAfterTextChanged
            if (searchText.isNotEmpty()) {
                request?.cancel()
                request = null
                searchText = ""
                binding.rv.models = null
                binding.page.isVisible = false
            }
            binding.searchStatus.setText(if (query.isEmpty()) R.string.search_guide else R.string.search_pending)
        }
        binding.etInput.debounce(300)
            .onStart { emit(binding.etInput.text.toString()) }
            .launchIn(viewLifecycleOwner) { search(it) }
        binding.etInput.setOnEditorActionListener { view, action, _ ->
            if (action != EditorInfo.IME_ACTION_SEARCH) return@setOnEditorActionListener false
            search(view.text.toString())
            view.context.getSystemService<InputMethodManager>()?.hideSoftInputFromWindow(view.windowToken, 0)
            true
        }
    }
}
