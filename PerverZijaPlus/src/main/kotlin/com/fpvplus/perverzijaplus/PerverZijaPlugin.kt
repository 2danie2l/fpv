// Baseado no PerverZijaPlugin da extensão PerverZija de @Kraptor123 (repo Kraptor123/Cs-GizliKeyif).
package com.fpvplus.perverzijaplus

import com.lagradost.cloudstream3.plugins.CloudstreamPlugin
import com.lagradost.cloudstream3.plugins.Plugin

@CloudstreamPlugin
class PerverZijaPlugin : Plugin() {
    override fun load() {
        registerMainAPI(PerverZija())
        registerExtractorAPI(PerverZijaExtractor())
    }
}
