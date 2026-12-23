package com.drake.net.sample.ui.fragment

import android.os.SystemClock
import android.widget.ArrayAdapter
import android.widget.PopupMenu
import androidx.core.view.children
import androidx.core.view.isVisible
import androidx.fragment.app.viewModels
import androidx.lifecycle.ViewModel
import androidx.navigation.fragment.findNavController
import com.drake.engine.base.EngineFragment
import com.drake.net.Delete
import com.drake.net.Get
import com.drake.net.Head
import com.drake.net.Options
import com.drake.net.Patch
import com.drake.net.Post
import com.drake.net.Put
import com.drake.net.Trace
import com.drake.net.sample.R
import com.drake.net.sample.constants.Api
import com.drake.net.sample.databinding.FragmentSimpleRequestBinding
import com.drake.net.utils.scopeNetLife
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred

internal class SimpleRequestState : ViewModel() {
    data class Result(val method: String, val text: String?, val elapsed: Long)
    var last: Result? = null
}

class SimpleRequestFragment :
    EngineFragment<FragmentSimpleRequestBinding>(R.layout.fragment_simple_request) {

    private val state: SimpleRequestState by viewModels()

    override fun initView() {
        val menu = PopupMenu(requireContext(), binding.methodPicker).apply {
            inflate(R.menu.menu_request_method)
        }.menu
        val methods = menu.children.toList()
        binding.methodPicker.adapter = ArrayAdapter(requireContext(), R.layout.item_method, methods.map { it.title })
        binding.endpoint.text = Api.TEXT
        state.last?.let(::showResult)
        binding.send.setOnClickListener {
            val method = methods[binding.methodPicker.selectedItemPosition]
            send(method.itemId, method.title.toString())
        }
        bindMenu(R.menu.menu_request_method) { item ->
            val index = methods.indexOfFirst { it.itemId == item.itemId }
            if (index < 0) return@bindMenu false
            if (binding.send.isEnabled) {
                binding.methodPicker.setSelection(index)
                send(item.itemId, item.title.toString())
            }
            true
        }
        binding.openScenarios.setOnClickListener { findNavController().navigate(R.id.modern_compose) }
        binding.openParallel.setOnClickListener { findNavController().navigate(R.id.parallel_network) }
        binding.openUpload.setOnClickListener { findNavController().navigate(R.id.upload_file) }
    }

    override fun initData() = Unit

    private fun send(method: Int, label: String) {
        if (!binding.send.isEnabled) return
        setLoading(true)
        binding.responseStatus.setText(R.string.request_in_progress)
        binding.tvFragment.setText(R.string.waiting_result)
        val start = SystemClock.elapsedRealtime()
        scopeNetLife {
            val response = request(method).await()
            showResult(SimpleRequestState.Result(label, response, SystemClock.elapsedRealtime() - start))
        }.catch {
            showResult(SimpleRequestState.Result(label, null, SystemClock.elapsedRealtime() - start))
        }
    }

    private fun showResult(result: SimpleRequestState.Result) {
        state.last = result
        if (result.text == null) {
            binding.responseStatus.text = getString(R.string.response_failed, result.method)
            binding.tvFragment.setText(R.string.request_retry)
        } else {
            binding.responseStatus.text = getString(R.string.response_success, result.method, result.elapsed)
            binding.tvFragment.text = result.text.ifEmpty { getString(R.string.response_empty) }
        }
        setLoading(false)
    }

    private fun setLoading(loading: Boolean) {
        binding.requestProgress.isVisible = loading
        binding.send.isEnabled = !loading
        binding.methodPicker.isEnabled = !loading
    }

    private fun CoroutineScope.request(method: Int): Deferred<String> = when (method) {
        R.id.get -> Get(Api.TEXT)
        R.id.post -> Post(Api.TEXT)
        R.id.head -> Head(Api.TEXT)
        R.id.put -> Put(Api.TEXT)
        R.id.patch -> Patch(Api.TEXT)
        R.id.delete -> Delete(Api.TEXT)
        R.id.trace -> Trace(Api.TEXT)
        R.id.options -> Options(Api.TEXT)
        R.id.json -> Post(Api.TEXT) {
            json("name" to "金城武", "age" to 29, "measurements" to listOf(100, 100, 100))
        }
        else -> error("Unknown sample method")
    }
}
