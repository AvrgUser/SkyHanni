package at.hannibal2.skyhanni.test

import at.hannibal2.skyhanni.api.event.HandleEvent
import at.hannibal2.skyhanni.config.commands.CommandRegistrationEvent
import at.hannibal2.skyhanni.events.entity.generic.EntityEnterWorldEvent
import at.hannibal2.skyhanni.events.minecraft.SkyHanniRenderWorldEvent
import at.hannibal2.skyhanni.features.inventory.chocolatefactory.CFApi
import at.hannibal2.skyhanni.skyhannimodule.SkyHanniModule
import at.hannibal2.skyhanni.utils.ChatUtils
import at.hannibal2.skyhanni.utils.LocationUtils
import at.hannibal2.skyhanni.utils.RenderUtils.renderRenderable
import at.hannibal2.skyhanni.utils.render.WorldRenderUtils.drawString
import at.hannibal2.skyhanni.utils.renderables.Renderable
import at.hannibal2.skyhanni.utils.renderables.primitives.text
import net.minecraft.world.entity.Entity

@SkyHanniModule(devOnly = true)
object EntityRenderThreadTest {
    private var entity: Entity? = null


    @HandleEvent
    private fun onEntitySpawn(event: EntityEnterWorldEvent<*>) {
        val entity = event.entity
        println("is alive1 ${entity.isAlive}")
        this.entity = entity
    }

    @HandleEvent
    private fun onChestGuiRender() {
        val entity = entity ?: return
        val text = "is alive2 ${entity.isAlive}"
        val display = Renderable.text(text)
        CFApi.config.position.renderRenderable(
            display, posLabel = "Test",
        )
    }

    @HandleEvent
    private fun onRenderWorld(event: SkyHanniRenderWorldEvent) {
        val entity = entity ?: return
        val text = "is alive3 ${entity.isAlive}"
        event.drawString(LocationUtils.playerEyeLocation(), text)
    }

    @HandleEvent
    private fun onCommandRegistration(event: CommandRegistrationEvent) {
        event.registerBrigadier("shtestentityrender") {
            description = "Tests if an entity is being accessed in a render context"
            category = DEVELOPER_DEBUG
            literalCallback("reset") {
                EntityRenderThreadHook.resetLoggedCallers()
                ChatUtils.chat("Cleared logged entity render callers")
            }
            literalCallback("list") {
                val callers = EntityRenderThreadHook.getLoggedCallers()
                if (callers.isEmpty()) {
                    ChatUtils.chat("No logged entity render callers")
                } else {
                    ChatUtils.chat("Logged entity render callers:")
                    val list = callers.joinToString(separator = "\n") { " - $it" }
                    ChatUtils.userError(list)
                }
            }
        }
    }
}
