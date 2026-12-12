package at.hannibal2.skyhanni.test.worldrender

import at.hannibal2.skyhanni.events.minecraft.SkyHanniRenderWorldEvent
import at.hannibal2.skyhanni.skyhannimodule.SkyHanniModule
import at.hannibal2.skyhanni.utils.render.WorldRenderUtils.drawSphereInWorld
import java.awt.Color

@SkyHanniModule(devOnly = true)
object SphereWorldRenderTest : WorldRenderTest("sphere") {
    override fun render(event: SkyHanniRenderWorldEvent, position: WorldRenderTestPosition) {
        event.drawSphereInWorld(Color(50, 220, 100, 150), position.origin.add(0.5, 0.5, 0.5), 1.0f)
    }
}
