package at.hannibal2.skyhanni.mixins.hooks

import at.hannibal2.skyhanni.SkyHanniMod
import at.hannibal2.skyhanni.api.event.HandleEvent
import at.hannibal2.skyhanni.skyhannimodule.SkyHanniModule
import at.hannibal2.skyhanni.utils.compat.DrawContextUtils
import com.mojang.blaze3d.systems.RenderSystem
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
                    !className.startsWith("at.hannibal2.skyhanni.mixins.")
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

    @HandleEvent(priority = Int.MIN_VALUE)
    private fun onRenderWorld() {
        skyhanniRenderEventActive = true
    }
}

@SkyHanniModule(devOnly = true)
object EntityRenderWorldEventHook {

    @HandleEvent(priority = Int.MAX_VALUE)
    private fun onRenderWorld() {
        EntityRenderThreadHook.skyhanniRenderEventActive = false
    }
}
