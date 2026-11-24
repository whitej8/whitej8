package com.dosed.ui.common

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import com.dosed.DosedApp

/**
 * How a screen gets hold of the graph.
 *
 * The graph is lazy fields on the Application (see [DosedApp]), so a view model is constructed
 * with it rather than having anything injected into it. This is the whole of the wiring.
 */
fun <VM : ViewModel> appViewModelFactory(
    app: DosedApp,
    builder: (DosedApp) -> VM,
): ViewModelProvider.Factory = object : ViewModelProvider.Factory {
    @Suppress("UNCHECKED_CAST")
    override fun <T : ViewModel> create(modelClass: Class<T>): T = builder(app) as T
}
