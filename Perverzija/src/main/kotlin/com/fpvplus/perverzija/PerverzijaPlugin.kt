package com.fpvplus.perverzija

import com.lagradost.cloudstream3.plugins.CloudstreamPlugin
import com.lagradost.cloudstream3.plugins.BasePlugin

@CloudstreamPlugin
class PerverzijaPlugin : BasePlugin() {
    override fun load() {
        registerMainAPI(Perverzija())
    }
}
