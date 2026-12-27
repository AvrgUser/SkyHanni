package at.hannibal2.skyhanni.test

import at.hannibal2.skyhanni.SkyHanniMod
import at.hannibal2.skyhanni.api.event.HandleEvent
import at.hannibal2.skyhanni.config.commands.CommandRegistrationEvent
import at.hannibal2.skyhanni.events.entity.generic.EntityEnterWorldEvent
import at.hannibal2.skyhanni.events.minecraft.SkyHanniRenderWorldEvent
import at.hannibal2.skyhanni.features.inventory.chocolatefactory.CFApi
import at.hannibal2.skyhanni.skyhannimodule.SkyHanniModule
import at.hannibal2.skyhanni.utils.ChatUtils
import at.hannibal2.skyhanni.utils.LocationUtils
import at.hannibal2.skyhanni.utils.RenderUtils.renderRenderable
import at.hannibal2.skyhanni.utils.compat.DrawContextUtils
import at.hannibal2.skyhanni.utils.render.WorldRenderUtils.drawString
import at.hannibal2.skyhanni.utils.renderables.Renderable
import at.hannibal2.skyhanni.utils.renderables.primitives.text
import com.mojang.blaze3d.systems.RenderSystem
import net.minecraft.world.entity.Entity
import java.util.Collections
import java.util.concurrent.ConcurrentHashMap

@SkyHanniModule(devOnly = true)
object EntityRenderThreadHook {
    private val loggedCallers: MutableSet<String> =
        Collections.newSetFromMap(ConcurrentHashMap())

    private val walker: StackWalker =
        StackWalker.getInstance(StackWalker.Option.RETAIN_CLASS_REFERENCE)

    // Called from the SkyHanniMixinPlugin
    @JvmStatic
    fun onEntityAccess(targetMethod: String) {
        if (!isRendering()) return

        val caller = findSkyHanniCaller() ?: return
        val key = "$caller -> $targetMethod"
        if (loggedCallers.add(key)) {
            SkyHanniMod.logger.error("BAD ENTITY CALLER: $caller (target: $targetMethod)")
        }
    }

    private fun findSkyHanniCaller(): String? = walker.walk { stream ->
        stream
            .map { it.declaringClass.name to it.methodName }
            .filter { [className, _] ->
                className.startsWith("at.hannibal2.skyhanni.") &&
                    !className.startsWith("at.hannibal2.skyhanni.test.")
            }
            .findFirst()
            .map { [className, methodName] -> "$className#$methodName" }
            .orElse(null)
    }

    private fun isRendering() = RenderSystem.isOnRenderThread() && (
        DrawContextUtils.hasContext() ||
            skyhanniRenderEventActive
    )

    internal var skyhanniRenderEventActive = false

    @HandleEvent(priority = MIN_VALUE)
    private fun onRenderWorld() {
        skyhanniRenderEventActive = true
    }

    var entity: Entity? = null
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
                loggedCallers.clear()
                ChatUtils.chat("Cleared logged entity render callers")
            }
            literalCallback("list") {
                if (loggedCallers.isEmpty()) {
                    ChatUtils.chat("No logged entity render callers")
                } else {
                    ChatUtils.chat("Logged entity render callers:")
                    loggedCallers.forEach { caller ->
                        ChatUtils.chat("- $caller")
                    }
                }
            }
        }
    }
}

@SkyHanniModule(devOnly = true)
object EntityRenderWorldEventHook {

    @HandleEvent(priority = MAX_VALUE)
    private fun onRenderWorld() {
        EntityRenderThreadHook.skyhanniRenderEventActive = false
    }
}
