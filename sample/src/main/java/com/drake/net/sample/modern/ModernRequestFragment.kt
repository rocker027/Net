package com.drake.net.sample.modern

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.annotation.StringRes
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.Button
import androidx.compose.material.ButtonDefaults
import androidx.compose.material.LinearProgressIndicator
import androidx.compose.material.MaterialTheme
import androidx.compose.material.OutlinedButton
import androidx.compose.material.Scaffold
import androidx.compose.material.Surface
import androidx.compose.material.Tab
import androidx.compose.material.TabRow
import androidx.compose.material.Text
import androidx.compose.material.darkColors
import androidx.compose.material.lightColors
import androidx.compose.material.rememberScaffoldState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.platform.ViewCompositionStrategy
import androidx.compose.ui.res.colorResource
import androidx.compose.ui.res.dimensionResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.fragment.app.Fragment
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import com.drake.net.result.NetState
import com.drake.net.sample.R
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.launch

/** 从主选单进入；Compose composition 与 Fragment view 生命周期绑定。 */
class ModernRequestFragment : Fragment() {
    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View {
        val provider = ViewModelProvider(this, DemoViewModelFactory)
        val mvvm = provider[DemoMvvmViewModel::class.java]
        val mvi = provider[DemoMviViewModel::class.java]
        return ComposeView(requireContext()).apply {
            id = R.id.composeExamples
            setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnViewTreeLifecycleDestroyed)
            setContent {
                val colors = if (isSystemInDarkTheme()) darkColors() else lightColors()
                MaterialTheme(
                    colors = colors.copy(
                        primary = colorResource(R.color.colorPrimary),
                        onPrimary = colorResource(R.color.onPrimary),
                        surface = colorResource(R.color.surface),
                        onSurface = colorResource(R.color.onSurface),
                        background = colorResource(R.color.background),
                        onBackground = colorResource(R.color.onSurface),
                        error = colorResource(R.color.errorText)
                    )
                ) {
                    RequestDemo(mvvm, mvi)
                }
            }
        }
    }
}

@Composable
private fun RequestDemo(mvvm: DemoMvvmViewModel, mvi: DemoMviViewModel) {
    val scaffold = rememberScaffoldState()
    val lifecycleOwner = LocalLifecycleOwner.current
    var tab by rememberSaveable { mutableStateOf(0) }
    val errorLabel = stringResource(R.string.global_error)
    LaunchedEffect(lifecycleOwner, mvvm, mvi, errorLabel) {
        lifecycleOwner.lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            // 全域广播只显示即时提示，画面错误以 StateFlow 为准。
            launch {
                mvvm.errors.events.collect { failure ->
                    scaffold.snackbarHostState.showSnackbar(errorLabel.format(failure.displayReason()))
                }
            }
            // Channel Effect 仅允许此处一个 collector；离开画面后等待下次 STARTED 消费。
            launch {
                mvi.effects.collect { scaffold.snackbarHostState.showSnackbar(it) }
            }
        }
    }
    Scaffold(scaffoldState = scaffold) { padding ->
        BoxWithConstraints(Modifier.fillMaxSize().padding(padding)) {
            val resultHeight = maxHeight * 0.38f
            Column(Modifier.fillMaxSize()) {
                Column(Modifier.weight(1f).verticalScroll(rememberScrollState())) {
                    TabRow(
                        selectedTabIndex = tab,
                        backgroundColor = MaterialTheme.colors.surface,
                        contentColor = MaterialTheme.colors.primary
                    ) {
                        val inactive = colorResource(R.color.textSecond)
                        Tab(
                            selected = tab == 0, onClick = { tab = 0 },
                            unselectedContentColor = inactive, text = { Text("MVVM") }
                        )
                        Tab(
                            selected = tab == 1, onClick = { tab = 1 },
                            unselectedContentColor = inactive, text = { Text("MVI") }
                        )
                    }
                    Scenarios { scenario ->
                        if (tab == 0) mvvm.load(scenario) else mvi.accept(DemoIntent.Load(scenario))
                    }
                }
                Surface(
                    modifier = Modifier.fillMaxWidth().heightIn(max = resultHeight),
                    color = colorResource(R.color.consoleSurface),
                    contentColor = colorResource(R.color.consoleText)
                ) {
                    // 仅订阅当前标签的状态，滚动选择其他示例时也保留结果。
                    val state = if (tab == 0) mvvm.state.collectAsStateWithLifecycle().value
                    else mvi.state.collectAsStateWithLifecycle().value.request
                    RequestState(state)
                }
            }
        }
    }
}

@Composable
private fun Scenarios(onSelect: (DemoScenario) -> Unit) {
    val shape = RoundedCornerShape(12.dp)
    Column(
        modifier = Modifier.padding(horizontal = dimensionResource(R.dimen.page_gutter), vertical = 20.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Text(stringResource(R.string.scenario_guide), color = colorResource(R.color.textSecond))
        val action = Modifier.fillMaxWidth().heightIn(min = 52.dp)
        DemoScenario.entries.forEach { scenario ->
            val label = stringResource(scenario.label())
            if (scenario == DemoScenario.SUCCESS) {
                Button(onClick = { onSelect(scenario) }, modifier = action, shape = shape, elevation = null) {
                    Text(label, style = MaterialTheme.typography.body1)
                }
            } else {
                OutlinedButton(
                    onClick = { onSelect(scenario) },
                    modifier = action,
                    shape = shape,
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colors.primary),
                    border = BorderStroke(1.dp, colorResource(R.color.stroke))
                ) {
                    Text(label, textAlign = TextAlign.Center, style = MaterialTheme.typography.body1)
                }
            }
        }
    }
}

@StringRes
private fun DemoScenario.label() = when (this) {
    DemoScenario.SUCCESS -> R.string.request_success
    DemoScenario.HTTP_ERROR -> R.string.request_error
    DemoScenario.SLOW -> R.string.request_slow
    DemoScenario.RETRY_SUCCESS -> R.string.scenario_retry
    DemoScenario.RETRY_AFTER -> R.string.scenario_retry_after
    DemoScenario.CALL_TIMEOUT -> R.string.scenario_timeout
    DemoScenario.TOO_LARGE -> R.string.scenario_too_large
    DemoScenario.SHARED_GET -> R.string.scenario_shared_get
}

@Composable
private fun RequestState(state: NetState<String>) {
    val label = colorResource(R.color.consoleLabel)
    Column(
        modifier = Modifier.verticalScroll(rememberScrollState())
            .padding(horizontal = dimensionResource(R.dimen.page_gutter), vertical = 16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Text(stringResource(R.string.response_header), color = label, style = MaterialTheme.typography.subtitle2)
        if (state is NetState.Loading) LinearProgressIndicator(modifier = Modifier.fillMaxWidth(), color = label)
        Text(state.toDisplayText(), modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite })
    }
}
