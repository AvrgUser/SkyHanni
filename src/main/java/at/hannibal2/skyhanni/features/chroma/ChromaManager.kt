package at.hannibal2.skyhanni.features.chroma

import at.hannibal2.skyhanni.SkyHanniMod
import at.hannibal2.skyhanni.api.event.HandleEvent
import at.hannibal2.skyhanni.config.ConfigUpdaterMigrator
import at.hannibal2.skyhanni.config.features.chroma.ChromaConfig
import at.hannibal2.skyhanni.skyhannimodule.SkyHanniModule
import me.owdding.chroma.PrideShader
import me.owdding.chroma.TextShader
import me.owdding.chroma.textShader
import me.owdding.chroma.withTextShader
import net.minecraft.network.chat.MutableComponent
import net.minecraft.network.chat.Style

@SkyHanniModule
object ChromaManager {

    val config get(): ChromaConfig = SkyHanniMod.feature.gui.chroma
    const val CHROMA_PREVIEW_COLOR_CODE = '\uE002'

    val chromaShader: TextShader = PrideShader.RAINBOW

    @JvmStatic
    fun resetChromaSettings() {
        with(config) {
            chromaSize = 30f
            chromaSpeed = 6f
            chromaSaturation = 0.75f
            ignoreChat = false
            chromaDirection = ChromaConfig.Direction.FORWARD_RIGHT
        }
    }

    @HandleEvent
    private fun onConfigFix(event: ConfigUpdaterMigrator.ConfigFixEvent) {
        event.move(31, "chroma", "gui.chroma")
    }

    @JvmStatic
    fun setChromaColorStyle(style: Style, @Suppress("unused") text: String, colorCode: Char): Style {
        if (!SkyHanniMod.feature.gui.chroma.enabled.get()) return style
        if (colorCode.lowercaseChar() == 'z' || colorCode == CHROMA_PREVIEW_COLOR_CODE) {
            return style.withTextShader(chromaShader)
        }
        return style
    }

    fun MutableComponent.withChroma(): MutableComponent {
        this.textShader = chromaShader
        return this
    }

    fun MutableComponent.appendWithChroma(text: String, init: MutableComponent.() -> Unit = {}): MutableComponent {
        return this.append(text).apply { textShader = chromaShader }.apply(init)
    }
}
